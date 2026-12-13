package xyz.etworks.rbicrate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One payload file listed in the manifest ({@code entries[]}).
 *
 * @param path      the name inside the zip, starting with {@code files/}
 * @param size      the exact uncompressed size in bytes
 * @param sha256    the lowercase hex SHA-256 of the uncompressed bytes
 * @param mtime     the original last-modified time (ISO-8601 UTC), or {@code null}
 * @param mediaType a MIME type hint for previewers, or {@code null}
 */
public record CrateEntry(String path, long size, String sha256, String mtime, String mediaType) {

    static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public CrateEntry {
        CratePaths.require(path);
        if (size < 0) throw new IllegalArgumentException("Negative size for " + path);
        if (sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw new IllegalArgumentException("Bad SHA-256 for " + path + ": must be 64 lowercase hex digits");
        }
        if (mtime != null) Timestamps.require(mtime, "mtime of " + path);
    }

    /** The path without the {@code files/} prefix. */
    public String relativePath() {
        return CratePaths.toRelative(path);
    }

    /** The last segment of the path. */
    public String fileName() {
        return CratePaths.fileName(path);
    }

    /** The manifest form of this entry. */
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", path);
        m.put("size", size);
        m.put("sha256", sha256);
        if (mtime != null) m.put("mtime", mtime);
        if (mediaType != null) m.put("mediaType", mediaType);
        return m;
    }
}
