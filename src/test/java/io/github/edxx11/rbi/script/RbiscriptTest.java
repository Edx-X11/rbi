package io.github.edxx11.rbi.script;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class RbiscriptTest {

    @TempDir
    Path dir;

    /** A jar with a stand-in for RBIScript's Main: launch prints its arguments and returns 7. */
    private Path fakeRbis(boolean withLaunch) throws IOException {
        Path src = dir.resolve("src/xyz/etworks/rbiscript/Main.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "package xyz.etworks.rbiscript;\npublic final class Main {\n"
                + (withLaunch ? "  public static int launch(String... a) { System.out.println(\"rbis \" + String.join(\" \", a)); return 7; }\n" : "")
                + "  public static void main(String[] a) { System.out.println(\"main \" + String.join(\" \", a)); }\n}\n");
        Path classes = dir.resolve("classes");
        Files.createDirectories(classes);
        int rc = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), src.toString());
        assertEquals(0, rc, "the stand-in compiles");
        Path jar = dir.resolve(withLaunch ? "rbis.jar" : "old-rbis.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("xyz/etworks/rbiscript/Main.class"));
            out.write(Files.readAllBytes(classes.resolve("xyz/etworks/rbiscript/Main.class")));
            out.closeEntry();
        }
        return jar;
    }

    private static String capture(ThrowingRunnable r) throws Exception {
        PrintStream before = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try {
            r.run();
        } finally {
            System.setOut(before);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void runsTheJarInsideThisJava() throws Exception {
        Path jar = fakeRbis(true);
        int[] code = {0};
        String out = capture(() -> code[0] = Rbiscript.run(jar, List.of("setup.rbis", "--fast")));
        assertEquals(7, code[0], "launch's exit code comes back");
        assertTrue(out.contains("rbis setup.rbis --fast"), out);
    }

    @Test
    void olderJarsWithOnlyMainStillRun() throws Exception {
        Path jar = fakeRbis(false);
        String out = capture(() -> assertEquals(0, Rbiscript.run(jar, List.of("x.rbis"))));
        assertTrue(out.contains("main x.rbis"), out);
    }

    @Test
    void findsTheInstalledJarInOrder() throws Exception {
        Path jar = fakeRbis(true);
        Path home = dir.resolve("home");
        Rbiscript none = new Rbiscript(Map.of(), home, false);
        assertTrue(none.find().isEmpty());
        assertEquals(home.resolve(".rbis/bin/rbis.jar"), none.candidates().getFirst());

        Path installed = home.resolve(".rbis/bin/rbis.jar");
        Files.createDirectories(installed.getParent());
        Files.copy(jar, installed);
        assertEquals(installed, none.find().orElseThrow());

        Rbiscript chosen = new Rbiscript(Map.of("RBIS_JAR", jar.toString()), home, false);
        assertEquals(jar, chosen.find().orElseThrow(), "RBIS_JAR comes first");

        Rbiscript win = new Rbiscript(Map.of("LOCALAPPDATA", dir.resolve("local").toString()), home, true);
        assertEquals(dir.resolve("local/RBIScript/bin/rbis.jar"), win.candidates().getFirst());
        assertFalse(win.candidates().contains(Path.of("/usr/share/java/rbiscript/rbis.jar")));
    }

    @Test
    void aFileThatIsntRbiscriptIsIgnored() throws Exception {
        Path home = dir.resolve("home");
        Path wrong = home.resolve(".rbis/bin/rbis.jar");
        Files.createDirectories(wrong.getParent());
        Files.writeString(wrong, "not a jar");
        assertTrue(new Rbiscript(Map.of(), home, false).find().isEmpty());
    }

    @Test
    void readsReleasesAndChecksums() {
        String json = """
                {"tag_name": "v0.3.4", "draft": false, "prerelease": false, "assets": [
                  {"name": "rbis.jar", "size": 440000, "browser_download_url": "https://example.com/rbis.jar"},
                  {"name": "SHA256SUMS", "browser_download_url": "https://example.com/SHA256SUMS"}]}""";
        Rbiscript.Release r = Rbiscript.parseRelease(json).orElseThrow();
        assertEquals("0.3.4", r.version());
        assertEquals(440000, r.size());
        assertTrue(Rbiscript.parseRelease("{\"tag_name\": \"v1\", \"assets\": []}").isEmpty(), "no jar, no release");
        assertTrue(Rbiscript.parseRelease(json.replace("\"draft\": false", "\"draft\": true")).isEmpty());

        String a = "a".repeat(64), b = "B".repeat(64);
        String sums = a + "  rbis.cmd\n" + b + "  rbis.jar\n";
        assertEquals("b".repeat(64), Rbiscript.sumFor(sums, "rbis.jar").orElseThrow());
        assertTrue(Rbiscript.sumFor(sums, "LICENSE").isEmpty());
        assertTrue(Rbiscript.sumFor("nonsense rbis.jar", "rbis.jar").isEmpty());
    }

    @Test
    void sha256MatchesKnownValue() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Rbiscript.sha256("abc".getBytes(StandardCharsets.US_ASCII)));
        assertNotNull(OutputStream.nullOutputStream());
    }
}
