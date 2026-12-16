package io.github.edxx11.rbi.cli;

import io.github.edxx11.rbi.script.Rbiscript;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ScriptCommandTest {

    @TempDir
    Path dir;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final Console console = new Console(new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(out, true, StandardCharsets.UTF_8), false);

    @AfterEach
    void resetInput() {
        Console.useInput(new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8));
    }

    private Path jar(Path where) throws Exception {
        Files.createDirectories(where.getParent());
        try (JarOutputStream j = new JarOutputStream(Files.newOutputStream(where))) {
            j.putNextEntry(new JarEntry("xyz/etworks/rbiscript/Main.class"));
            j.write(new byte[]{1});
            j.closeEntry();
        }
        return where;
    }

    @Test
    void handsEverythingToRbis() throws Exception {
        Path home = dir.resolve("home");
        Path installed = jar(home.resolve(".rbis/bin/rbis.jar"));
        List<Object> seen = new ArrayList<>();
        ScriptCommand cmd = new ScriptCommand(new Rbiscript(Map.of(), home, false), (j, a) -> {
            seen.add(j);
            seen.add(a);
            return 3;
        });
        assertEquals(3, cmd.run(List.of("check", "x.rbis"), console), "rbis's exit code is rbi's");
        assertEquals(List.of(installed, List.of("check", "x.rbis")), seen);
        assertEquals(0, cmd.run(List.of("--where"), console));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains(installed.toString()));
    }

    @Test
    void offersToInstallWhenMissingAndTakesNoForAnAnswer() throws Exception {
        Console.useInput(new StringReader("n\n"));
        ScriptCommand cmd = new ScriptCommand(new Rbiscript(Map.of(), dir.resolve("empty-home"), false), (j, a) -> fail("nothing to run"));
        assertEquals(1, cmd.run(List.of("setup.rbis"), console));
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("isn't installed"), text);
        assertTrue(text.contains("install.sh") && text.contains("install.ps1"), text);
        assertEquals(1, cmd.run(List.of("--where"), console));
    }

    @Test
    void aMissingScriptIsAUsageMistake() throws Exception {
        Path home = dir.resolve("home");
        jar(home.resolve(".rbis/bin/rbis.jar"));
        ScriptCommand cmd = new ScriptCommand(new Rbiscript(Map.of(), home, false), (j, a) -> 0);
        assertThrows(UsageException.class, () -> cmd.run(List.of("nope.rbis"), console));
    }
}
