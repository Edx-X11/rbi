package xyz.etworks.rbicrate;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Writes {@code .rbicrate} files, new or re-sealed.
 *
 * <pre>{@code
 * CratePacker.create()
 *     .kind(CrateKind.PROJECT_ARCHIVE).name("Harborlight")
 *     .addDirectory(projectDir, IgnoreRules.defaults())
 *     .pack(Path.of("harborlight.rbicrate"));
 * }</pre>
 *
 * <p>The layout always follows the spec: {@code mimetype} first and STORED with no extra field (so
 * {@code mimetypeapplication/x-rbicrate} sits at byte 30), then {@code rbi-crate.json}, then the payload under
 * {@code files/}. Writing goes to {@code <name>.rbicrate.tmp}, which is flushed to disk, verified in full, and
 * only then moved over the target in one step, so an interrupted write never damages an existing crate.
 */
public final class CratePacker {

    /** The zip comment written into every crate. */
    public static final String ZIP_COMMENT = "RBI crate (.rbicrate v1.0): https://edx-x11.github.io/rbicrate/";

    /** Something that can supply a file's bytes, possibly more than once. */
    public interface Source {
        InputStream open() throws IOException;

        /** Last-modified time to record, or {@code null}. */
        default String mtime() {
            return null;
        }
    }

    /** A file on disk. */
    public record FileSource(Path file) implements Source {
        @Override
        public InputStream open() throws IOException {
            return Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
        }

        @Override
        public String mtime() {
            try {
                return Timestamps.format(Files.getLastModifiedTime(file));
            } catch (IOException e) {
                return null;
            }
        }
    }

    /** Bytes in memory. */
    public record BytesSource(byte[] data, String mtime) implements Source {
        @Override
        public InputStream open() {
            return new ByteArrayInputStream(data);
        }
    }

    /** A file inside another crate, as kept when re-sealing. */
    record ZipEntrySource(ZipFile zip, String name, String mtime) implements Source {
        @Override
        public InputStream open() throws IOException {
            ZipEntry z = zip.getEntry(name);
            if (z == null) throw new IOException(name + " vanished from the source crate");
            return zip.getInputStream(z);
        }
    }

    /** What a pack produced. */
    public record PackResult(Path crate, CrateManifest manifest, VerificationReport report) {
        public int files() {
            return manifest.entries().size();
        }

        public long bytes() {
            return manifest.totalSize();
        }
    }

    /** Progress callback: called once per file in each of the two passes (hashing, writing). */
    public interface Progress {
        void update(String phase, int done, int total, String path);
    }

    private final CrateManifest.Builder manifest = CrateManifest.builder();
    private final Map<String, Source> sources = new TreeMap<>();
    private final List<Closeable> toClose = new ArrayList<>();
    private Progress progress = (phase, done, total, path) -> { };
    private CrateLimits limits = CrateLimits.DEFAULT;
    private boolean resealing;

    private CratePacker() {
        manifest.createdBy("rbicrate", CratePacker.class.getPackage().getImplementationVersion(), null);
    }

    /** A packer for a new crate. */
    public static CratePacker create() {
        return new CratePacker();
    }

    /**
     * A packer that re-seals an existing crate: it starts with the crate's metadata and files, keeps
     * {@code created}, and will write a new {@code id} and {@code modified} time. A crate that fails
     * verification is refused unless {@code force}, since re-sealing would bless whatever was tampered with.
     * Untracked files are never carried over.
     */
    public static CratePacker reseal(Path crate, boolean force) throws IOException {
        CrateReader reader = CrateReader.open(crate);
        try {
            VerificationReport r = reader.report();
            if (r.manifest() == null) throw new IOException("The crate has no valid manifest; there is nothing to re-seal.");
            if (!r.isVerified() && !force) {
                throw new CrateReader.TamperedCrateException("The crate failed verification; re-sealing would seal in the changes. "
                        + "Use force only if you have checked the files.");
            }
            CratePacker p = new CratePacker();
            CrateManifest m = r.manifest();
            p.manifest.kind(m.kind()).name(m.name()).description(m.description()).created(m.created())
                    .createdBy(m.createdBy()).tags(m.tags()).meta(m.meta());
            if (m.meta() != null && m.meta().containsKey("legacyFormat")) {
                Map<String, Object> meta = new java.util.LinkedHashMap<>(m.meta());
                meta.remove("legacyFormat");
                p.manifest.meta(meta);
            }
            ZipFile zip = new ZipFile(crate.toFile(), StandardCharsets.UTF_8);
            p.toClose.add(zip);
            for (CrateEntry e : m.entries()) {
                VerificationReport.EntryResult er = r.result(e.path());
                if (er != null && er.status() == VerificationReport.Status.MISSING_ENTRY) continue;
                p.sources.put(e.path(), new ZipEntrySource(zip, e.path(), e.mtime()));
            }
            p.resealing = true;
            return p;
        } finally {
            reader.close();
        }
    }

