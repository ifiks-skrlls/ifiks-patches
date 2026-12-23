package app.ifiks.patches.extension;

import java.util.Set;

/**
 * Pure path rules. No filesystem operations, case folding, or regex matching.
 * A stored rule is one character plus a normalized path: "R" = this folder and its subfolders,
 * "E" = this folder only.
 */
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

    // Storage roots would hide the whole gallery; the manual editor refuses them.
    public static boolean isTooBroad(String path) {
        return path == null || path.equals(PRIMARY) || path.equals("/storage");
    }

    public static String rule(String path, boolean recursive) {
        return (recursive ? "R" : "E") + path;
    }

    public static String rulePath(String rule) {
        return rule.substring(1);
    }

    public static boolean isRecursive(String rule) {
        return rule.charAt(0) == 'R';
    }

    // Matches when the folder itself has a rule, or an ancestor has a recursive rule.
    public static boolean matches(Set<String> rules, String raw) {
        String path = normalize(raw);
        if (path == null || rules == null) return false;
        if (rules.contains("E" + path) || rules.contains("R" + path)) return true;
        for (int slash = path.lastIndexOf('/'); slash > 0; slash = path.lastIndexOf('/', slash - 1)) {
            if (rules.contains("R" + path.substring(0, slash))) return true;
        }
        return false;
    }
}
