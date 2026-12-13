package xyz.etworks.rbicrate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Compares two crates, or a crate with a folder on disk, by path and SHA-256.
 *
 * <p>"Added" means present only on the right (the newer side), "removed" only on the left, "modified" on both
 * sides with a different hash.
 */
public final class CrateDiff {

    /** How a path differs. */
    public enum Type { ADDED, REMOVED, MODIFIED, UNCHANGED }

    /** One path's comparison; {@code left} or {@code right} is {@code null} when the path is absent on that side. */
    public record Change(String path, Type type, CrateEntry left, CrateEntry right) {
    }

    private final String leftLabel;
    private final String rightLabel;
    private final List<Change> changes;

    private CrateDiff(String leftLabel, String rightLabel, List<Change> changes) {
        this.leftLabel = leftLabel;
        this.rightLabel = rightLabel;
        this.changes = List.copyOf(changes);
    }

    /** Compares two manifests. */
    public static CrateDiff compare(CrateManifest left, CrateManifest right) {
        return compare(left.name(), index(left.entries()), right.name(), index(right.entries()));
    }

    /**
     * Compares a crate (left) with what is on disk now (right): a crate file, or a folder hashed with
     * {@code rules}.
     */
    public static CrateDiff compare(Path leftCrate, Path right, IgnoreRules rules) throws IOException {
        CrateManifest l = manifestOf(leftCrate);
        if (Files.isDirectory(right)) {
            return compare(leftCrate.getFileName().toString(), index(l.entries()),
                    right.getFileName() + "/", index(scan(right, rules)));
        }
        CrateManifest r = manifestOf(right);
        return compare(leftCrate.getFileName().toString(), index(l.entries()), right.getFileName().toString(), index(r.entries()));
    }

    /** Compares a manifest with a folder. */
    public static CrateDiff compare(CrateManifest left, Path dir, IgnoreRules rules) throws IOException {
        return compare(left.name(), index(left.entries()), dir.getFileName() + "/", index(scan(dir, rules)));
    }

    private static CrateManifest manifestOf(Path crate) throws IOException {
        try (CrateReader r = CrateReader.open(crate)) {
            if (r.manifest() == null) throw new IOException(crate.getFileName() + " has no valid manifest:\n" + r.report().toText());
            return r.manifest();
        }
    }

    /** Hashes every file under {@code dir} that {@code rules} keeps, as manifest entries. */
    public static List<CrateEntry> scan(Path dir, IgnoreRules rules) throws IOException {
        List<CrateEntry> out = new ArrayList<>();
        for (String rel : rules.collect(dir)) {
            Path f = dir.resolve(rel);
            MessageDigest md = Bytes.sha256();
            long size = 0;
            try (InputStream in = Files.newInputStream(f)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                    size += n;
                }
            }
            out.add(new CrateEntry(CratePaths.toCrate(rel), size, Bytes.hex(md.digest()),
                    Timestamps.format(Files.getLastModifiedTime(f)), MediaTypes.guess(rel)));
        }
        return out;
    }

    private static Map<String, CrateEntry> index(List<CrateEntry> entries) {
        Map<String, CrateEntry> m = new LinkedHashMap<>();
        for (CrateEntry e : entries) m.put(e.path(), e);
        return m;
    }

    private static CrateDiff compare(String ll, Map<String, CrateEntry> left, String rl, Map<String, CrateEntry> right) {
        TreeSet<String> all = new TreeSet<>(left.keySet());
        all.addAll(right.keySet());
        List<Change> changes = new ArrayList<>();
        for (String p : all) {
            CrateEntry a = left.get(p);
            CrateEntry b = right.get(p);
            Type t;
            if (a == null) t = Type.ADDED;
            else if (b == null) t = Type.REMOVED;
            else if (a.sha256().equals(b.sha256()) && a.size() == b.size()) t = Type.UNCHANGED;
            else t = Type.MODIFIED;
            changes.add(new Change(p, t, a, b));
        }
        return new CrateDiff(ll, rl, changes);
    }

    public String leftLabel() { return leftLabel; }
    public String rightLabel() { return rightLabel; }

    /** Every path on either side, sorted, with how it compares. */
    public List<Change> changes() {
        return changes;
    }

    public List<Change> of(Type type) {
        return changes.stream().filter(c -> c.type() == type).toList();
    }

    public List<Change> added() { return of(Type.ADDED); }
    public List<Change> removed() { return of(Type.REMOVED); }
    public List<Change> modified() { return of(Type.MODIFIED); }
    public List<Change> unchanged() { return of(Type.UNCHANGED); }

    /** True when both sides hold the same paths with the same hashes. */
    public boolean isIdentical() {
        return changes.stream().allMatch(c -> c.type() == Type.UNCHANGED);
    }

    /** A plain-text summary: one line per difference, then counts. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("--- ").append(leftLabel).append('\n');
        sb.append("+++ ").append(rightLabel).append('\n');
        for (Change c : changes) {
            switch (c.type()) {
                case ADDED -> sb.append("+ ").append(c.path()).append("  (").append(Bytes.human(c.right().size())).append(")\n");
                case REMOVED -> sb.append("- ").append(c.path()).append("  (").append(Bytes.human(c.left().size())).append(")\n");
                case MODIFIED -> sb.append("~ ").append(c.path()).append("  ").append(c.left().sha256(), 0, 12).append(" -> ")
                        .append(c.right().sha256(), 0, 12).append('\n');
                default -> {
                }
            }
        }
        sb.append(added().size()).append(" added, ").append(removed().size()).append(" removed, ")
                .append(modified().size()).append(" modified, ").append(unchanged().size()).append(" unchanged\n");
        return sb.toString();
    }
}
