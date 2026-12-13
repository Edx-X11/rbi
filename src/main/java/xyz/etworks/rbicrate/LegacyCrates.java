package xyz.etworks.rbicrate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Reads the manifests of crates made by {@code rbi crate} before format v1.0 ({@code "format": "rbi-crate"}):
 * format 2 (media type {@code application/vnd.rbi.crate}, from rbi 2.2 and EDX Quill) and the unsigned
 * {@code .crate.zip} files of rbi 2.1 and earlier, whose manifest may leave out file sizes. They become
 * {@link CrateKind#PROJECT_ARCHIVE} manifests (or {@link CrateKind#QUILL_DOC} when EDX Quill packed them) so they can
 * be viewed and verified; re-sealing writes a v1.0 crate.
 */
final class LegacyCrates {

    private LegacyCrates() {
    }

    /** Whether manifest text is an earlier rbi crate's ({@code "format": "rbi-crate"}). */
    static boolean looksLegacy(String json) {
        try {
            return CrateJson.parse(json) instanceof Map<?, ?> m && "rbi-crate".equals(m.get("format"));
        } catch (CrateJson.JsonException e) {
            return false;
        }
    }

    /** For tests and simple callers: sizes must all be in the manifest. */
    static CrateManifest convert(String json) {
        return convert(json, p -> -1L, new java.util.ArrayList<>());
    }

    /**
     * Converts an earlier manifest. Files listed without a size take {@code zipSize} of their entry (or 0 when
     * missing, which then shows as a missing file). Files listed with an unsafe path are left out and named in
     * {@code skipped}.
     */
    static CrateManifest convert(String json, Function<String, Long> zipSize, List<String> skipped) {
        Object root;
        try {
            root = CrateJson.parse(json);
        } catch (CrateJson.JsonException e) {
            throw new IllegalArgumentException("not valid JSON: " + e.getMessage());
        }
        if (!(root instanceof Map<?, ?> m) || !"rbi-crate".equals(m.get("format"))) {
            throw new IllegalArgumentException("not an rbi crate manifest (no \"format\": \"rbi-crate\")");
        }
        String by = m.get("packedBy") instanceof String s ? s : "rbi";
        boolean quill = by.startsWith("EDX Quill");
        CrateManifest.Builder b = CrateManifest.builder()
                .kind(quill ? CrateKind.QUILL_DOC : CrateKind.PROJECT_ARCHIVE)
                // legacy crates have no id: derive a stable one from the manifest so the same crate always shows the same id
                .id(UUID.nameUUIDFromBytes(json.getBytes(StandardCharsets.UTF_8)).toString())
                .name(m.get("label") instanceof String s && !s.isBlank() ? s : "Unlabelled crate");
        if (m.get("packedAt") instanceof String s && Timestamps.isValid(s)) b.created(Timestamps.format(Timestamps.parse(s)));
        b.createdBy(by, m.get("formatVersion") == null ? null : "format " + m.get("formatVersion"), null);
        b.putMeta("legacyFormat", "rbi-crate/2");
        if (m.get("files") instanceof List<?> files) {
            for (Object o : files) {
                if (!(o instanceof Map<?, ?> f)) throw new IllegalArgumentException("a files[] item is not an object");
                if (!(f.get("path") instanceof String p) || !(f.get("sha256") instanceof String sha)) {
                    throw new IllegalArgumentException("a files[] item lacks path or sha256");
                }
                String cratePath = "files/" + p;
                if (p.indexOf('\\') >= 0 || CratePaths.problem(cratePath) != null) {
                    skipped.add(cratePath);
                    continue;
                }
                String hash = sha.toLowerCase(java.util.Locale.ROOT);
                if (!CrateEntry.SHA256.matcher(hash).matches()) throw new IllegalArgumentException("a files[] item has a bad sha256");
                long size = f.get("bytes") instanceof Long l ? l : Math.max(0, zipSize.apply(cratePath));
                b.addEntry(new CrateEntry(cratePath, size, hash, null, MediaTypes.guess(p)));
            }
        }
        if (quill) {
            CrateManifest built = b.build();
            for (CrateEntry e : built.entries()) {
                if (e.path().endsWith(".quill.json")) return built.toBuilder().putMeta("primaryFile", e.path()).build();
            }
            return built;
        }
        return b.build();
    }
}
