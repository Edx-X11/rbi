package io.github.edxx11.rbi.ow2;

import io.github.edxx11.rbi.Rbi;
import io.github.edxx11.rbi.archive.ArchiveEntry;
import xyz.etworks.rbicrate.CrateEntry;
import xyz.etworks.rbicrate.CrateKind;
import xyz.etworks.rbicrate.CrateManifest;
import xyz.etworks.rbicrate.CratePacker;
import xyz.etworks.rbicrate.CratePaths;
import xyz.etworks.rbicrate.CrateReader;
import xyz.etworks.rbicrate.VerificationReport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OW2's black-market crates: the {@code .rbicrate} file type, for moving work between machines, worlds or people.
 *
 * <p>Crates follow the shared <a href="https://github.com/Edx-X11/rbicrate">.rbicrate v1.0 format</a>, written and
 * checked by the {@code xyz.etworks.rbicrate} library: {@code mimetype} first (so {@code mimetypeapplication/x-rbicrate}
 * sits at byte 30 of every crate), then {@code rbi-crate.json} with every file's size and SHA-256, then the files
 * under {@code files/}. rbi packs them as {@code project-archive} crates and keeps each file's world, owner,
 * department, tags and notes in the manifest's {@code meta.rbi}. Crates from earlier rbi versions and from EDX
 * Quill still open; RBI Crate (and {@code rbi crate}) checks them the same way.
 */
public final class Crate {

    /** The crate media type, also the contents of the {@code mimetype} entry. */
    public static final String MEDIA_TYPE = CrateReader.MEDIA_TYPE;
    public static final String EXTENSION = ".rbicrate";

    private Crate() {
    }

    /** What went into a crate. */
    public record Packed(Path crate, int files, long bytes) {
    }

    /** What came out of one. Paths are relative to {@code files/}. */
    public record Unpacked(int written, List<String> counterfeit, List<String> refused, List<String> skippedExisting) {
        public boolean clean() {
            return counterfeit.isEmpty() && refused.isEmpty();
        }
    }

    /** One file in a crate, as {@code open} and {@code peek} show it. */
    public record Item(String path, long bytes, String world, String owner, VerificationReport.Status status) {
    }

    /** What a crate holds and whether it checks out. */
    public record Contents(String label, String created, String packedBy, String kind, boolean legacy, boolean verified,
                           List<Item> files, List<String> problems) {
        public long bytes() {
            long t = 0;
            for (Item i : files) t += i.bytes();
            return t;
        }
    }

    /**
     * Packs files from {@code root} into {@code out}, written atomically and verified before it replaces anything.
     *
     * @param label a name for the shipment, shown when it's opened
     */
    public static Packed pack(Path root, List<ArchiveEntry> entries, Path out, String label) {
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("Nothing to pack: no archived files matched.");
        }
        CratePacker p = CratePacker.create()
                .kind(CrateKind.PROJECT_ARCHIVE)
                .name(label == null || label.isBlank() ? "Unlabelled crate" : label)
                .createdBy("rbi", Rbi.VERSION, "OW2 Import/Export, RBIndustries");
        Map<String, Object> filing = new LinkedHashMap<>();
        int added = 0;
        for (ArchiveEntry e : entries) {
            Path src = root.resolve(e.path());
            if (!Files.isRegularFile(src)) continue;
            p.addFile(src, e.path());
            added++;
            Map<String, Object> f = new LinkedHashMap<>();
            if (e.world() != null) f.put("world", e.world().id());
            if (e.owner() != null) f.put("owner", e.owner().id());
            if (e.department() != null) f.put("department", e.department().id());
            if (e.tags() != null && !e.tags().isEmpty()) f.put("tags", List.copyOf(e.tags()));
            if (e.notes() != null && !e.notes().isBlank()) f.put("notes", e.notes());
            if (!f.isEmpty()) filing.put(e.path(), f);
        }
        if (added == 0) throw new IllegalArgumentException("Nothing to pack: none of the matched files exist on disk.");
        if (!filing.isEmpty()) p.putMeta("rbi", filing);
        try {
            CratePacker.PackResult r = p.pack(out);
            return new Packed(r.crate(), r.files(), r.bytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't pack the crate: " + e.getMessage(), e);
        }
    }

    /** Whether the file starts like a v1.0 {@code .rbicrate} (the {@code mimetype} entry at byte 30). */
    public static boolean hasSignature(Path file) {
        byte[] want = (CrateReader.MIMETYPE_NAME + MEDIA_TYPE).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        try (var in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(CrateReader.MAGIC_OFFSET + want.length);
            if (head.length < CrateReader.MAGIC_OFFSET + want.length) return false;
            if (head[0] != 'P' || head[1] != 'K' || head[2] != 3 || head[3] != 4) return false;
            return java.util.Arrays.equals(head, CrateReader.MAGIC_OFFSET, head.length, want, 0, want.length);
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
            if (n.toLowerCase(Locale.ROOT).endsWith(ext) && n.length() > ext.length()) {
                n = n.substring(0, n.length() - ext.length());
                break;
            }
        }
        Path dir = crate.toAbsolutePath().getParent();
        Path d = dir.resolve(n);
        for (int i = 2; Files.exists(d); i++) d = dir.resolve(n + " (" + i + ")");
        return d;
    }

