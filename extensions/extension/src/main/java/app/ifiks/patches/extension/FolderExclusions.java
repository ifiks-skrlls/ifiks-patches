package app.ifiks.patches.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Own isolated preference file; never changes the host vault, database or media. */
public final class FolderExclusions {
    private static final String PREFS = "ifiks_hdsmth_folder_exclusions_v1";
    // Legacy 0.2.0/0.3.0 plain paths; migrated once into RULES on the first snapshot.
    private static final String LEGACY_PATHS = "paths";
    private static final String RULES = "rules";
    private static final String SEED = "last_imported_seed";
    private static final int MENU_ID = 0x1f1c0300;
    private static final int SETTINGS_MENU_ID = 0x1f1c0303;
    // File-count limits: 0 means off. Morphe values are only a seed, the app edits them later.
    private static final String MIN_FILES = "min_files";
    private static final String MAX_FILES = "max_files";
    private static final String COUNT_SEED = "count_seed";
    private static final String COUNT_PREFIX = "#counts=";
    private static final int COUNT_LIMIT = 32767;
    // Size limits are stored in bytes, using decimal units (1 MB = 1,000,000 bytes).
    // Morphe gives them in MB; the app accepts MB or GB.
    private static final String MIN_BYTES = "min_bytes";
    private static final String MAX_BYTES = "max_bytes";
    private static final String SIZE_SEED = "size_seed";
    private static final String SIZE_PREFIX = "#sizes=";
    private static final long MB = 1000L * 1000L;
    private static final long GB = 1000L * MB;
    private static final int SIZE_LIMIT_MB = 10_000_000; // 10 TB
    private static final String MEDIA_FILES = "mediaFiles";
    private static final String FILE_SIZE = "fileSize";
    // Read from prefs by snapshot(), which the loader calls before every filter pass.
    private static volatile int minFiles = 0;
    private static volatile int maxFiles = 0;
    private static volatile long minBytes = 0;
    private static volatile long maxBytes = 0;
    // Cached after the first lookup; reflection reads only this app's own host classes.
    private static volatile Field mediaFilesField;
    private static volatile Field fileSizeField;
    private FolderExclusions() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static Set<String> read(SharedPreferences prefs) {
        return new HashSet<>(prefs.getStringSet(RULES, Collections.emptySet()));
    }

    // Adds a rule for a path, replacing any earlier rule for the same path.
    private static void put(Set<String> rules, String path, boolean recursive) {
        rules.remove(FolderPathRules.rule(path, false));
        rules.remove(FolderPathRules.rule(path, true));
        rules.add(FolderPathRules.rule(path, recursive));
    }

    private static List<String> both(String path) {
        return Arrays.asList(FolderPathRules.rule(path, false), FolderPathRules.rule(path, true));
    }

