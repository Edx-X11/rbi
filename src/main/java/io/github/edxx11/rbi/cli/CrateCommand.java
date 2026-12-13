package io.github.edxx11.rbi.cli;

import io.github.edxx11.rbi.archive.ArchiveDb;
import io.github.edxx11.rbi.archive.ArchiveEntry;
import io.github.edxx11.rbi.archive.ArchiveQuery;
import io.github.edxx11.rbi.lore.Baa;
import io.github.edxx11.rbi.lore.Department;
import io.github.edxx11.rbi.lore.World;
import io.github.edxx11.rbi.ow2.Crate;
import io.github.edxx11.rbi.util.Sizes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** {@code rbi crate ...}: OW2's black-market import/export. */
public final class CrateCommand implements Command {

    private static final List<String> SUBS = List.of("pack", "open", "peek", "unpack");

    @Override
    public String name() {
        return "crate";
    }

    @Override
    public String summary() {
        return "OW2 Import/Export: pack files into a .rbicrate (checked by SHA-256) and open it anywhere";
    }

    @Override
    public String help() {
        return """
                rbi crate <what> ...   OW2's black-market import/export. No questions asked, every hash checked.

                  pack [path or glob] [--out NAME.rbicrate] [--label TEXT] [--world W] [--owner BAA] [--dept D] [--tag T]
                        packs archived files (everything matching the path/glob and the filters);
                        the default name is the archive folder's, and .rbicrate is added if you leave it off
                  open NAME.rbicrate [--to DIR] [--yes] [--force] [--pause]
                        checks every file, shows what's inside and where it would go, then asks before unpacking
                        (this is what double-clicking a .rbicrate runs); --yes skips the question
                  peek NAME.rbicrate               what's inside and whether it checks out, without unpacking
                  unpack NAME.rbicrate --to DIR [--overwrite] [--force]
                        unpacks without asking

                Every file is checked against the crate's manifest before anything is written. A crate that fails
                (a file that doesn't match, "counterfeit"; a file the manifest doesn't list; a path that tries to
                escape the folder) isn't unpacked unless you add --force, and then only the files that check out are.

                Crates follow the shared .rbicrate format (https://rbicrate.etworks.xyz/): the RBI Crate app and
                EDX Quill open the same files. Crates from earlier rbi versions still open.

                Shared: --root DIR (the archive to pack from)
                """;
    }

    @Override
    public int run(List<String> all, Console c) {
        String sub = Command.sub(all, SUBS, "crate");
        Args a = Args.parse(all.subList(1, all.size()), Set.of("out", "label", "to", "root", "world", "owner", "dept", "tag"),
                Set.of("overwrite", "yes", "pause", "force"));
        try {
            return run(sub, a, c);
        } catch (UsageException | IllegalArgumentException | IllegalStateException | java.io.UncheckedIOException e) {
            if (!a.flag("pause")) throw e;
            c.error(e.getMessage());  // shown before the pause, so a double-clicked window explains itself
            return e instanceof UsageException ? 2 : 1;
        } finally {
            if (a.flag("pause")) c.ask(c.dim("Press Enter to close."));
        }
    }

    private int run(String sub, Args a, Console c) {
        switch (sub) {
            case "pack" -> {
                a.maxPositional(1);
                ArchiveDb db = ArchiveCommand.existing(a);
                Path out = Crate.withExtension(a.option("out").map(Path::of)
                        .orElseGet(() -> Path.of(db.root().getFileName() + Crate.EXTENSION)));
                List<ArchiveEntry> chosen = a.positionalOpt(0).map(db::match).orElse(List.copyOf(db.entries()));
                ArchiveQuery filter = new ArchiveQuery(null, ArchiveCommand.parse(World::parse, a.option("world", null)),
                        ArchiveCommand.parse(Baa::parse, a.option("owner", null)), ArchiveCommand.parse(Department::parse, a.option("dept", null)),
                        null, a.option("tag", null), false, Integer.MAX_VALUE);
                Set<String> allowed = new java.util.HashSet<>();
                db.search(filter).forEach(h -> allowed.add(h.entry().path()));
                chosen = chosen.stream().filter(e -> allowed.contains(e.path())).toList();
                Path outAbs = out.toAbsolutePath().normalize();
                chosen = chosen.stream().filter(e -> !db.root().resolve(e.path()).equals(outAbs)).toList();
                Crate.Packed p;
                try {
                    p = Crate.pack(db.root(), chosen, out, a.option("label", null));
                } catch (IllegalArgumentException e) {
                    throw new UsageException(e.getMessage());
                }
                c.println(c.good("Crate packed: " + p.files() + " files, " + Sizes.human(p.bytes()) + " -> " + out));
                c.println(c.dim("  OW2 will deliver it. OW2 always delivers. Eventually."));
            }
            case "open" -> {
                a.maxPositional(1);
                return open(crateFile(a), a, c);
            }
            case "peek" -> {
                a.maxPositional(1);
                Crate.Contents m = Crate.read(crateFile(a));
                c.heading(m.label());
                c.println(c.dim("  " + m.kind() + " · packed " + when(m.created()) + " by " + m.packedBy() + (m.legacy() ? " · older crate format" : "")));
                for (Crate.Item f : m.files()) {
                    c.println("  " + mark(f, c) + " " + f.path() + c.dim("  " + Sizes.human(f.bytes())
                            + (f.world() != null ? " · " + f.world() : "") + (f.owner() != null ? " · " + f.owner() : "")));
                }
                c.println(c.dim("  " + m.files().size() + " file(s)"));
                verdict(m, c);
                return m.verified() ? 0 : 1;
            }
            default -> {
                a.maxPositional(1);
                Path crate = crateFile(a);
                Path to = Path.of(a.option("to").orElseThrow(() -> new UsageException("Say where to unpack: --to DIR")));
                Crate.Unpacked u = Crate.unpack(crate, to, a.flag("overwrite"), a.flag("force"));
                report(u, to, c);
                return u.clean() ? 0 : 1;
            }
        }
        return 0;
    }

