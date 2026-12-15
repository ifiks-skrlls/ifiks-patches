package app.ifiks.patches.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Own isolated preference file; never changes the host vault, database or media. */
public final class FolderExclusions {
    private static final String PREFS = "ifiks_hdsmth_folder_exclusions_v1";
    private static final String PATHS = "paths";
    private static final String SEED = "last_imported_seed";
    private static final int MENU_ID = 0x1f1c0300;
    private FolderExclusions() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static Set<String> read(SharedPreferences prefs) {
        return new HashSet<>(prefs.getStringSet(PATHS, Collections.emptySet()));
    }

    // A Morphe configuration is an initial import, not a permanent filter. Restored
    // entries stay restored on app restarts and updates with the same seed.
    public static synchronized Set<String> snapshot(Context context, String seed) {
        SharedPreferences prefs = prefs(context);
        Set<String> paths = read(prefs);
        if (!seed.equals(prefs.getString(SEED, null))) {
            for (String line : seed.split("\n")) {
                String path = FolderPathRules.normalize(line);
                if (path != null) paths.add(path);
            }
            prefs.edit().putStringSet(PATHS, new HashSet<>(paths)).putString(SEED, seed).apply();
        }
        return paths;
    }

    public static boolean matches(Set<String> paths, String path, boolean recursive) {
        return FolderPathRules.matches(paths, path, recursive);
    }

    private static synchronized boolean change(Context context, String path, boolean add) {
        SharedPreferences prefs = prefs(context);
        Set<String> paths = read(prefs);
        if (add) paths.add(path); else paths.remove(path);
        return prefs.edit().putStringSet(PATHS, paths).commit();
    }

    private static synchronized ArrayList<String> sortedPaths(Context context) {
        ArrayList<String> paths = new ArrayList<>(read(prefs(context)));
        Collections.sort(paths);
        return paths;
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
                .setPositiveButton(text(activity, "Excluir", "Exclude"), (dialog, which) -> {
                    if (change(activity, path, true)) refresh(activity);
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
        ArrayList<String> paths = sortedPaths(activity);
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
            .setTitle(manageLabel(activity))
            .setNegativeButton(text(activity, "Cerrar", "Close"), null);
        if (paths.isEmpty()) {
            builder.setMessage(text(activity, "No hay carpetas excluidas.", "No excluded folders."));
        } else {
            builder.setItems(paths.toArray(new String[0]), (dialog, index) -> {
                String path = paths.get(index);
                new AlertDialog.Builder(activity)
                    .setTitle(text(activity, "Restaurar visibilidad", "Restore visibility"))
                    .setMessage(path + "\n\n" + text(activity,
                        "Puede seguir excluida si una carpeta superior está excluida recursivamente.",
                        "It may remain excluded if a parent folder is excluded recursively."))
                    .setNegativeButton(android.R.string.cancel, (d, w) -> showManagement(activity))
                    .setPositiveButton(text(activity, "Restaurar", "Restore"), (d, w) -> {
                        if (change(activity, path, false)) refresh(activity);
                        else toast(activity, "No se pudo guardar el cambio.", "Could not save change.");
                        showManagement(activity);
                    }).show();
            });
        }
        builder.show();
    }
}