    public CratePacker kind(CrateKind kind) { manifest.kind(kind); return this; }
    public CratePacker name(String name) { manifest.name(name); return this; }
    public CratePacker description(String description) { manifest.description(description); return this; }
    public CratePacker tags(List<String> tags) { manifest.tags(tags); return this; }
    public CratePacker meta(Map<String, Object> meta) { manifest.meta(meta); return this; }
    public CratePacker putMeta(String key, Object value) { manifest.putMeta(key, value); return this; }
    public CratePacker createdBy(String tool, String version, String author) { manifest.createdBy(tool, version, author); return this; }
    public CratePacker progress(Progress progress) { this.progress = progress; return this; }
    public CratePacker limits(CrateLimits limits) { this.limits = limits; return this; }

    /** The metadata collected so far (for editors that show and change it). */
    public CrateManifest.Builder manifestBuilder() {
        return manifest;
    }

    /** Adds every file under {@code dir} that {@code rules} keeps, at {@code files/<relative path>}. */
    public CratePacker addDirectory(Path dir, IgnoreRules rules) throws IOException {
        return addDirectory(dir, "", rules);
    }

    /** Adds every file under {@code dir} at {@code files/<prefix>/<relative path>}. */
    public CratePacker addDirectory(Path dir, String prefix, IgnoreRules rules) throws IOException {
        String pre = prefix == null || prefix.isEmpty() ? "" : (prefix.endsWith("/") ? prefix : prefix + "/");
        for (String rel : rules.collect(dir)) addFile(dir.resolve(rel), pre + rel);
        return this;
    }

    /** Adds one file at {@code files/<relPath>}, replacing anything already there. */
    public CratePacker addFile(Path file, String relPath) {
        sources.put(CratePaths.require(CratePaths.toCrate(relPath)), new FileSource(file));
        return this;
    }

    /** Adds bytes at {@code files/<relPath>}. */
    public CratePacker addBytes(String relPath, byte[] data) {
        sources.put(CratePaths.require(CratePaths.toCrate(relPath)), new BytesSource(data.clone(), Timestamps.now()));
        return this;
    }

    /** Removes {@code files/<relPath>}, or everything under it when it ends with {@code /}. */
    public CratePacker remove(String relPath) {
        String p = CratePaths.toCrate(relPath);
        if (p.endsWith("/")) sources.keySet().removeIf(k -> k.startsWith(p));
        else sources.remove(p);
        return this;
    }

    /** Crate paths that will be packed, sorted. */
    public List<String> paths() {
        return List.copyOf(sources.keySet());
    }

    /** Whether this packer was made by {@link #reseal}. */
    public boolean isResealing() {
        return resealing;
    }

    /** Writes the crate to {@code out} atomically (via {@code out + ".tmp"}) and returns its verified report. */
    public PackResult pack(Path out) throws IOException {
        try {
            return doPack(out);
        } finally {
            closeSources();
        }
    }

