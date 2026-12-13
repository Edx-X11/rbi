package io.github.edxx11.rbi.ow2;

import io.github.edxx11.rbi.archive.ArchiveEntry;
import io.github.edxx11.rbi.util.AtomicFiles;
import io.github.edxx11.rbi.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * OW2's black-market crates: the {@code .rbicrate} file type, for moving work between machines, worlds or people.
 *
 * <p>A crate is a zip container with a fixed start, the way {@code .jar}, {@code .epub} and {@code .odt} files are:
 * <ol>
 *   <li>{@code mimetype}, stored uncompressed, containing {@value #MEDIA_TYPE}. That puts the bytes
 *       {@code mimetypeapplication/vnd.rbi.crate} at offset 30 of every crate, which is how systems recognise one
 *       whatever it's called;</li>
 *   <li>{@code files/...}: the files, deflated;</li>
 *   <li>{@code rbi-crate.json}: the manifest (label, who packed it, and every file's size, SHA-256 and filing).</li>
 * </ol>
 * Because it's a zip, 7-Zip or WinRAR can still open a crate in an emergency. Unpacking with rbi checks every file
 * against the manifest, refuses paths that would land outside the target folder, and stops oversized ("zip bomb")
 * crates. Crates from before 2.2 ({@code .crate.zip}, no {@code mimetype}) still open.
 */
public final class Crate {

    /** The crate media type, also the contents of the {@code mimetype} entry. */
    public static final String MEDIA_TYPE = "application/vnd.rbi.crate";
    public static final String EXTENSION = ".rbicrate";
    public static final int FORMAT_VERSION = 2;
    static final String MIMETYPE = "mimetype";
    /** Where the media type starts in every crate: the 30-byte local file header plus the 8-byte name. */
    static final int SIGNATURE_OFFSET = 30 + MIMETYPE.length();
    static final String MANIFEST = "rbi-crate.json";
    static final String FILES = "files/";
    /** Total unpacked size allowed. */
    public static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    public static final int MAX_FILES = 100_000;
    private static final long MAX_MANIFEST_BYTES = 64L * 1024 * 1024;

    private Crate() {
    }

    /** What went into a crate. */
    public record Packed(Path crate, int files, long bytes) {
    }

    /** What came out of one. */
    public record Unpacked(int written, List<String> counterfeit, List<String> refused, List<String> skippedExisting) {
        public boolean clean() {
            return counterfeit.isEmpty() && refused.isEmpty();
        }
    }

    /**
     * Packs files from {@code root} into {@code out}.
     *
     * @param label a name for the shipment, shown when it's opened
     */
    public static Packed pack(Path root, List<ArchiveEntry> entries, Path out, String label) {
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("Nothing to pack: no archived files matched.");
        }
        List<Map<String, Object>> manifest = new ArrayList<>();
        long total = 0;
        try {
            Path dir = out.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, ".crate-", ".tmp");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
                zip.setComment("RBI crate: open it with rbi (https://rbi.etworks.xyz/)");
                byte[] type = MEDIA_TYPE.getBytes(StandardCharsets.US_ASCII);
                ZipEntry mt = new ZipEntry(MIMETYPE);
                mt.setMethod(ZipEntry.STORED);
                mt.setSize(type.length);
                mt.setCompressedSize(type.length);
                CRC32 crc = new CRC32();
                crc.update(type);
                mt.setCrc(crc.getValue());
                zip.putNextEntry(mt);
                zip.write(type);
                zip.closeEntry();
                for (ArchiveEntry e : entries) {
                    Path src = root.resolve(e.path());
                    if (!Files.isRegularFile(src)) continue;
                    zip.putNextEntry(new ZipEntry(FILES + e.path()));
                    String sha;
                    long size;
                    try (InputStream in = new DigestInputStream(Files.newInputStream(src), sha256())) {
                        size = in.transferTo(zip);
                        sha = HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
                    }
                    zip.closeEntry();
                    total += size;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("path", e.path());
                    m.put("sha256", sha);
                    m.put("bytes", size);
                    m.put("world", e.world() == null ? null : e.world().id());
                    m.put("owner", e.owner() == null ? null : e.owner().id());
                    m.put("department", e.department().id());
                    m.put("tags", e.tags());
                    m.put("notes", e.notes());
                    manifest.add(m);
                }
                Map<String, Object> head = new LinkedHashMap<>();
                head.put("format", "rbi-crate");
                head.put("formatVersion", FORMAT_VERSION);
                head.put("label", label == null || label.isBlank() ? "Unlabelled crate" : label);
                head.put("packedBy", "OW2 Import/Export, RBIndustries");
                head.put("packedAt", Instant.now().toString());
                head.put("files", manifest);
                zip.putNextEntry(new ZipEntry(MANIFEST));
                zip.write(Json.write(head).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            AtomicFiles.move(tmp, out);
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't pack the crate: " + e.getMessage(), e);
        }
        return new Packed(out, manifest.size(), total);
    }

    /** Whether the file starts like a {@code .rbicrate} (the {@code mimetype} entry). Older crates don't. */
    public static boolean hasSignature(Path file) {
        byte[] want = (MIMETYPE + MEDIA_TYPE).getBytes(StandardCharsets.US_ASCII);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(SIGNATURE_OFFSET + MEDIA_TYPE.length());
            if (head.length < SIGNATURE_OFFSET + MEDIA_TYPE.length()) return false;
            if (head[0] != 'P' || head[1] != 'K' || head[2] != 3 || head[3] != 4) return false;
            return java.util.Arrays.equals(head, 30, head.length, want, 0, want.length);
        } catch (IOException e) {
            return false;
        }
    }

    /** {@code name.rbicrate} for a name without an extension; anything else is left alone. */
    public static Path withExtension(Path p) {
        String n = p.getFileName().toString();
        return n.contains(".") ? p : p.resolveSibling(n + EXTENSION);
    }

    /** The folder a crate unpacks into by default: next to it, named after it, never an existing folder. */
    public static Path defaultDestination(Path crate) {
        String n = crate.getFileName().toString();
        for (String ext : new String[]{".crate.zip", EXTENSION, ".crate", ".zip"}) {
            if (n.toLowerCase(java.util.Locale.ROOT).endsWith(ext) && n.length() > ext.length()) {
                n = n.substring(0, n.length() - ext.length());
                break;
            }
        }
        Path dir = crate.toAbsolutePath().getParent();
        Path d = dir.resolve(n);
        for (int i = 2; Files.exists(d); i++) d = dir.resolve(n + " (" + i + ")");
        return d;
    }

    /** Reads only the manifest: what's inside, without unpacking. */
    public static Map<?, ?> manifest(Path crate) {
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(crate))) {
            ZipEntry z;
            while ((z = zip.getNextEntry()) != null) {
                if (z.getName().equals(MANIFEST)) {
                    byte[] data = readLimited(zip, MAX_MANIFEST_BYTES);
                    if (Json.parse(new String(data, StandardCharsets.UTF_8)) instanceof Map<?, ?> m && "rbi-crate".equals(m.get("format"))) {
                        return m;
                    }
                    break;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't read the crate: " + e.getMessage(), e);
        }
        throw new IllegalArgumentException(crate + " isn't an RBI crate (no " + MANIFEST + ").");
    }

    /**
     * Unpacks into {@code target}. Files whose contents don't match the manifest are "counterfeit" and are
     * not written. Existing files are kept unless {@code overwrite}.
     */
    public static Unpacked unpack(Path crate, Path target, boolean overwrite) {
        Map<?, ?> head = manifest(crate);
        Map<String, String> expected = new LinkedHashMap<>();
        if (head.get("files") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m && m.get("path") instanceof String p && m.get("sha256") instanceof String s) {
                    expected.put(p, s);
                }
            }
        }
        Path dest = target.toAbsolutePath().normalize();
        List<String> counterfeit = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int written = 0;
        int seen = 0;
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(crate))) {
            Files.createDirectories(dest);
            ZipEntry z;
            while ((z = zip.getNextEntry()) != null) {
                String name = z.getName();
                if (z.isDirectory() || !name.startsWith(FILES)) continue;
                if (++seen > MAX_FILES) throw new IllegalStateException("The crate has more than " + MAX_FILES + " files; refusing it.");
                String rel = name.substring(FILES.length());
                Path out = dest.resolve(rel).normalize();
                if (rel.isEmpty() || rel.contains("\\") || !out.startsWith(dest) || !expected.containsKey(rel)) {
                    refused.add(rel);
                    continue;
                }
                if (Files.exists(out) && !overwrite) {
                    skipped.add(rel);
                    continue;
                }
                Files.createDirectories(out.getParent());
                Path tmp = Files.createTempFile(out.getParent(), ".unpack-", ".tmp");
                try {
                    MessageDigest md = sha256();
                    long size = 0;
                    try (OutputStream o = Files.newOutputStream(tmp)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = zip.read(buf)) > 0) {
                            size += n;
                            total += n;
                            if (total > MAX_TOTAL_BYTES) {
                                throw new IllegalStateException("The crate unpacks to more than 2 GB; refusing it.");
                            }
                            md.update(buf, 0, n);
                            o.write(buf, 0, n);
                        }
                    }
                    if (!HexFormat.of().formatHex(md.digest()).equals(expected.get(rel))) {
                        counterfeit.add(rel);
                        continue;
                    }
                    AtomicFiles.move(tmp, out);
                    written++;
                } finally {
                    Files.deleteIfExists(tmp);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't unpack the crate: " + e.getMessage(), e);
        }
        return new Unpacked(written, counterfeit, refused, skipped);
    }

    private static byte[] readLimited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new IllegalStateException("The crate's manifest is too large.");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