    private static int open(Path crate, Args a, Console c) {
        Crate.Contents m = Crate.read(crate);
        Path to = a.option("to").map(Path::of).orElseGet(() -> Crate.defaultDestination(crate)).toAbsolutePath();

        Banner.print(c);
        c.heading("OW2 IMPORT/EXPORT: " + m.label());
        c.println(c.dim("  " + crate.getFileName() + "  ·  " + m.kind() + "  ·  packed " + when(m.created())
                + (m.legacy() ? "  ·  older crate format" : "")));
        c.println("  " + c.accent(m.files().size() + " file(s)") + ", " + Sizes.human(m.bytes()) + " unpacked");
        int shown = 0;
        for (Crate.Item f : m.files()) {
            if (shown++ == 15) {
                c.println(c.dim("    ... and " + (m.files().size() - 15) + " more (rbi crate peek shows them all)"));
                break;
            }
            c.println("    " + mark(f, c) + " " + f.path() + c.dim("  " + Sizes.human(f.bytes())));
        }
        verdict(m, c);
        c.println();
        if (!m.verified() && !a.flag("force")) {
            c.println(c.dim("  Left sealed: nothing was written. Add --force to unpack only the files that check out."));
            return 1;
        }
        c.println("  Unpacks into " + c.accent(to.toString()));
        if (!a.flag("yes") && !c.confirm("  Unpack it?")) {
            c.println(c.dim("  Left sealed. Nothing was written."));
            return 0;
        }
        Crate.Unpacked u = Crate.unpack(crate, to, a.flag("overwrite"), a.flag("force"));
        report(u, to, c);
        return u.clean() ? 0 : 1;
    }

    private static String mark(Crate.Item f, Console c) {
        return switch (f.status()) {
            case OK -> c.good("ok");
            case NOT_CHECKED, UNTRACKED_ENTRY -> c.warn(" ?");
            default -> c.red("xx");
        };
    }

    private static void verdict(Crate.Contents m, Console c) {
        if (m.verified()) {
            c.println(c.good("  VERIFIED: every file matches its SHA-256."));
        } else {
            c.println(c.red("  TAMPERED: " + m.problems().size() + " problem(s)"));
            m.problems().stream().limit(8).forEach(p -> c.println(c.red("    " + p)));
            if (m.problems().size() > 8) c.println(c.dim("    ... and " + (m.problems().size() - 8) + " more"));
        }
    }

    private static String when(String iso) {
        return iso == null ? "?" : iso.replace('T', ' ').replaceAll("\\..*|Z$", "");
    }

    private static void report(Crate.Unpacked u, Path to, Console c) {
        c.println(c.good("Unpacked " + u.written() + " file(s) into " + to.toAbsolutePath()));
        if (!u.skippedExisting().isEmpty()) c.println(c.warn("  " + u.skippedExisting().size() + " already existed and were kept (use --overwrite)."));
        if (!u.counterfeit().isEmpty()) c.println(c.red("  " + u.counterfeit().size() + " counterfeit file(s) refused (contents don't match the manifest): ")
                + String.join(", ", u.counterfeit()));
        if (!u.refused().isEmpty()) c.println(c.red("  " + u.refused().size() + " suspicious path(s) refused: ") + String.join(", ", u.refused()));
    }

    private static Path crateFile(Args a) {
        Path p = Path.of(a.positional(0, "crate file"));
        if (!Files.isRegularFile(p)) throw new UsageException("No crate at " + p);
        return p;
    }
}
