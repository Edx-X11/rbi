package io.github.edxx11.rbi.cli;

import io.github.edxx11.rbi.Rbi;
import io.github.edxx11.rbi.script.Rbiscript;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * {@code rbi script}: runs RBIScript (.rbis) files with the RBIScript that's installed, or one rbi downloads for
 * itself. Everything after {@code script} goes to rbis, so {@code rbi script setup.rbis}, {@code rbi script check
 * x.rbis}, {@code rbi script test} and plain {@code rbi script} (the prompt) all work.
 */
public final class ScriptCommand implements Command {

    private final Rbiscript rbiscript;
    private final Runner runner;

    /** Runs rbis from a jar (swapped out in tests). */
    interface Runner {
        int run(Path jar, List<String> args) throws Exception;
    }

    public ScriptCommand() {
        this(Rbiscript.forThisMachine(), Rbiscript::run);
    }

    ScriptCommand(Rbiscript rbiscript, Runner runner) {
        this.rbiscript = rbiscript;
        this.runner = runner;
    }

    @Override
    public String name() {
        return "script";
    }

    @Override
    public String summary() {
        return "Run RBIScript (.rbis) files: installers, system tools and automation";
    }

    @Override
    public String help() {
        return """
                rbi script FILE.rbis [ARGS...]     run a script (ARGS are its sys.args)
                rbi script                         open the RBIScript prompt
                rbi script check FILE.rbis         find mistakes without running anything
                rbi script test [PATH]             run tests
                rbi script --where                 show which rbis.jar is used
                rbi script --install [--yes]       download RBIScript for rbi to use

                Everything after "script" goes to rbis, so anything rbis takes works here too.

                rbi uses the RBIScript you've installed (~/.rbis/bin, %LOCALAPPDATA%\\RBIScript\\bin, the Arch
                package, or RBIS_JAR). If there isn't one, it offers to download rbis.jar from GitHub into
                ~/.rbi/rbiscript, checked against the release's SHA-256 sums. It runs inside rbi's own Java, so
                it starts straight away.

                The language: https://script.etworks.xyz
                """;
    }

    @Override
    public int run(List<String> args, Console c) throws Exception {
        List<String> rest = new ArrayList<>(args);
        boolean yes = rest.remove("--yes") | rest.remove("-y");
        if (rest.size() == 1 && rest.getFirst().equals("--where")) return where(c);
        if (!rest.isEmpty() && rest.getFirst().equals("--install")) return install(c, true) ? 0 : 1;

        Optional<Path> jar = rbiscript.find();
        if (jar.isEmpty()) {
            c.err().println(c.warn("RBIScript isn't installed yet."));
            boolean go = yes || c.confirm("Download rbis.jar from GitHub (about 0.5 MB, checked against its SHA-256)?");
            if (!go) {
                c.println("To install it yourself:");
                c.println("  Linux / macOS:  curl -fsSL https://script.etworks.xyz/install.sh | sh");
                c.println("  Windows:        irm https://script.etworks.xyz/install.ps1 | iex");
                c.println("Or run: rbi script --install");
                return 1;
            }
            if (!install(c, false)) return 1;
            jar = rbiscript.find();
            if (jar.isEmpty()) {
                c.error("Downloaded RBIScript, but can't find it in " + rbiscript.ownCopy() + ".");
                return 1;
            }
        }
        if (!rest.isEmpty() && rest.getFirst().endsWith(".rbis") && !java.nio.file.Files.exists(Path.of(rest.getFirst()))) {
            throw new UsageException("There's no " + rest.getFirst() + " here.");
        }
        c.out().flush();
        return runner.run(jar.get(), rest);
    }

    private int where(Console c) {
        Optional<Path> jar = rbiscript.find();
        if (jar.isPresent()) {
            c.println(jar.get().toString());
            return 0;
        }
        c.err().println("No rbis.jar found. Looked in:");
        for (Path p : rbiscript.candidates()) c.err().println("  " + p);
        c.err().println("Run: rbi script --install");
        return 1;
    }

    private boolean install(Console c, boolean announce) {
        try {
            var http = Rbiscript.http();
            String agent = "rbi/" + Rbi.VERSION + " (+https://github.com/Edx-X11/rbi)";
            Optional<Rbiscript.Release> r = Rbiscript.latest(http, Rbiscript.GITHUB_API, agent);
            if (r.isEmpty()) {
                c.error("Couldn't find an RBIScript release with rbis.jar on GitHub.");
                return false;
            }
            if (announce) c.println("Downloading RBIScript " + r.get().version() + "...");
            Path saved = rbiscript.download(http, r.get(), agent);
            c.println(c.good("✓ ") + "RBIScript " + r.get().version() + " is in " + saved + " (checksum checked).");
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.io.IOException e) {
            c.error("Couldn't download RBIScript: " + e.getMessage());
            return false;
        }
    }
}
