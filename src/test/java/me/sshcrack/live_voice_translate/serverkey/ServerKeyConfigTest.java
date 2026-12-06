package me.sshcrack.live_voice_translate.serverkey;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ServerKeyConfigTest {

    @TempDir
    Path dir;

    @Test
    void writesACommentedTemplateAndIsOffByDefault() throws Exception {
        Path file = dir.resolve("config/s.properties");
        ServerKeyConfig config = ServerKeyConfig.load(file, null);
        assertFalse(config.hasKey());
        String text = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("apiKey="));
        assertTrue(text.contains("never receive the key"));
        try {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        } catch (UnsupportedOperationException ignored) {
        }
    }

    @Test
    void readsKeyAndLimitAndEnvironmentWins() throws Exception {
        Path file = dir.resolve("s.properties");
        Files.write(file, "apiKey=unit-test-placeholder-not-a-key-0000\ntokensPerPlayerPerHour=7\n".getBytes(StandardCharsets.ISO_8859_1));
        ServerKeyConfig config = ServerKeyConfig.load(file, null);
        assertTrue(config.hasKey());
        assertEquals(7, config.tokensPerPlayerPerHour);
        assertFalse(config.fromEnvironment);
        ServerKeyConfig env = ServerKeyConfig.load(file, "env-placeholder-not-a-key-0000");
        assertTrue(env.fromEnvironment);
        assertEquals("env-placeholder-not-a-key-0000", env.apiKey);
    }

    @Test
    void malformedKeyOrLimitIsSafe() throws Exception {
        Path file = dir.resolve("s.properties");
        Files.write(file, "apiKey=pasted with spaces\ntokensPerPlayerPerHour=lots\n".getBytes(StandardCharsets.ISO_8859_1));
        ServerKeyConfig config = ServerKeyConfig.load(file, null);
        assertFalse(config.hasKey());
        assertEquals(ServerKeyConfig.DEFAULT_TOKENS_PER_PLAYER_PER_HOUR, config.tokensPerPlayerPerHour);
    }
}
