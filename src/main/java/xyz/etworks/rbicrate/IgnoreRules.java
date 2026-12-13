package xyz.etworks.rbicrate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Decides which files in a folder go into a crate: {@code .gitignore} rules (in every folder, as git applies
 * them), operating-system junk, and build caches. Each group can be switched off.
 *
 * <p>Symbolic links are never followed or packed, {@code .git/} is always skipped, and so are half-written
 * {@code *.rbicrate.tmp} files.
 */
public final class IgnoreRules {

    /** Desktop and file-manager clutter: .DS_Store, Thumbs.db and friends. */
    public static final List<String> OS_JUNK = List.of(
            ".DS_Store", "._*", ".AppleDouble/", ".Spotlight-V100/", ".Trashes/", ".fseventsd/", ".TemporaryItems/",
            "Thumbs.db", "ehthumbs.db", "desktop.ini", "$RECYCLE.BIN/", ".directory", "*~", ".*.swp", ".nfs*");

    /** Build output and caches from Gradle, Maven, npm, Python, IDEs and Unity. */
    public static final List<String> BUILD_CACHES = List.of(
            "build/", "target/", "out/", ".gradle/", "node_modules/", "__pycache__/", "*.pyc", ".venv/",
            ".pytest_cache/", ".mypy_cache/", ".idea/", ".vs/", "obj/", ".cache/", ".next/", ".parcel-cache/",
            "cmake-build-*/", "Library/", "Temp/", "Logs/", "UserSettings/", "MemoryCaptures/", ".flatpak-builder/");

    private static final List<String> ALWAYS = List.of(".git/", ".hg/", ".svn/", "*.rbicrate.tmp");

    private final boolean gitignore;
    private final boolean osJunk;
    private final boolean buildCaches;
    private final List<String> extra;

    private IgnoreRules(boolean gitignore, boolean osJunk, boolean buildCaches, List<String> extra) {
        this.gitignore = gitignore;
        this.osJunk = osJunk;
        this.buildCaches = buildCaches;
        this.extra = List.copyOf(extra);
    }

    /** .gitignore, OS junk and build caches all on. */
    public static IgnoreRules defaults() {
        return new IgnoreRules(true, true, true, List.of());
    }

    /** Only the always-on rules (.git/, *.rbicrate.tmp). */
    public static IgnoreRules none() {
        return new IgnoreRules(false, false, false, List.of());
    }

    public IgnoreRules withGitignore(boolean on) { return new IgnoreRules(on, osJunk, buildCaches, extra); }
    public IgnoreRules withOsJunk(boolean on) { return new IgnoreRules(gitignore, on, buildCaches, extra); }
    public IgnoreRules withBuildCaches(boolean on) { return new IgnoreRules(gitignore, osJunk, on, extra); }

    /** Adds gitignore-style patterns that apply from the root folder. */
    public IgnoreRules withPatterns(List<String> patterns) {
        List<String> all = new ArrayList<>(extra);
        all.addAll(patterns);
        return new IgnoreRules(gitignore, osJunk, buildCaches, all);
    }

    public boolean gitignore() { return gitignore; }
    public boolean osJunk() { return osJunk; }
    public boolean buildCaches() { return buildCaches; }

    /**
     * Every file under {@code root} that should be packed, as paths relative to {@code root} with forward
     * slashes, sorted.
     */
    public List<String> collect(Path root) throws IOException {
        if (!Files.isDirectory(root)) throw new IOException(root + " is not a folder");
        List<String> out = new ArrayList<>();
        walk(root, "", baseRules(), out);
        out.sort(Comparator.naturalOrder());
        return out;
    }

    /** Whether {@code relPath} (forward slashes, relative to the root) is ignored by the root-level rules alone. */
    public boolean isIgnored(String relPath, boolean directory) {
        return ignored(baseRules(), relPath, directory);
    }

    private List<Rule> baseRules() {
        List<Rule> rules = new ArrayList<>();
        for (String p : ALWAYS) addRule(rules, p, "");
        if (osJunk) for (String p : OS_JUNK) addRule(rules, p, "");
        if (buildCaches) for (String p : BUILD_CACHES) addRule(rules, p, "");
        for (String p : extra) addRule(rules, p, "");
        return rules;
    }

