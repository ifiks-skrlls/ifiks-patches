package app.ifiks.patches.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Own isolated preference file; never changes the host vault, database or media. */
public final class FolderExclusions {
    private static final String PREFS = "ifiks_hdsmth_folder_exclusions_v1";
    // Legacy 0.2.0/0.3.0 plain paths; migrated once into RULES on the first snapshot.
    private static final String LEGACY_PATHS = "paths";
    private static final String RULES = "rules";
    private static final String SEED = "last_imported_seed";
    private static final int MENU_ID = 0x1f1c0300;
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
    public static synchronized Set<String> snapshot(Context context, String seed, boolean recursive) {
        SharedPreferences prefs = prefs(context);
        Set<String> rules = read(prefs);
        boolean changed = false;
        if (!prefs.contains(RULES)) {
            for (String stored : prefs.getStringSet(LEGACY_PATHS, Collections.<String>emptySet())) {
                String path = FolderPathRules.normalize(stored);
                if (path != null) put(rules, path, recursive);
            }
            changed = true;
        }
        if (!seed.equals(prefs.getString(SEED, null))) {
            for (String line : seed.split("\n")) {
                String path = FolderPathRules.normalize(line);
                if (path != null) put(rules, path, recursive);
            }
            changed = true;
        }
        if (changed) prefs.edit().putStringSet(RULES, new HashSet<>(rules)).putString(SEED, seed).apply();
        return rules;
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
