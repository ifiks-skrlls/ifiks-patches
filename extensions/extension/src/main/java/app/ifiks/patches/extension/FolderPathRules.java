package app.ifiks.patches.extension;

import java.util.Set;

/** Pure path rules. No filesystem operations, case folding, or regex matching. */
public final class FolderPathRules {
    private static final String PRIMARY = "/storage/emulated/0";
    private static final String[] ALIASES = {"/sdcard", "/storage/self/primary", "/mnt/sdcard"};
    private FolderPathRules() {}

    public static String normalize(String raw) {
        if (raw == null || !raw.startsWith("/") || raw.length() > 8192) return null;
        for (int i = 0; i < raw.length(); i++) if (Character.isISOControl(raw.charAt(i))) return null;
        StringBuilder result = new StringBuilder();
        for (String part : raw.split("/")) {
            if (part.isEmpty()) continue;
            if (part.equals(".") || part.equals("..")) return null;
            result.append('/').append(part);
        }
        if (result.length() == 0) return null;
        String path = result.toString();
        for (String alias : ALIASES) {
            if (path.equals(alias) || path.startsWith(alias + "/")) return PRIMARY + path.substring(alias.length());
        }
        return path;
    }

    public static boolean matches(Set<String> paths, String raw, boolean recursive) {
        String path = normalize(raw);
        if (path == null || paths == null) return false;
        if (paths.contains(path)) return true;
        if (recursive) {
            for (int slash = path.lastIndexOf('/'); slash > 0; slash = path.lastIndexOf('/', slash - 1)) {
                if (paths.contains(path.substring(0, slash))) return true;
            }
        }
        return false;
    }
}
