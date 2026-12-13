package xyz.etworks.rbicrate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The result of a full integrity audit (spec section 5): header, manifest, every hash and size, missing and
 * untracked files, unsafe paths and limits. A crate is {@linkplain #isVerified() verified} when no
 * {@linkplain Severity#ERROR error} was found; warnings (such as kind-specific notes) don't change that.
 */
public final class VerificationReport {

    /** How serious an issue is. */
    public enum Severity { ERROR, WARNING }

    /** What kind of issue was found. */
    public enum Code {
        NOT_A_ZIP("The file is not a ZIP archive"),
        HEADER_MISSING("No mimetype header"),
        HEADER_NOT_FIRST("mimetype is not the first entry"),
        HEADER_COMPRESSED("mimetype is compressed (must be STORED)"),
        HEADER_EXTRA_FIELD("mimetype header has extra field bytes"),
        HEADER_WRONG_CONTENT("mimetype does not say application/x-rbicrate"),
        MANIFEST_MISSING("No rbi-crate.json"),
        MANIFEST_BOM("rbi-crate.json starts with a byte order mark"),
        MANIFEST_INVALID("rbi-crate.json breaks the schema"),
        HASH_MISMATCH("SHA-256 does not match"),
        SIZE_MISMATCH("Size does not match"),
        MISSING_ENTRY("Listed file is missing"),
        UNTRACKED_ENTRY("File is not listed in the manifest"),
        UNEXPECTED_ENTRY("Entry outside files/"),
        UNSAFE_PATH("Unsafe path"),
        DUPLICATE_ENTRY("Entry name appears twice"),
        LIMIT_EXCEEDED("Safety limit exceeded"),
        READ_ERROR("Could not read the crate"),
        LEGACY_FORMAT("Legacy rbi crate"),
        KIND_NOTE("Kind-specific note");

        private final String title;

        Code(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }

        /** Every code is an error except the legacy-format and kind notes. */
        public Severity severity() {
            return this == LEGACY_FORMAT || this == KIND_NOTE ? Severity.WARNING : Severity.ERROR;
        }
    }

    /** One problem; {@code path} is the zip entry it concerns, or {@code null} for the crate as a whole. */
    public record Issue(Code code, String path, String message) {
        public Severity severity() {
            return code.severity();
        }

        @Override
        public String toString() {
            return code + (path == null ? "" : " " + path) + ": " + message;
        }
    }

    /** Per-file outcome of the hash audit. */
    public enum Status {
        OK, HASH_MISMATCH, SIZE_MISMATCH, MISSING_ENTRY, UNTRACKED_ENTRY, UNSAFE_PATH, NOT_CHECKED;

        public boolean ok() {
            return this == OK;
        }
    }

    /**
     * What was found for one file.
     *
     * @param actualSize   bytes read (may stop at expected size + 1 when a file is too long), or -1 if unread
     * @param actualSha256 the digest of what was read, or {@code null} if unread or cut short
     */
    public record EntryResult(String path, Status status, CrateEntry expected, long actualSize, String actualSha256) {
    }

    private final Path crate;
    private final CrateManifest manifest;
    private final boolean legacy;
    private final List<Issue> issues;
    private final Map<String, EntryResult> entries;

    VerificationReport(Path crate, CrateManifest manifest, boolean legacy, List<Issue> issues, Map<String, EntryResult> entries) {
        this.crate = crate;
        this.manifest = manifest;
        this.legacy = legacy;
        this.issues = List.copyOf(issues);
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    /** The crate file this report is about. */
    public Path crate() {
        return crate;
    }

    /** The parsed manifest, or {@code null} if it was missing or invalid. */
    public CrateManifest manifest() {
        return manifest;
    }

    /** Whether this crate was made by rbi before format v1.0 (opened read-only; re-seal to upgrade). */
    public boolean isLegacy() {
        return legacy;
    }

    public List<Issue> issues() {
        return issues;
    }

    public List<Issue> errors() {
        return issues.stream().filter(i -> i.severity() == Severity.ERROR).toList();
    }

    public List<Issue> warnings() {
        return issues.stream().filter(i -> i.severity() == Severity.WARNING).toList();
    }

    /** Per-file results: every listed file, then every untracked one, in archive order. */
    public Map<String, EntryResult> entries() {
        return entries;
    }

    /** The result for one path, or {@code null}. */
    public EntryResult result(String path) {
        return entries.get(path);
    }

    /** True when there is no error: header, manifest, hashes and completeness all check out. */
    public boolean isVerified() {
        return issues.stream().noneMatch(i -> i.severity() == Severity.ERROR);
    }

    /** True when at least one code in {@code codes} was reported. */
    public boolean has(Code code) {
        return issues.stream().anyMatch(i -> i.code() == code);
    }

    public long count(Status status) {
        return entries.values().stream().filter(e -> e.status() == status).count();
    }

    /** A plain-text report, one finding per line, as {@code rbicrate --verify} prints it. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append(isVerified() ? "VERIFIED  " : "TAMPERED  ").append(crate == null ? "" : crate.getFileName()).append('\n');
        if (manifest != null) {
            sb.append("  name:    ").append(manifest.name()).append('\n');
            sb.append("  kind:    ").append(manifest.kind().id()).append('\n');
            sb.append("  id:      ").append(manifest.id()).append('\n');
            sb.append("  created: ").append(manifest.created());
            if (manifest.modified() != null) sb.append("  (re-sealed ").append(manifest.modified()).append(')');
            sb.append('\n');
            sb.append("  files:   ").append(count(Status.OK)).append(" of ").append(manifest.entries().size())
                    .append(" verified, ").append(Bytes.human(manifest.totalSize())).append('\n');
        }
        for (Issue i : issues) {
            sb.append(i.severity() == Severity.ERROR ? "  x " : "  ! ").append(i.code().title());
            if (i.path() != null) sb.append(": ").append(i.path());
            if (i.message() != null && !i.message().isBlank()) sb.append(" (").append(i.message()).append(')');
            sb.append('\n');
        }
        return sb.toString();
    }

    /** The report as a JSON object (for {@code --verify --json} and tools). */
    public Map<String, Object> toJsonObject() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("crate", crate == null ? null : crate.toString());
        m.put("verified", isVerified());
        m.put("legacy", legacy);
        if (manifest != null) {
            m.put("name", manifest.name());
            m.put("kind", manifest.kind().id());
            m.put("id", manifest.id());
        }
        List<Object> is = new ArrayList<>();
        for (Issue i : issues) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("code", i.code().name());
            o.put("severity", i.severity().name());
            if (i.path() != null) o.put("path", i.path());
            o.put("message", i.message());
            is.add(o);
        }
        m.put("issues", is);
        List<Object> es = new ArrayList<>();
        for (EntryResult r : entries.values()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("path", r.path());
            o.put("status", r.status().name());
            if (r.expected() != null) o.put("expectedSha256", r.expected().sha256());
            if (r.actualSha256() != null) o.put("actualSha256", r.actualSha256());
            if (r.actualSize() >= 0) o.put("actualSize", r.actualSize());
            es.add(o);
        }
        m.put("entries", es);
        return m;
    }

    @Override
    public String toString() {
        return toText();
    }
}
