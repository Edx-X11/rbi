package xyz.etworks.rbicrate;

import xyz.etworks.rbicrate.VerificationReport.Code;
import xyz.etworks.rbicrate.VerificationReport.EntryResult;
import xyz.etworks.rbicrate.VerificationReport.Issue;
import xyz.etworks.rbicrate.VerificationReport.Status;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Opens a {@code .rbicrate}, audits it in full (spec section 5) and reads or extracts its files.
 *
 * <pre>{@code
 * try (CrateReader crate = CrateReader.open(path)) {
 *     if (crate.report().isVerified()) crate.extractAll(target);
 * }
 * }</pre>
 *
 * <p>Opening always verifies every SHA-256. Extraction re-hashes each file as it writes it, refuses paths that
 * would land outside the target folder, and by default refuses a crate that failed verification
 * ({@link TamperedCrateException}).
 */
public final class CrateReader implements Closeable {

    /** The {@code mimetype} entry's name. */
    public static final String MIMETYPE_NAME = "mimetype";
    /** The media type, also the exact content of the {@code mimetype} entry. */
    public static final String MEDIA_TYPE = "application/x-rbicrate";
    /** Byte offset of the {@code mimetype} file name in every crate (the end of the first local file header). */
    public static final int MAGIC_OFFSET = 30;
    /** Byte offset of the media type text: after the 30-byte header and the 8-byte name. */
    public static final int MEDIA_TYPE_OFFSET = MAGIC_OFFSET + MIMETYPE_NAME.length();
    /** The media type rbi used before format v1.0. Such crates still open (read-only). */
    public static final String LEGACY_MEDIA_TYPE = "application/vnd.rbi.crate";

    private final Path path;
    private final ZipFile zip;
    private final VerificationReport report;
    private final CrateLimits limits;

    private CrateReader(Path path, ZipFile zip, VerificationReport report, CrateLimits limits) {
        this.path = path;
        this.zip = zip;
        this.report = report;
        this.limits = limits;
    }

    /** Opens and fully verifies a crate with the default limits. */
    public static CrateReader open(Path crate) throws IOException {
        return open(crate, CrateLimits.DEFAULT);
    }

    /**
     * Opens and fully verifies a crate. Problems with the crate's contents end up in {@link #report()};
     * an {@link IOException} means the file couldn't be read at all, or isn't a zip.
     */
    public static CrateReader open(Path crate, CrateLimits limits) throws IOException {
        ZipFile zip;
        try {
            zip = new ZipFile(crate.toFile(), StandardCharsets.UTF_8);
        } catch (ZipException e) {
            throw new IOException(crate.getFileName() + " is not a ZIP archive, so it can't be a crate (" + e.getMessage() + ")", e);
        }
        try {
            VerificationReport r = audit(crate, zip, limits);
            return new CrateReader(crate, zip, r, limits);
        } catch (IOException | RuntimeException e) {
            zip.close();
            throw e;
        }
    }

    /** Verifies a crate and closes it again. Never throws for a bad crate: unreadable files give a failed report. */
    public static VerificationReport verify(Path crate) {
        return verify(crate, CrateLimits.DEFAULT);
    }

    public static VerificationReport verify(Path crate, CrateLimits limits) {
        try (CrateReader r = open(crate, limits)) {
            return r.report();
        } catch (IOException e) {
            Code code = Files.isRegularFile(crate) ? Code.NOT_A_ZIP : Code.READ_ERROR;
            return new VerificationReport(crate, null, false, List.of(new Issue(code, null, e.getMessage())), Map.of());
        }
    }

    public Path path() {
        return path;
    }

    public VerificationReport report() {
        return report;
    }

    /** The manifest, or {@code null} if it was missing or invalid (see {@link #report()}). */
    public CrateManifest manifest() {
        return report.manifest();
    }

