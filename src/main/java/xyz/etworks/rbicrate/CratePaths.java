package xyz.etworks.rbicrate;

import java.util.Locale;

/** Path rules of spec section 2.3: what may appear as a name inside a crate. */
public final class CratePaths {

    /** The payload folder every entry lives under. */
    public static final String FILES_PREFIX = "files/";

    private CratePaths() {
    }

    /**
     * Why {@code path} isn't a safe payload path, or {@code null} when it is. A safe path starts with
     * {@code files/}, uses forward slashes, has no empty, {@code .} or {@code ..} segments, no drive letter,
     * no leading slash and no control characters.
     */
    public static String problem(String path) {
        if (path == null || path.isEmpty()) return "empty path";
        if (path.indexOf('\\') >= 0) return "backslash in path (only / is allowed)";
        if (path.startsWith("/")) return "absolute path (leading /)";
        if (path.length() >= 2 && path.charAt(1) == ':' && Character.isLetter(path.charAt(0))) return "drive letter in path";
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7f) return "control character in path";
        }
        if (!path.startsWith(FILES_PREFIX)) return "path is outside files/";
        if (path.length() == FILES_PREFIX.length()) return "path names no file";
        if (path.endsWith("/")) return "path names a folder, not a file";
        for (String seg : path.split("/", -1)) {
            if (seg.isEmpty()) return "empty segment (//) in path";
            if (seg.equals("..")) return "path traversal (..)";
            if (seg.equals(".")) return "'.' segment in path";
            if (seg.indexOf(':') >= 0 && seg.length() >= 2 && seg.charAt(1) == ':') return "drive letter in path";
        }
        return null;
    }

    /** True when {@link #problem} finds nothing. */
    public static boolean isSafe(String path) {
        return problem(path) == null;
    }

    /** Throws {@link IllegalArgumentException} for an unsafe path. */
    public static String require(String path) {
        String p = problem(path);
        if (p != null) throw new IllegalArgumentException("Unsafe crate path \"" + path + "\": " + p);
        return path;
    }

    /** True when a zip entry name has a {@code ..} segment anywhere, whatever the slash style. */
    public static boolean hasTraversal(String name) {
        for (String seg : name.replace('\\', '/').split("/", -1)) {
            if (seg.equals("..")) return true;
        }
        return false;
    }

    /** {@code files/a/b.txt} from {@code a/b.txt} (or {@code a\b.txt}). */
    public static String toCrate(String relative) {
        String r = relative.replace('\\', '/');
        while (r.startsWith("./")) r = r.substring(2);
        return FILES_PREFIX + r;
    }

    /** {@code a/b.txt} from {@code files/a/b.txt}. */
    public static String toRelative(String cratePath) {
        return cratePath.startsWith(FILES_PREFIX) ? cratePath.substring(FILES_PREFIX.length()) : cratePath;
    }

    /** The lower-cased extension of the last segment, without the dot, or "" if none. */
    public static String extension(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** The last path segment. */
    public static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
