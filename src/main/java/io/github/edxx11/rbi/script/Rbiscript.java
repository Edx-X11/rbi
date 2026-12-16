package io.github.edxx11.rbi.script;

import io.github.edxx11.rbi.util.Json;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipFile;

/**
 * Finds RBIScript's {@code rbis.jar} on this machine, downloads it when there isn't one (checked against the
 * release's SHA256SUMS), and runs it inside rbi's own Java, so {@code rbi script setup.rbis} starts instantly.
 */
public final class Rbiscript {

    public static final String REPO = "Edx-X11/RBIScript";
    public static final URI GITHUB_API = URI.create("https://api.github.com/");
    /** A downloaded jar must contain this, so a wrong file is never run. */
    static final String MAIN_CLASS = "xyz.etworks.rbiscript.Main";
    static final long MAX_JAR_BYTES = 64L * 1024 * 1024;

    private final Map<String, String> env;
    private final Path home;
    private final boolean windows;

    public Rbiscript(Map<String, String> env, Path home, boolean windows) {
        this.env = env;
        this.home = home;
        this.windows = windows;
    }

    public static Rbiscript forThisMachine() {
        return new Rbiscript(System.getenv(), Path.of(System.getProperty("user.home")),
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("win"));
    }

    /** Where rbi keeps the rbis.jar it downloads itself. */
    public Path ownCopy() {
        return home.resolve(".rbi").resolve("rbiscript").resolve("rbis.jar");
    }

    /**
     * The places rbis.jar can be, in the order they're tried: RBIS_JAR, where the RBIScript installers put it
     * (~/.rbis/bin, or %LOCALAPPDATA%\RBIScript\bin on Windows), the Arch package, then rbi's own download.
     */
    public List<Path> candidates() {
        List<Path> out = new ArrayList<>();
        String explicit = env.get("RBIS_JAR");
        if (explicit != null && !explicit.isBlank()) out.add(Path.of(explicit));
        String install = env.get("RBIS_INSTALL");
        if (install != null && !install.isBlank()) out.add(Path.of(install).resolve("rbis.jar"));
        if (windows) {
            String local = env.get("LOCALAPPDATA");
            if (local != null && !local.isBlank()) out.add(Path.of(local, "RBIScript", "bin", "rbis.jar"));
        }
        out.add(home.resolve(".rbis").resolve("bin").resolve("rbis.jar"));
        if (!windows) out.add(Path.of("/usr/share/java/rbiscript/rbis.jar"));
        out.add(ownCopy());
        return out;
    }

    /** The first rbis.jar that exists and really is RBIScript. */
    public Optional<Path> find() {
        for (Path p : candidates()) {
            if (Files.isRegularFile(p) && isRbiscript(p)) return Optional.of(p);
        }
        return Optional.empty();
    }