    /** Opens a crate, checks every hash, and says what's inside. */
    public static Contents read(Path crate) {
        try (CrateReader r = CrateReader.open(crate)) {
            return contents(r);
        } catch (IOException e) {
            throw new IllegalArgumentException(crate.getFileName() + " isn't an RBI crate (" + e.getMessage() + ").");
        }
    }

    private static Contents contents(CrateReader r) {
        VerificationReport rep = r.report();
        CrateManifest m = rep.manifest();
        if (m == null) {
            throw new IllegalArgumentException(r.path().getFileName() + " isn't an RBI crate: "
                    + (rep.errors().isEmpty() ? "no manifest" : rep.errors().get(0).message()));
        }
        Map<?, ?> filing = m.meta() != null && m.meta().get("rbi") instanceof Map<?, ?> f ? f : Map.of();
        List<Item> items = new ArrayList<>();
        for (CrateEntry e : m.entries()) {
            String rel = e.relativePath();
            Map<?, ?> f = filing.get(rel) instanceof Map<?, ?> x ? x : Map.of();
            VerificationReport.EntryResult er = rep.result(e.path());
            items.add(new Item(rel, e.size(), f.get("world") instanceof String w ? w : null,
                    f.get("owner") instanceof String o ? o : null, er == null ? VerificationReport.Status.NOT_CHECKED : er.status()));
        }
        List<String> problems = new ArrayList<>();
        for (VerificationReport.Issue i : rep.errors()) {
            problems.add(i.code().title() + (i.path() == null ? "" : ": " + CratePaths.toRelative(i.path())));
        }
        String by = m.createdByString("tool");
        if (by != null && m.createdByString("author") != null && by.equals("rbi")) by = m.createdByString("author");
        return new Contents(m.name(), m.created(), by == null ? "unknown" : by, m.kind().id(), rep.isLegacy(), rep.isVerified(),
                items, problems);
    }

    /**
     * Unpacks into {@code target}. A crate that failed verification is refused unless {@code force}, and then only
     * the files that check out are written (each re-checked as it's written); the rest are listed as counterfeit
     * (contents don't match the manifest) or refused (unlisted, missing or unsafe paths). Existing files are kept
     * unless {@code overwrite}.
     */
    public static Unpacked unpack(Path crate, Path target, boolean overwrite, boolean force) {
        try (CrateReader r = CrateReader.open(crate)) {
            VerificationReport rep = r.report();
            if (rep.manifest() == null) {
                throw new IllegalArgumentException(crate.getFileName() + " isn't an RBI crate: "
                        + (rep.errors().isEmpty() ? "no manifest" : rep.errors().get(0).message()));
            }
            if (!rep.isVerified() && !force) {
                throw new IllegalStateException("The crate failed its checks (" + rep.errors().size() + " problem(s), first: "
                        + rep.errors().get(0).code().title() + "). Nothing was unpacked. "
                        + "Use --force to unpack only the files that check out.");
            }
            CrateReader.ExtractResult x = r.extract(target, null, new CrateReader.ExtractOptions(false, overwrite, true));
            List<String> counterfeit = new ArrayList<>();
            List<String> refused = new ArrayList<>();
            x.refused().forEach((path, why) -> {
                String rel = CratePaths.toRelative(path);
                if (why.equals("HASH_MISMATCH") || why.equals("SIZE_MISMATCH") || why.startsWith("changed")) counterfeit.add(rel);
                else refused.add(rel);
            });
            for (VerificationReport.EntryResult er : rep.entries().values()) {
                if (er.status() == VerificationReport.Status.UNTRACKED_ENTRY || er.status() == VerificationReport.Status.UNSAFE_PATH) {
                    refused.add(CratePaths.toRelative(er.path()));
                }
            }
            for (VerificationReport.Issue i : rep.errors()) {
                if (i.code() == VerificationReport.Code.UNSAFE_PATH && i.path() != null) {
                    String rel = CratePaths.toRelative(i.path());
                    if (!refused.contains(rel)) refused.add(rel);
                }
            }
            List<String> skipped = x.skippedExisting().stream().map(CratePaths::toRelative).toList();
            return new Unpacked(x.written().size(), counterfeit, refused, skipped);
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't unpack the crate: " + e.getMessage(), e);
        }
    }

    /** Unpacks a crate that checks out; see {@link #unpack(Path, Path, boolean, boolean)}. */
    public static Unpacked unpack(Path crate, Path target, boolean overwrite) {
        return unpack(crate, target, overwrite, false);
    }
}