    /** Every file name under {@code files/} in the archive, listed or not, in archive order. */
    public List<String> payloadNames() {
        List<String> out = new ArrayList<>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry z = en.nextElement();
            if (!z.isDirectory() && z.getName().startsWith(CratePaths.FILES_PREFIX)) out.add(z.getName());
        }
        return out;
    }

    /**
     * Reads up to {@code maxBytes} of a file, for previews. Works for untracked files too; the bytes are not
     * checked here (see {@link #report()} for the file's status).
     */
    public byte[] read(String cratePath, int maxBytes) throws IOException {
        ZipEntry z = zip.getEntry(cratePath);
        if (z == null || z.isDirectory() || !z.getName().equals(cratePath)) {
            throw new IOException("No file " + cratePath + " in the crate");
        }
        try (InputStream in = zip.getInputStream(z)) {
            return in.readNBytes(maxBytes);
        }
    }

    /** Opens a file's raw stream. The caller closes it; nothing is verified on the way. */
    public InputStream openStream(String cratePath) throws IOException {
        ZipEntry z = zip.getEntry(cratePath);
        if (z == null || z.isDirectory() || !z.getName().equals(cratePath)) {
            throw new IOException("No file " + cratePath + " in the crate");
        }
        return zip.getInputStream(z);
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }

    // ------------------------------------------------------------------------------------------------ extraction

    /** Thrown when extraction is asked of a crate that failed verification, without the override. */
    public static final class TamperedCrateException extends IOException {
        private static final long serialVersionUID = 1L;

        TamperedCrateException(String message) {
            super(message);
        }
    }

    /**
     * How to extract.
     *
     * @param allowTampered extract even though verification failed (files whose hash doesn't match are written too)
     * @param overwrite     replace files that already exist in the target folder
     * @param verifiedOnly  when verification failed, still extract the files that passed (each re-checked as it is
     *                      written) instead of refusing the whole crate; the rest are listed as refused
     */
    public record ExtractOptions(boolean allowTampered, boolean overwrite, boolean verifiedOnly) {
        public static final ExtractOptions SAFE = new ExtractOptions(false, false, false);

        public ExtractOptions(boolean allowTampered, boolean overwrite) {
            this(allowTampered, overwrite, false);
        }
    }

    /** What extraction did. {@code refused} maps a crate path to the reason it wasn't written. */
    public record ExtractResult(List<Path> written, List<String> skippedExisting, Map<String, String> refused) {
        public boolean clean() {
            return refused.isEmpty();
        }
    }

    /** Extracts every listed file into {@code target}, refusing a crate that failed verification. */
    public ExtractResult extractAll(Path target) throws IOException {
        return extract(target, null, ExtractOptions.SAFE);
    }

    /**
     * Extracts listed files into {@code target} (made if needed), keeping their folders relative to
     * {@code files/}.
     *
     * @param selection crate paths ({@code files/...}) to extract, or {@code null} for all; a selected
     *                  folder prefix such as {@code files/media/} takes everything under it
     */
    public ExtractResult extract(Path target, Collection<String> selection, ExtractOptions options) throws IOException {
        CrateManifest m = manifest();
        if (m == null) throw new TamperedCrateException("The crate has no valid manifest, so nothing can be extracted safely.");
        if (!report.isVerified() && !options.allowTampered() && !options.verifiedOnly()) {
            throw new TamperedCrateException("The crate failed verification (" + report.errors().size()
                    + " problem(s)); extraction stopped. Extract anyway only if you trust where it came from.");
        }
        Files.createDirectories(target);
        Path root = target.toRealPath();
        List<Path> written = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        Map<String, String> refused = new LinkedHashMap<>();
        Set<Path> writtenReal = new HashSet<>();
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
        for (CrateEntry e : m.entries()) {
            if (selection != null && !selected(e.path(), selection)) continue;
            String problem = CratePaths.problem(e.path());
            if (problem == null && windows) problem = CratePaths.windowsProblem(e.path());
            if (problem != null) {
                refused.put(e.path(), problem);
                continue;
            }
            Path out;
            try {
                out = root.resolve(e.relativePath()).normalize();
            } catch (java.nio.file.InvalidPathException bad) {
                refused.put(e.path(), "not a valid file name on this system");
                continue;
            }
            if (!out.startsWith(root) || out.equals(root)) {
                refused.put(e.path(), "would land outside the target folder");
                continue;
            }
            EntryResult r = report.result(e.path());
            if (!options.allowTampered() && (r == null || !r.status().ok())) {
                refused.put(e.path(), r == null ? "not checked" : r.status().name());
                continue;
            }
            if (Files.exists(out, LinkOption.NOFOLLOW_LINKS)) {
                // on a case-insensitive disk (Windows, macOS) "README.txt" and "Readme.txt" are the same file:
                // don't let the second one silently pass as "already there", or overwrite the first
                if (writtenReal.contains(out.toRealPath(LinkOption.NOFOLLOW_LINKS))) {
                    refused.put(e.path(), "another file in this crate has the same name here (they differ only in upper/lower case)");
                    continue;
                }
                if (!options.overwrite()) {
                    skipped.add(e.path());
                    continue;
                }
            }
            ZipEntry z = zip.getEntry(e.path());
            if (z == null || z.isDirectory()) {
                refused.put(e.path(), "missing from the archive");
                continue;
            }
            Path parent = out.getParent();
            Files.createDirectories(parent);
            // a symlinked folder inside the target must not carry files outside it
            if (!parent.toRealPath().startsWith(root)) {
                refused.put(e.path(), "a folder on the way is a link that leaves the target folder");
                continue;
            }
            Path tmp = parent.resolve("." + out.getFileName() + "." + UUID.randomUUID().toString().substring(0, 8) + ".part");
            try {
                MessageDigest md = Bytes.sha256();
                long size = 0;
                try (InputStream in = zip.getInputStream(z); OutputStream o = Files.newOutputStream(tmp)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    long cap = options.allowTampered() ? limits.maxTotalBytes() : e.size();
                    while ((n = in.read(buf)) > 0) {
                        size += n;
                        if (size > cap) break;
                        md.update(buf, 0, n);
                        o.write(buf, 0, n);
                    }
                }
                String sha = Bytes.hex(md.digest());
                if (!options.allowTampered() && (size != e.size() || !sha.equals(e.sha256()))) {
                    refused.put(e.path(), "changed since it was verified");
                    continue;
                }
                if (e.mtime() != null) {
                    try {
                        Files.setLastModifiedTime(tmp, FileTime.from(Timestamps.parse(e.mtime())));
                    } catch (RuntimeException ignored) {
                        // a strange timestamp shouldn't stop extraction
                    }
                }
                move(tmp, out);
                written.add(out);
                writtenReal.add(out.toRealPath(LinkOption.NOFOLLOW_LINKS));
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        return new ExtractResult(written, skipped, refused);
    }

    private static boolean selected(String path, Collection<String> selection) {
        if (selection.contains(path)) return true;
        for (String s : selection) {
            if (s.endsWith("/") && path.startsWith(s)) return true;
        }
        return false;
    }

    static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ------------------------------------------------------------------------------------------------ audit

    private static VerificationReport audit(Path crate, ZipFile zip, CrateLimits limits) throws IOException {
        List<Issue> issues = new ArrayList<>();
        Map<String, EntryResult> results = new LinkedHashMap<>();

        // 1. header, read straight from the file's first bytes (kept apart until we know whether this is an
        //    unsigned crate from rbi 2.1 and earlier, which never had a mimetype entry)
        List<Issue> header = new ArrayList<>();
        boolean legacy = checkHeader(crate, header);

        // all entry names: duplicates, unsafe names, unexpected root entries, limits
        List<ZipEntry> all = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<String> reportedDup = new HashSet<>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry z = en.nextElement();
            all.add(z);
            if (all.size() > limits.maxEntries()) {
                issues.addAll(0, header);
                issues.add(new Issue(Code.LIMIT_EXCEEDED, null, "more than " + limits.maxEntries() + " entries"));
                return new VerificationReport(crate, null, legacy, issues, results);
            }
            String n = z.getName();
            if (!names.add(n) && reportedDup.add(n)) {
                issues.add(new Issue(Code.DUPLICATE_ENTRY, n, "two entries share this name, so readers may disagree on its content"));
            }
        }
        if (all.isEmpty() || !all.get(0).getName().equals(MIMETYPE_NAME)) {
            if (header.isEmpty()) {
                header.add(new Issue(Code.HEADER_NOT_FIRST, null, "the central directory does not list mimetype first"));
            }
        }
        boolean unsigned = zip.getEntry(MIMETYPE_NAME) == null;

        // 2. manifest
        CrateManifest manifest = null;
        ZipEntry mz = zip.getEntry(CrateManifest.FILE_NAME);
        if (mz == null || mz.isDirectory()) {
            issues.add(new Issue(Code.MANIFEST_MISSING, null, "a crate must hold rbi-crate.json at its root"));
        } else if (mz.getSize() > limits.maxManifestBytes()) {
            issues.add(new Issue(Code.LIMIT_EXCEEDED, CrateManifest.FILE_NAME, "manifest larger than " + Bytes.human(limits.maxManifestBytes())));
        } else {
            byte[] raw;
            try (InputStream in = zip.getInputStream(mz)) {
                raw = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limits.maxManifestBytes() + 1));
            }
            if (raw.length > limits.maxManifestBytes()) {
                issues.add(new Issue(Code.LIMIT_EXCEEDED, CrateManifest.FILE_NAME, "manifest larger than " + Bytes.human(limits.maxManifestBytes())));
            } else if (raw.length >= 3 && (raw[0] & 0xff) == 0xEF && (raw[1] & 0xff) == 0xBB && (raw[2] & 0xff) == 0xBF) {
                issues.add(new Issue(Code.MANIFEST_BOM, CrateManifest.FILE_NAME, "UTF-8 without a BOM is required"));
            } else {
                String text = null;
                try {
                    text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
                } catch (CharacterCodingException e) {
                    issues.add(new Issue(Code.MANIFEST_INVALID, CrateManifest.FILE_NAME, "not valid UTF-8"));
                }
                if (text != null) {
                    if (!legacy && unsigned && LegacyCrates.looksLegacy(text)) {
                        legacy = true;   // an unsigned crate from rbi 2.1 or earlier: no header to check
                        header.clear();
                    }
                    if (legacy) {
                        try {
                            List<String> skipped = new ArrayList<>();
                            manifest = LegacyCrates.convert(text, path -> {
                                ZipEntry ze = zip.getEntry(path);
                                return ze == null || ze.isDirectory() ? -1L : ze.getSize();
                            }, skipped);
                            for (String sp : skipped) {
                                if (zip.getEntry(sp) != null) continue; // the name check below reports it
                                issues.add(new Issue(Code.UNSAFE_PATH, sp, "listed in the manifest with an unsafe path; it will never be extracted"));
                            }
                        } catch (IllegalArgumentException e) {
                            issues.add(new Issue(Code.MANIFEST_INVALID, CrateManifest.FILE_NAME, e.getMessage()));
                        }
                    } else {
                        try {
                            manifest = CrateManifest.parse(text);
                        } catch (CrateManifest.InvalidManifestException e) {
                            for (String p : e.problems()) issues.add(new Issue(Code.MANIFEST_INVALID, CrateManifest.FILE_NAME, p));
                        }
                    }
                }
            }
        }

        issues.addAll(0, header);

        // names inside the archive that are unsafe or out of place
        Set<String> listed = new LinkedHashSet<>();
        if (manifest != null) for (CrateEntry e : manifest.entries()) listed.add(e.path());
        List<Issue> placement = new ArrayList<>(); // reported after the hash results, which matter more
        for (ZipEntry z : all) {
            String n = z.getName();
            if (n.equals(MIMETYPE_NAME) || n.equals(CrateManifest.FILE_NAME)) continue;
            if (CratePaths.hasTraversal(n) || n.startsWith("/") || n.indexOf('\\') >= 0
                    || (n.length() >= 2 && n.charAt(1) == ':')) {
                placement.add(new Issue(Code.UNSAFE_PATH, n, "path traversal or absolute path; it will never be extracted"));
                results.put(n, new EntryResult(n, Status.UNSAFE_PATH, null, -1, null));
                continue;
            }
            if (z.isDirectory()) {
                if (!n.startsWith(CratePaths.FILES_PREFIX)) {
                    placement.add(new Issue(Code.UNEXPECTED_ENTRY, n, "folders belong under files/"));
                }
                continue;
            }
            if (!n.startsWith(CratePaths.FILES_PREFIX)) {
                placement.add(new Issue(Code.UNEXPECTED_ENTRY, n, "only mimetype and rbi-crate.json may sit at the root"));
            } else if (!listed.contains(n)) {
                placement.add(new Issue(Code.UNTRACKED_ENTRY, n, "present in files/ but not listed in the manifest"));
                results.put(n, new EntryResult(n, Status.UNTRACKED_ENTRY, null, Math.max(-1, z.getSize()), null));
            }
        }

        // 3. hashes and sizes
        if (manifest != null) {
            long declared = manifest.totalSize();
            if (declared > limits.maxTotalBytes()) {
                issues.add(new Issue(Code.LIMIT_EXCEEDED, null, "the manifest declares " + Bytes.human(declared)
                        + ", over the " + Bytes.human(limits.maxTotalBytes()) + " limit"));
                for (CrateEntry e : manifest.entries()) results.putIfAbsent(e.path(), new EntryResult(e.path(), Status.NOT_CHECKED, e, -1, null));
            } else {
                Map<String, EntryResult> listedResults = new LinkedHashMap<>();
                for (CrateEntry e : manifest.entries()) listedResults.put(e.path(), check(zip, e, issues));
                // listed files first, then untracked/unsafe ones
                listedResults.putAll(results);
                results = listedResults;
            }
        }

        issues.addAll(placement);
        if (manifest != null) {
            for (String note : KindChecks.notes(manifest)) issues.add(new Issue(Code.KIND_NOTE, null, note));
        }
        if (legacy) {
            issues.add(new Issue(Code.LEGACY_FORMAT, null,
                    "made by rbi before format v1.0; it opens read-only, and re-sealing upgrades it"));
        }
        return new VerificationReport(crate, manifest, legacy, issues, results);
    }

    private static EntryResult check(ZipFile zip, CrateEntry e, List<Issue> issues) throws IOException {
        ZipEntry z = zip.getEntry(e.path());
        if (z == null || z.isDirectory() || !z.getName().equals(e.path())) {
            issues.add(new Issue(Code.MISSING_ENTRY, e.path(), "listed in the manifest but not in the archive"));
            return new EntryResult(e.path(), Status.MISSING_ENTRY, e, -1, null);
        }
        MessageDigest md = Bytes.sha256();
        long size = 0;
        boolean tooLong = false;
        try (InputStream in = zip.getInputStream(z)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                size += n;
                if (size > e.size()) {
                    tooLong = true; // stop reading: longer than declared, whatever the rest holds
                    break;
                }
                md.update(buf, 0, n);
            }
        } catch (ZipException ze) {
            issues.add(new Issue(Code.HASH_MISMATCH, e.path(), "the compressed data is damaged: " + ze.getMessage()));
            return new EntryResult(e.path(), Status.HASH_MISMATCH, e, size, null);
        }
        if (tooLong || size != e.size()) {
            issues.add(new Issue(Code.SIZE_MISMATCH, e.path(), "expected " + e.size() + " bytes, found "
                    + (tooLong ? "more" : String.valueOf(size))));
            return new EntryResult(e.path(), Status.SIZE_MISMATCH, e, size, null);
        }
        String sha = Bytes.hex(md.digest());
        if (!sha.equals(e.sha256())) {
            issues.add(new Issue(Code.HASH_MISMATCH, e.path(), "expected " + e.sha256() + ", got " + sha));
            return new EntryResult(e.path(), Status.HASH_MISMATCH, e, size, sha);
        }
        return new EntryResult(e.path(), Status.OK, e, size, sha);
    }

    /** Checks the first local file header. Returns true for a legacy (pre-1.0) rbi crate header. */
    private static boolean checkHeader(Path crate, List<Issue> issues) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(crate)) {
            head = in.readNBytes(128);
        }
        HeaderInfo h = HeaderInfo.read(head);
        if (h == null) {
            issues.add(new Issue(Code.HEADER_MISSING, null, "the file does not start with a ZIP local file header"));
            return false;
        }
        if (!h.name.equals(MIMETYPE_NAME)) {
            issues.add(new Issue(Code.HEADER_NOT_FIRST, null, "the first entry is \"" + h.name + "\", not mimetype"));
            return false;
        }
        if (h.method != 0) issues.add(new Issue(Code.HEADER_COMPRESSED, MIMETYPE_NAME, "compression method " + h.method + ", expected 0 (STORED)"));
        if (h.extraLength != 0) issues.add(new Issue(Code.HEADER_EXTRA_FIELD, MIMETYPE_NAME, h.extraLength + " extra bytes; the media type must sit at offset " + MEDIA_TYPE_OFFSET));
        if ((h.flags & 0x08) != 0) issues.add(new Issue(Code.HEADER_WRONG_CONTENT, MIMETYPE_NAME, "its sizes are in a data descriptor; they must be in the header"));
        String content = h.content(head);
        if (LEGACY_MEDIA_TYPE.equals(content) && h.method == 0 && h.extraLength == 0) return true;
        if (!MEDIA_TYPE.equals(content)) {
            issues.add(new Issue(Code.HEADER_WRONG_CONTENT, MIMETYPE_NAME, "found \"" + (content == null ? "?" : content) + "\""));
        }
        return false;
    }

    /** The fields of a ZIP local file header that the header check needs. */
    record HeaderInfo(int flags, int method, long compressedSize, long size, String name, int extraLength) {

        static HeaderInfo read(byte[] b) {
            if (b.length < 30) return null;
            ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            if (bb.getInt(0) != 0x04034b50) return null;
            int nameLen = bb.getShort(26) & 0xffff;
            int extraLen = bb.getShort(28) & 0xffff;
            if (b.length < 30 + nameLen) return null;
            String name = new String(b, 30, nameLen, StandardCharsets.UTF_8);
            return new HeaderInfo(bb.getShort(6) & 0xffff, bb.getShort(8) & 0xffff,
                    bb.getInt(18) & 0xffffffffL, bb.getInt(22) & 0xffffffffL, name, extraLen);
        }

        /** The stored content of the entry, when it is STORED and fits in {@code b}. */
        String content(byte[] b) {
            if (method != 0) return null;
            int start = 30 + name.getBytes(StandardCharsets.UTF_8).length + extraLength;
            long len = size;
            if ((flags & 0x08) != 0 && len == 0) len = 22; // sizes in a data descriptor: compare the expected length
            if (len > 64 || start + len > b.length) return null;
            return new String(b, start, (int) len, StandardCharsets.US_ASCII);
        }
    }

    /** Reads every byte of a stream up to {@code max}; more is an error. */
    static byte[] readLimited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new IOException("more than " + Bytes.human(max));
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