    private PackResult doPack(Path out) throws IOException {
        if (sources.isEmpty()) throw new IOException("Nothing to pack: no files were added.");
        if (sources.size() > limits.maxEntries() - 2) throw new IOException("Too many files for one crate (" + sources.size() + ")");
        String name = manifest.name();
        if (name == null || name.isBlank()) {
            String fn = out.getFileName().toString();
            manifest.name(fn.toLowerCase(java.util.Locale.ROOT).endsWith(".rbicrate") ? fn.substring(0, fn.length() - 9) : fn);
        }
        if (resealing) manifest.newId().modified(Timestamps.now());

        // pass 1: hash everything so the manifest can be written before the payload
        List<CrateEntry> entries = new ArrayList<>();
        List<Long> crcs = new ArrayList<>();
        int total = sources.size();
        int done = 0;
        long sum = 0;
        for (Map.Entry<String, Source> s : sources.entrySet()) {
            progress.update("Hashing", done++, total, s.getKey());
            MessageDigest md = Bytes.sha256();
            CRC32 crc = new CRC32();
            long size = 0;
            try (InputStream in = s.getValue().open()) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                    crc.update(buf, 0, n);
                    size += n;
                }
            }
            sum += size;
            if (sum > limits.maxTotalBytes()) throw new IOException("The files add up to more than " + Bytes.human(limits.maxTotalBytes()));
            entries.add(new CrateEntry(s.getKey(), size, Bytes.hex(md.digest()), s.getValue().mtime(), MediaTypes.guess(s.getKey())));
            crcs.add(crc.getValue());
        }
        progress.update("Hashing", total, total, null);
        CrateManifest m = manifest.entries(entries).build();
        byte[] manifestBytes = m.toJson().getBytes(StandardCharsets.UTF_8);

        Path target = out.toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.deleteIfExists(tmp);
        boolean moved = false;
        try {
            // pass 2: write, checking every file is still what pass 1 hashed
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                OutputStream raw = Channels.newOutputStream(ch);
                ZipOutputStream zip = new ZipOutputStream(new java.io.BufferedOutputStream(raw, 1 << 16), StandardCharsets.UTF_8);
                zip.setComment(ZIP_COMMENT);
                writeMimetype(zip);
                ZipEntry mz = new ZipEntry(CrateManifest.FILE_NAME);
                mz.setMethod(ZipEntry.DEFLATED);
                zip.putNextEntry(mz);
                zip.write(manifestBytes);
                zip.closeEntry();
                done = 0;
                for (int i = 0; i < entries.size(); i++) {
                    CrateEntry e = entries.get(i);
                    progress.update("Writing", done++, total, e.path());
                    ZipEntry z = new ZipEntry(e.path());
                    if (MediaTypes.isCompressed(e.path())) {
                        z.setMethod(ZipEntry.STORED);
                        z.setSize(e.size());
                        z.setCompressedSize(e.size());
                        z.setCrc(crcs.get(i));
                    } else {
                        z.setMethod(ZipEntry.DEFLATED);
                    }
                    setDosTime(z, e.mtime());
                    zip.putNextEntry(z);
                    MessageDigest md = Bytes.sha256();
                    long size = 0;
                    try (InputStream in = sources.get(e.path()).open()) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            size += n;
                            if (size > e.size()) break;
                            md.update(buf, 0, n);
                            zip.write(buf, 0, n);
                        }
                    }
                    if (size != e.size() || !Bytes.hex(md.digest()).equals(e.sha256())) {
                        throw new IOException(e.relativePath() + " changed while it was being packed; nothing was written. Try again.");
                    }
                    zip.closeEntry();
                }
                zip.finish();
                zip.flush();
                ch.force(true);
                zip.close();
            }
            progress.update("Writing", total, total, null);
            closeSources(); // Windows can't replace a file that is still open (re-sealing in place)

            // verify what landed on disk before it replaces anything
            progress.update("Verifying", 0, 1, null);
            VerificationReport report = CrateReader.verify(tmp, limits);
            if (!report.isVerified()) {
                throw new IOException("The new crate failed its own verification, so it was not saved:\n" + report.toText());
            }
            CrateReader.move(tmp, target);
            moved = true;
            progress.update("Verifying", 1, 1, null);
            return new PackResult(target, m, rebind(report, target));
        } finally {
            if (!moved) Files.deleteIfExists(tmp);
        }
    }

    private static VerificationReport rebind(VerificationReport r, Path crate) {
        return new VerificationReport(crate, r.manifest(), r.isLegacy(), r.issues(), r.entries());
    }

    /** Writes the 22-byte mimetype entry: STORED, CRC and sizes known up front, no extra field. */
    static void writeMimetype(ZipOutputStream zip) throws IOException {
        byte[] type = CrateReader.MEDIA_TYPE.getBytes(StandardCharsets.US_ASCII);
        ZipEntry e = new ZipEntry(CrateReader.MIMETYPE_NAME);
        e.setMethod(ZipEntry.STORED);
        e.setSize(type.length);
        e.setCompressedSize(type.length);
        CRC32 crc = new CRC32();
        crc.update(type);
        e.setCrc(crc.getValue());
        // a DOS-range time keeps Java from adding an extended-timestamp extra field
        e.setTime(Instant.parse("2020-01-01T00:00:00Z").toEpochMilli());
        zip.putNextEntry(e);
        zip.write(type);
        zip.closeEntry();
    }

    private static void setDosTime(ZipEntry z, String mtime) {
        long t = System.currentTimeMillis();
        if (mtime != null) {
            try {
                t = Timestamps.parse(mtime).toEpochMilli();
            } catch (RuntimeException ignored) {
                // keep now
            }
        }
        // DOS times run 1980-2107; outside that Java would add an extra field, which is allowed but pointless
        long min = Instant.parse("1980-01-02T00:00:00Z").toEpochMilli();
        long max = Instant.parse("2107-12-30T00:00:00Z").toEpochMilli();
        z.setTime(Math.max(min, Math.min(max, t)));
    }

    private void closeSources() {
        for (Closeable c : toClose) {
            try {
                c.close();
            } catch (IOException ignored) {
                // closing a read-only zip can't lose data
            }
        }
        toClose.clear();
    }
}