    // A Morphe configuration is an initial import, not a permanent filter. Restored
    // entries stay restored on app restarts and updates with the same seed.
    // The seed ends with a "#counts=min,max" line from Morphe. It is kept out of the path seed,
    // so adding it does not import the Morphe paths again.
    public static synchronized Set<String> snapshot(Context context, String seed, boolean recursive) {
        SharedPreferences prefs = prefs(context);
        Set<String> rules = read(prefs);
        // Lines starting with "#" are limits from Morphe; every other line is a path.
        List<String> pathLines = new ArrayList<>();
        String countSeed = "0,0";
        String sizeSeed = "0,0";
        for (String line : seed.split("\n", -1)) {
            if (line.startsWith(COUNT_PREFIX)) countSeed = line.substring(COUNT_PREFIX.length());
            else if (line.startsWith(SIZE_PREFIX)) sizeSeed = line.substring(SIZE_PREFIX.length());
            else pathLines.add(line);
        }
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < pathLines.size(); i++) {
            if (i > 0) joined.append('\n');
            joined.append(pathLines.get(i));
        }
        String pathSeed = joined.toString();
        boolean changed = false;
        SharedPreferences.Editor edit = prefs.edit();
        if (!prefs.contains(RULES)) {
            for (String stored : prefs.getStringSet(LEGACY_PATHS, Collections.<String>emptySet())) {
                String path = FolderPathRules.normalize(stored);
                if (path != null) put(rules, path, recursive);
            }
            changed = true;
        }
        if (!pathSeed.equals(prefs.getString(SEED, null))) {
            for (String line : pathSeed.split("\n")) {
                String path = FolderPathRules.normalize(line);
                if (path != null) put(rules, path, recursive);
            }
            changed = true;
        }
        if (changed) edit.putStringSet(RULES, new HashSet<>(rules)).putString(SEED, pathSeed);
        if (!countSeed.equals(prefs.getString(COUNT_SEED, null))) {
            String[] parts = countSeed.split(",");
            edit.putInt(MIN_FILES, parseLimit(parts, 0, COUNT_LIMIT)).putInt(MAX_FILES, parseLimit(parts, 1, COUNT_LIMIT))
                .putString(COUNT_SEED, countSeed);
            changed = true;
        }
        if (!sizeSeed.equals(prefs.getString(SIZE_SEED, null))) {
            String[] parts = sizeSeed.split(",");
            edit.putLong(MIN_BYTES, parseLimit(parts, 0, SIZE_LIMIT_MB) * MB)
                .putLong(MAX_BYTES, parseLimit(parts, 1, SIZE_LIMIT_MB) * MB)
                .putString(SIZE_SEED, sizeSeed);
            changed = true;
        }
        // Most loader passes change nothing; skipping the write keeps them off the disk path.
        if (changed) edit.apply();
        minFiles = prefs.getInt(MIN_FILES, 0);
        maxFiles = prefs.getInt(MAX_FILES, 0);
        minBytes = prefs.getLong(MIN_BYTES, 0);
        maxBytes = prefs.getLong(MAX_BYTES, 0);
        return rules;
    }

    // Parses one Morphe limit. Out-of-range values are treated as off (0).
    private static int parseLimit(String[] parts, int index, int limit) {
        try {
            int value = Integer.parseInt(parts[index].trim());
            return value >= 0 && value <= limit ? value : 0;
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    // Called from the patched loader for each visible folder. count is Folder.fileCount.
    public static boolean hiddenByCount(int count) {
        return (minFiles > 0 && count < minFiles) || (maxFiles > 0 && count > maxFiles);
    }

    // Called from the patched loader for each visible folder. folder is the Folder object.
    // Uses the media already attached to the folder, so it adds no file system scan.
    // Unknown sizes (no media list, or an unreadable field) never hide a folder.
    // Stops summing as soon as the answer is known: above the maximum, or at/above the minimum
    // when no maximum is set. Large folders therefore cost far fewer reflective reads.
    public static boolean hiddenBySize(Object folder) {
        long min = minBytes;
        long max = maxBytes;
        if (min <= 0 && max <= 0) return false;
        try {
            Collection<?> media = indexedMedia(folder);
            // No media list, or an empty one, means the size is unknown: never hide.
            if (media == null || media.isEmpty()) return false;
            long total = 0;
            for (Object item : media) {
                if (item == null) continue;
                total += fileSize(item);
                if (max > 0 && total > max) return true;
                if (min > 0 && total >= min && max <= 0) return false;
            }
            return min > 0 && total < min;
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            return false;
        }
    }

    // The folder's media list, or null when it cannot be read. This is the list already loaded
    // by the gallery, so it adds no file system scan.
    private static Collection<?> indexedMedia(Object folder) throws ReflectiveOperationException {
        Field listField = mediaFilesField;
        if (listField == null) {
            listField = folder.getClass().getDeclaredField(MEDIA_FILES);
            listField.setAccessible(true);
            mediaFilesField = listField;
        }
        Object list = listField.get(folder);
        return list instanceof Collection ? (Collection<?>) list : null;
    }

    // MediaFile.fileSize for one item, in bytes. This is the indexed media size, not the
    // physical size of the folder on disk.
    private static long fileSize(Object media) throws ReflectiveOperationException {
        Field sizeField = fileSizeField;
        if (sizeField == null) {
            sizeField = media.getClass().getDeclaredField(FILE_SIZE);
            sizeField.setAccessible(true);
            fileSizeField = sizeField;
        }
        return sizeField.getLong(media);
    }

    public static boolean matches(Set<String> rules, String path) {
        return FolderPathRules.matches(rules, path);
    }

    // One atomic write: remove some rules, then optionally add one.
    private static synchronized boolean save(Context context, Collection<String> remove, String add) {
        SharedPreferences prefs = prefs(context);
        Set<String> rules = read(prefs);
        rules.removeAll(remove);
        if (add != null) rules.add(add);
        return prefs.edit().putStringSet(RULES, rules).commit();
    }

    // Clears only the exclusion list. The seed is kept, so Morphe values are not imported again.
    private static synchronized boolean clearAll(Context context) {
        return prefs(context).edit().putStringSet(RULES, new HashSet<>()).commit();
    }

    // Sorted rules, so the list and the labels stay in the same order.
    private static synchronized ArrayList<String> sortedRules(Context context) {
        ArrayList<String> rules = new ArrayList<>(read(prefs(context)));
        Collections.sort(rules, (a, b) -> FolderPathRules.rulePath(a).compareTo(FolderPathRules.rulePath(b)));
        return rules;
    }

    private static String text(Context context, String es, String en) {
        return "es".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage()) ? es : en;
    }
    public static String excludeLabel(Context context) {
        return text(context, "Excluir de la galería (ifiks)", "Exclude from gallery (ifiks)");
    }
    private static String manageLabel(Context context) {
        return text(context, "Carpetas excluidas (ifiks)", "Excluded folders (ifiks)");
    }
    private static String scopeLabel(Context context, boolean recursive) {
        return recursive
            ? text(context, "con subcarpetas", "with subfolders")
            : text(context, "solo esta carpeta", "this folder only");
    }
    private static boolean active(Activity activity) {
        return !activity.isFinishing() && !activity.isDestroyed();
    }
    private static void toast(Activity activity, String es, String en) {
        Toast.makeText(activity, text(activity, es, en), Toast.LENGTH_LONG).show();
    }

    // Verified HD SMTH 11.6.0 public j0() schedules k0() on its original background executor.
    // Reflection avoids compiling against proprietary host classes. Never call k0 on the UI thread.
    private static void refresh(Activity activity) {
        try {
            activity.getClass().getMethod("j0").invoke(activity);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            toast(activity, "Vuelve a abrir la galería para actualizarla.", "Reopen the gallery to refresh it.");
        }
    }

    public static Runnable exclusionAction(Activity activity, String rawPath) {
        String path = FolderPathRules.normalize(rawPath);
        if (path == null) return null;
        return () -> activity.runOnUiThread(() -> {
            if (!active(activity)) return;
            new AlertDialog.Builder(activity)
                .setTitle(excludeLabel(activity))
                .setMessage(path + "\n\n" + text(activity,
                    "Solo se omitirá de la lista de carpetas. No se moverá ni borrará ningún archivo.",
                    "Only the folder list is filtered. No files will be moved or deleted."))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(scopeLabel(activity, false), (dialog, which) -> {
                    if (save(activity, both(path), FolderPathRules.rule(path, false))) refresh(activity);
                    else toast(activity, "No se pudo guardar la exclusión.", "Could not save exclusion.");
                })
                .setPositiveButton(scopeLabel(activity, true), (dialog, which) -> {
                    if (save(activity, both(path), FolderPathRules.rule(path, true))) refresh(activity);
                    else toast(activity, "No se pudo guardar la exclusión.", "Could not save exclusion.");
                }).show();
        });
    }

    public static void addManagementMenu(Activity activity, Menu menu) {
        if (menu.findItem(MENU_ID) != null) return;
        MenuItem item = menu.add(Menu.NONE, MENU_ID, Menu.NONE, manageLabel(activity));
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        item.setOnMenuItemClickListener(clicked -> { showManagement(activity); return true; });
        MenuItem settings = menu.add(Menu.NONE, SETTINGS_MENU_ID, Menu.NONE, settingsLabel(activity));
        settings.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        settings.setOnMenuItemClickListener(clicked -> { showSettingsHub(activity); return true; });
    }

    private static String settingsLabel(Context context) {
        return text(context, "Ajustes (ifiks)", "Settings (ifiks)");
    }

    // One place for everything ifiks adds to the gallery: the two filters and the excluded list.
    private static void showSettingsHub(Activity activity) {
        if (!active(activity)) return;
        SharedPreferences prefs = prefs(activity);
        String[] items = {
            countLabel(activity) + "\n" + countSummary(activity, prefs),
            sizeLabel(activity) + "\n" + sizeSummary(activity, prefs),
            manageLabel(activity) + "\n" + text(activity,
                "Ver y restaurar carpetas excluidas", "View and restore excluded folders"),
        };
        new AlertDialog.Builder(activity)
            .setTitle(settingsLabel(activity))
            .setItems(items, (dialog, index) -> {
                if (index == 0) showCountSettings(activity);
                else if (index == 1) showSizeSettings(activity);
                else showManagement(activity);
            })
            .setNegativeButton(text(activity, "Cerrar", "Close"), null)
            .show();
    }

    private static String countSummary(Context context, SharedPreferences prefs) {
        int lo = prefs.getInt(MIN_FILES, 0);
        int hi = prefs.getInt(MAX_FILES, 0);
        return text(context, "Mínimo: " + (lo == 0 ? "sin límite" : lo) + " · Máximo: " + (hi == 0 ? "sin límite" : hi),
            "Minimum: " + (lo == 0 ? "no limit" : lo) + " · Maximum: " + (hi == 0 ? "no limit" : hi));
    }

    private static String sizeSummary(Context context, SharedPreferences prefs) {
        long lo = prefs.getLong(MIN_BYTES, 0);
        long hi = prefs.getLong(MAX_BYTES, 0);
        return text(context, "Mínimo: " + (lo <= 0 ? "sin límite" : sizeInput(lo)) + " · Máximo: " + (hi <= 0 ? "sin límite" : sizeInput(hi)),
            "Minimum: " + (lo <= 0 ? "no limit" : sizeInput(lo)) + " · Maximum: " + (hi <= 0 ? "no limit" : sizeInput(hi)));
    }

    private static String sizeLabel(Context context) {
        return text(context, "Filtro por tamaño (ifiks)", "Size filter (ifiks)");
    }

    // Minimum and maximum indexed media size per visible folder. Empty or 0 turns a limit off.
    private static void showSizeSettings(Activity activity) {
        if (!active(activity)) return;
        SharedPreferences prefs = prefs(activity);
        EditText min = new EditText(activity);
        min.setInputType(InputType.TYPE_CLASS_TEXT);
        min.setHint(text(activity, "Mínimo, p. ej. 50 MB o 1 GB (vacío = sin mínimo)",
            "Minimum, e.g. 50 MB or 1 GB (empty = no minimum)"));
        min.setText(sizeInput(prefs.getLong(MIN_BYTES, 0)));
        EditText max = new EditText(activity);
        max.setInputType(InputType.TYPE_CLASS_TEXT);
        max.setHint(text(activity, "Máximo, p. ej. 2 GB (vacío = sin máximo)",
            "Maximum, e.g. 2 GB (empty = no maximum)"));
        max.setText(sizeInput(prefs.getLong(MAX_BYTES, 0)));
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(min);
        layout.addView(max);
        new AlertDialog.Builder(activity)
            .setTitle(sizeLabel(activity))
            .setMessage(text(activity,
                "Suma el tamaño de los archivos indexados de cada carpeta visible, no el tamaño físico de la carpeta. Sin unidad se usan MB; también se admiten GB (1 GB = 1000 MB). Solo filtra la lista; no mueve ni borra archivos.",
                "Adds up the size of the indexed media in each visible folder, not the physical size of the folder. Without a unit, MB is used; GB is also accepted (1 GB = 1000 MB). Only filters the list; does not move or delete files."))
            .setView(layout)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(text(activity, "Guardar", "Save"), (d, w) -> {
                long lo = parseSize(min.getText().toString());
                long hi = parseSize(max.getText().toString());
                if (lo < 0 || hi < 0) {
                    toast(activity, "Use un número con MB o GB, por ejemplo 50 MB o 1.5 GB.",
                        "Use a number with MB or GB, for example 50 MB or 1.5 GB.");
                    showSizeSettings(activity);
                    return;
                }
                if (lo > 0 && hi > 0 && lo > hi) {
                    toast(activity, "El mínimo no puede ser mayor que el máximo.",
                        "The minimum cannot be greater than the maximum.");
                    showSizeSettings(activity);
                    return;
                }
                if (prefs.edit().putLong(MIN_BYTES, lo).putLong(MAX_BYTES, hi).commit()) {
                    minBytes = lo;
                    maxBytes = hi;
                    refresh(activity);
                } else {
                    toast(activity, "No se pudo guardar el filtro.", "Could not save filter.");
                }
            }).show();
    }

    // Shows a stored byte limit in the input: "0" is empty, otherwise GB or MB as stored.
    private static String sizeInput(long bytes) {
        if (bytes <= 0) return "";
        if (bytes % GB == 0) return (bytes / GB) + " GB";
        return (bytes / MB) + " MB";
    }

    // Empty means 0 (off). Accepts "500", "500 MB", "1.5 GB" (decimal). Returns -1 when invalid.
    private static long parseSize(String raw) {
        String text = raw.trim().toUpperCase(Locale.ROOT).replace(',', '.');
        if (text.isEmpty()) return 0;
        long unit = MB;
        if (text.endsWith("GB")) {
            unit = GB;
            text = text.substring(0, text.length() - 2).trim();
        } else if (text.endsWith("MB")) {
            text = text.substring(0, text.length() - 2).trim();
        }
        try {
            BigDecimal bytes = new BigDecimal(text).multiply(BigDecimal.valueOf(unit)).setScale(0, RoundingMode.HALF_UP);
            if (bytes.signum() < 0 || bytes.compareTo(BigDecimal.valueOf(SIZE_LIMIT_MB * MB)) > 0) return -1;
            return bytes.longValue();
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private static String countLabel(Context context) {
        return text(context, "Filtro por archivos (ifiks)", "File count filter (ifiks)");
    }

    // Minimum and maximum media files per visible folder. 0 turns a limit off.
    private static void showCountSettings(Activity activity) {
        if (!active(activity)) return;
        SharedPreferences prefs = prefs(activity);
        EditText min = new EditText(activity);
        min.setInputType(InputType.TYPE_CLASS_NUMBER);
        min.setHint(text(activity, "Mínimo (0 = sin mínimo)", "Minimum (0 = no minimum)"));
        min.setText(String.valueOf(prefs.getInt(MIN_FILES, 0)));
        EditText max = new EditText(activity);
        max.setInputType(InputType.TYPE_CLASS_NUMBER);
        max.setHint(text(activity, "Máximo (0 = sin máximo)", "Maximum (0 = no maximum)"));
        max.setText(String.valueOf(prefs.getInt(MAX_FILES, 0)));
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(min);
        layout.addView(max);
        new AlertDialog.Builder(activity)
            .setTitle(countLabel(activity))
            .setMessage(text(activity,
                "Oculta carpetas con menos archivos que el mínimo o más que el máximo. Solo filtra la lista; no mueve ni borra archivos.",
                "Hides folders with fewer files than the minimum or more than the maximum. Only filters the list; does not move or delete files."))
            .setView(layout)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(text(activity, "Guardar", "Save"), (d, w) -> {
                int lo = parseInput(min.getText().toString());
                int hi = parseInput(max.getText().toString());
                if (lo < 0 || hi < 0) {
                    toast(activity, "Use números enteros entre 0 y " + COUNT_LIMIT + ".",
                        "Use whole numbers from 0 to " + COUNT_LIMIT + ".");
                    showCountSettings(activity);
                    return;
                }
                if (lo > 0 && hi > 0 && lo > hi) {
                    toast(activity, "El mínimo no puede ser mayor que el máximo.",
                        "The minimum cannot be greater than the maximum.");
                    showCountSettings(activity);
                    return;
                }
                if (prefs.edit().putInt(MIN_FILES, lo).putInt(MAX_FILES, hi).commit()) {
                    minFiles = lo;
                    maxFiles = hi;
                    refresh(activity);
                } else {
                    toast(activity, "No se pudo guardar el filtro.", "Could not save filter.");
                }
            }).show();
    }

    // Empty input means 0. Returns -1 for anything that is not a whole number in range.
    private static int parseInput(String raw) {
        String text = raw.trim();
        if (text.isEmpty()) return 0;
        try {
            int value = Integer.parseInt(text);
            return value >= 0 && value <= COUNT_LIMIT ? value : -1;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private static void showManagement(Activity activity) {
        if (!active(activity)) return;
        ArrayList<String> rules = sortedRules(activity);
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
            .setTitle(manageLabel(activity))
            .setNegativeButton(text(activity, "Cerrar", "Close"), null)
            .setNeutralButton(text(activity, "Añadir", "Add"), (d, w) -> showEditor(activity, null, ""));
        if (rules.isEmpty()) {
            builder.setMessage(text(activity, "No hay carpetas excluidas.", "No excluded folders."));
        } else {
            String[] labels = new String[rules.size()];
            for (int i = 0; i < labels.length; i++) {
                String rule = rules.get(i);
                labels[i] = FolderPathRules.rulePath(rule) + "\n" + scopeLabel(activity, FolderPathRules.isRecursive(rule));
            }
            builder.setPositiveButton(text(activity, "Restaurar todas", "Restore all"),
                (d, w) -> confirmRestoreAll(activity, rules.size()));
            builder.setItems(labels, (dialog, index) -> showEntry(activity, rules.get(index)));
        }
        builder.show();
    }

    // Options for one excluded rule. Restoring only changes the visible list; no file is touched.
    private static void showEntry(Activity activity, String rule) {
        if (!active(activity)) return;
        String path = FolderPathRules.rulePath(rule);
        new AlertDialog.Builder(activity)
            .setTitle(path)
            .setMessage(scopeLabel(activity, FolderPathRules.isRecursive(rule)) + "\n\n" + text(activity,
                "Restaurar la hace visible otra vez. Puede seguir excluida si una carpeta superior está excluida con subcarpetas.",
                "Restoring makes it visible again. It may remain excluded if a parent folder is excluded with subfolders."))
            .setNegativeButton(android.R.string.cancel, (d, w) -> showManagement(activity))
            .setNeutralButton(text(activity, "Editar", "Edit"), (d, w) -> showEditor(activity, rule, path))
            .setPositiveButton(text(activity, "Restaurar", "Restore"), (d, w) -> {
                if (save(activity, both(path), null)) refresh(activity);
                else toast(activity, "No se pudo guardar el cambio.", "Could not save change.");
                showManagement(activity);
            }).show();
    }

    // Adds a new path (oldRule == null) or edits an existing one. Input is validated before saving.
    private static void showEditor(Activity activity, String oldRule, String initial) {
        if (!active(activity)) return;
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setText(initial);
        input.setSelection(initial.length());
        input.setHint("/storage/emulated/0/Carpeta");
        new AlertDialog.Builder(activity)
            .setTitle(oldRule == null
                ? text(activity, "Añadir carpeta excluida", "Add excluded folder")
                : text(activity, "Editar ruta", "Edit path"))
            .setMessage(text(activity,
                "Ruta absoluta de Android, por ejemplo /storage/emulated/0/Descargas. Solo filtra la lista; no mueve ni borra archivos.",
                "Absolute Android path, for example /storage/emulated/0/Download. Only filters the list; does not move or delete files."))
            .setView(input)
            .setNegativeButton(android.R.string.cancel, (d, w) -> showManagement(activity))
            .setPositiveButton(text(activity, "Siguiente", "Next"), (d, w) -> {
                String raw = input.getText().toString();
                String path = FolderPathRules.normalize(raw);
                if (path == null || FolderPathRules.isTooBroad(path)) {
                    toast(activity, "Ruta no válida. Use una carpeta concreta, absoluta, sin « . » ni « .. ».",
                        "Invalid path. Use a specific absolute folder, without \".\" or \"..\".");
                    showEditor(activity, oldRule, raw);
                    return;
                }
                showScopeChooser(activity, oldRule, path);
            }).show();
    }

    // Chooses whether the path alone or also its subfolders are excluded.
    private static void showScopeChooser(Activity activity, String oldRule, String path) {
        if (!active(activity)) return;
        new AlertDialog.Builder(activity)
            .setTitle(path)
            .setMessage(text(activity,
                "¿Excluir también sus subcarpetas? Solo filtra la lista; no mueve ni borra archivos.",
                "Also exclude its subfolders? Only filters the list; does not move or delete files."))
            .setNegativeButton(android.R.string.cancel, (d, w) -> showManagement(activity))
            .setNeutralButton(scopeLabel(activity, false), (d, w) -> saveEdit(activity, oldRule, path, false))
            .setPositiveButton(scopeLabel(activity, true), (d, w) -> saveEdit(activity, oldRule, path, true))
            .show();
    }

    private static void saveEdit(Activity activity, String oldRule, String path, boolean recursive) {
        String newRule = FolderPathRules.rule(path, recursive);
        if (!newRule.equals(oldRule)) {
            ArrayList<String> remove = new ArrayList<>(both(path));
            if (oldRule != null) remove.add(oldRule);
            if (save(activity, remove, newRule)) refresh(activity);
            else toast(activity, "No se pudo guardar la ruta.", "Could not save path.");
        }
        showManagement(activity);
    }

    private static void confirmRestoreAll(Activity activity, int count) {
        if (!active(activity)) return;
        new AlertDialog.Builder(activity)
            .setTitle(text(activity, "Restaurar todas", "Restore all"))
            .setMessage(text(activity,
                "Se restaurarán " + count + " carpetas. No se moverá ni borrará ningún archivo.",
                "Restore " + count + " folders? No files will be moved or deleted."))
            .setNegativeButton(android.R.string.cancel, (d, w) -> showManagement(activity))
            .setPositiveButton(text(activity, "Restaurar", "Restore"), (d, w) -> {
                if (clearAll(activity)) refresh(activity);
                else toast(activity, "No se pudo guardar el cambio.", "Could not save change.");
                showManagement(activity);
            }).show();
    }
}