    private void walk(Path dir, String rel, List<Rule> inherited, List<String> out) throws IOException {
        List<Rule> rules = inherited;
        if (gitignore) {
            Path gi = dir.resolve(".gitignore");
            if (Files.isRegularFile(gi, LinkOption.NOFOLLOW_LINKS)) {
                rules = new ArrayList<>(inherited);
                for (String line : Files.readAllLines(gi, StandardCharsets.UTF_8)) addRule(rules, line, rel);
            }
        }
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) children.add(p);
        }
        children.sort(Comparator.comparing(p -> p.getFileName().toString()));
        for (Path child : children) {
            String name = child.getFileName().toString();
            String childRel = rel.isEmpty() ? name : rel + "/" + name;
            if (Files.isSymbolicLink(child)) continue;
            boolean isDir = Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS);
            if (ignored(rules, childRel, isDir)) continue;
            if (isDir) walk(child, childRel, rules, out);
            else if (Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) out.add(childRel);
        }
    }

    private static boolean ignored(List<Rule> rules, String path, boolean dir) {
        boolean result = false;
        for (Rule r : rules) {
            if (r.matches(path, dir)) result = !r.negate;
        }
        return result;
    }

    /** Parses one gitignore line into {@code rules}; blank lines and comments add nothing. */
    static void addRule(List<Rule> rules, String line, String base) {
        String p = stripTrailingSpaces(line);
        if (p.isEmpty() || p.startsWith("#")) return;
        boolean negate = false;
        if (p.startsWith("!")) {
            negate = true;
            p = p.substring(1);
        } else if (p.startsWith("\\!") || p.startsWith("\\#")) {
            p = p.substring(1);
        }
        boolean dirOnly = p.endsWith("/");
        if (dirOnly) p = p.substring(0, p.length() - 1);
        if (p.isEmpty()) return;
        boolean anchored = p.contains("/");
        if (p.startsWith("/")) p = p.substring(1);
        String regex = (anchored ? "" : "(?:.*/)?") + globToRegex(p);
        rules.add(new Rule(Pattern.compile(regex), base, negate, dirOnly));
    }

    private static String stripTrailingSpaces(String s) {
        String r = s.replace("\r", "");
        int end = r.length();
        while (end > 0 && r.charAt(end - 1) == ' ' && !(end > 1 && r.charAt(end - 2) == '\\')) end--;
        return r.substring(0, end);
    }

    static String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (glob.startsWith("**/", i)) {
                    sb.append("(?:.*/)?");
                    i += 3;
                    continue;
                }
                if (glob.startsWith("**", i) && i + 2 == glob.length()) {
                    sb.append(".*");
                    i += 2;
                    continue;
                }
                sb.append("[^/]*");
            } else if (c == '?') {
                sb.append("[^/]");
            } else if (c == '[') {
                int close = glob.indexOf(']', i + 2);
                if (close < 0) {
                    sb.append("\\[");
                } else {
                    String body = glob.substring(i + 1, close);
                    if (body.startsWith("!")) body = "^" + body.substring(1);
                    sb.append('[').append(body.replace("\\", "\\\\")).append(']');
                    i = close;
                }
            } else if (c == '\\' && i + 1 < glob.length()) {
                sb.append(Pattern.quote(String.valueOf(glob.charAt(++i))));
            } else {
                sb.append(Pattern.quote(String.valueOf(c)));
            }
            i++;
        }
        return sb.toString();
    }

    /** One compiled pattern, relative to the folder of the .gitignore it came from. */
    record Rule(Pattern regex, String base, boolean negate, boolean dirOnly) {
        boolean matches(String path, boolean dir) {
            if (dirOnly && !dir) return false;
            String rel;
            if (base.isEmpty()) {
                rel = path;
            } else if (path.startsWith(base + "/")) {
                rel = path.substring(base.length() + 1);
            } else {
                return false;
            }
            return regex.matcher(rel).matches();
        }
    }
}