    /** True when the jar has RBIScript's main class in it. */
    static boolean isRbiscript(Path jar) {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            return z.getEntry(MAIN_CLASS.replace('.', '/') + ".class") != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Runs rbis with {@code args} inside this Java and returns its exit code. Uses {@code Main.launch}
     * (RBIScript 0.3 and newer), which returns; older jars only have {@code main}, which ends Java when done.
     */
    public static int run(Path jar, List<String> args) throws IOException {
        URL url = jar.toUri().toURL();
        // the platform loader as parent: rbis sees only its own classes, never rbi's
        URLClassLoader loader = new URLClassLoader("rbiscript", new URL[]{url}, ClassLoader.getPlatformClassLoader());
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Class<?> main = Class.forName(MAIN_CLASS, true, loader);
            String[] argv = args.toArray(String[]::new);
            try {
                Method launch = main.getMethod("launch", String[].class);
                return (int) launch.invoke(null, (Object) argv);
            } catch (NoSuchMethodException old) {
                main.getMethod("main", String[].class).invoke(null, (Object) argv);
                return 0;
            }
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new IOException(jar + " isn't an rbis.jar that rbi can run: " + e.getMessage(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException r) throw r;
            if (cause instanceof Error err) throw err;
            throw new IOException("rbis stopped: " + cause, cause);
        } finally {
            Thread.currentThread().setContextClassLoader(before);
        }
    }

    // ============================================================================================== download

    /** The newest RBIScript release's jar and checksums. */
    public record Release(String version, URI jar, URI sums, long size) {
    }

    /** Asks GitHub for the newest release that has an rbis.jar and SHA256SUMS. */
    public static Optional<Release> latest(HttpClient http, URI api, String userAgent) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(api.resolve("repos/" + REPO + "/releases/latest"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", userAgent)
                .GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() == 404) return Optional.empty();
        if (res.statusCode() != 200) {
            throw new IOException("GitHub answered " + res.statusCode() + (res.statusCode() == 403 ? " (rate limit? try again in an hour)" : ""));
        }
        return parseRelease(res.body());
    }

    static Optional<Release> parseRelease(String json) {
        if (!(Json.parse(json) instanceof Map<?, ?> m)) return Optional.empty();
        if (Boolean.TRUE.equals(m.get("draft")) || Boolean.TRUE.equals(m.get("prerelease"))) return Optional.empty();
        String tag = Json.str(m, "tag_name", "");
        URI jar = null, sums = null;
        long size = -1;
        if (m.get("assets") instanceof List<?> assets) {
            for (Object o : assets) {
                if (!(o instanceof Map<?, ?> a)) continue;
                String name = Json.str(a, "name", "");
                String link = Json.str(a, "browser_download_url", "");
                if (link.isEmpty()) continue;
                if (name.equals("rbis.jar")) {
                    jar = URI.create(link);
                    if (a.get("size") instanceof Number n) size = n.longValue();
                } else if (name.equals("SHA256SUMS")) {
                    sums = URI.create(link);
                }
            }
        }
        if (jar == null || sums == null) return Optional.empty();
        return Optional.of(new Release(tag.startsWith("v") ? tag.substring(1) : tag, jar, sums, size));
    }

    /** The SHA-256 that a SHA256SUMS file gives for {@code file} ("<hex>  <name>" lines), if it lists it. */
    static Optional<String> sumFor(String sums, String file) {
        for (String line : sums.split("\\R")) {
            String[] parts = line.strip().split("\\s+\\*?", 2);
            if (parts.length == 2 && parts[1].strip().equals(file) && parts[0].matches("(?i)[0-9a-f]{64}")) {
                return Optional.of(parts[0].toLowerCase(Locale.ROOT));
            }
        }
        return Optional.empty();
    }

    /**
     * Downloads the release's rbis.jar to {@link #ownCopy()}, checks it against SHA256SUMS and that it really is
     * RBIScript, and only then moves it into place.
     */
    public Path download(HttpClient http, Release r, String userAgent) throws IOException, InterruptedException {
        String sums = get(http, r.sums(), userAgent, 1024 * 1024).toString(StandardCharsets.UTF_8);
        String want = sumFor(sums, "rbis.jar")
                .orElseThrow(() -> new IOException("The release's SHA256SUMS doesn't list rbis.jar, so it can't be checked."));
        byte[] jar = get(http, r.jar(), userAgent, MAX_JAR_BYTES).toByteArray();
        String got = sha256(jar);
        if (!got.equals(want)) {
            throw new IOException("rbis.jar didn't match its checksum (expected " + want + ", got " + got + "), so it wasn't saved.");
        }
        Path target = ownCopy();
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), "rbis", ".jar.part");
        try {
            Files.write(tmp, jar);
            if (!isRbiscript(tmp)) throw new IOException("The download isn't RBIScript's jar, so it wasn't saved.");
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return target;
    }

    private static java.io.ByteArrayOutputStream get(HttpClient http, URI uri, String userAgent, long max)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).header("User-Agent", userAgent).GET().build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) throw new IOException("Downloading " + uri + " failed: " + res.statusCode());
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (InputStream in = res.body()) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > max) throw new IOException("The download from " + uri + " is bigger than expected.");
            }
        }
        return out;
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static HttpClient http() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    }
}
