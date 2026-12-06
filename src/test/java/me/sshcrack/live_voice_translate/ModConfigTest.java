package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ModConfigTest {

    @TempDir
    Path dir;

    private ModConfig parse(Properties props, String env) {
        return ModConfig.fromProperties(dir.resolve("c.properties"), props, env);
    }

    @Test
    void defaultsAreOffAndUnconfigured() {
        ModConfig config = parse(new Properties(), null);
        assertEquals("models/gemini-4-live-translate", config.getModel());
        assertFalse(config.isEnabled());
        assertFalse(config.isPrivacyAccepted());
        assertFalse(config.isActive());
        assertTrue(config.shouldShowFirstRun());
        assertEquals("", config.getConfiguredTargetLanguage());
        assertEquals("de", config.getTargetLanguage("de_de"));
    }

    @Test
    void acceptsClassicAndNewStyleKeyFormats() {
        assertTrue(ModConfig.isPlausibleKey("AIzaFakeTestKeyNotReal00000000000000000"));
        assertTrue(ModConfig.isPlausibleKey("AQ.FakeTestKeyNotReal_0000-0000000000000000000000000"));
        assertFalse(ModConfig.isPlausibleKey("AIza key pasted with spaces"));
        assertFalse(ModConfig.isPlausibleKey("short"));
        assertFalse(ModConfig.isPlausibleKey(null));
    }

    @Test
    void activeOnlyWithKeyConsentAndEnabled() {
        ModConfig config = parse(new Properties(), null);
        config.setApiKey("k");
        config.setEnabled(true);
        assertFalse(config.isActive(), "needs privacy consent");
        config.setPrivacyAccepted(true);
        assertTrue(config.isActive());
        config.setApiKey("  ");
        assertTrue(config.isActive(), "servers' keys are allowed by default");
        config.setUseServerKey(false);
        assertFalse(config.isActive(), "needs a key");
    }

    @Test
    void useServerKeyIsOnByDefaultAndSaved() throws Exception {
        assertTrue(parse(new Properties(), null).isUseServerKey());
        Path file = dir.resolve("s.properties");
        ModConfig config = ModConfig.loadFrom(file, null);
        config.setUseServerKey(false);
        config.save();
        assertFalse(ModConfig.loadFrom(file, null).isUseServerKey());
    }

    @Test
    void legacyFileWithKeyStaysDisabled() {
        Properties props = new Properties();
        props.setProperty("apiKey", "file-key");
        ModConfig config = parse(props, null);
        assertTrue(config.hasApiKey());
        assertFalse(config.isActive());
    }

    @Test
    void modelAliases() {
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel(null));
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel(" Gemini-4 "));
        assertEquals("models/gemini-3.5-live-translate-preview", ModConfig.resolveModel("3.5"));
        assertEquals("models/gemini-3.5-live-translate-preview", ModConfig.resolveModel("models/gemini-3.5-live-translate-preview"));
        assertEquals("models/gemini-5-live-translate", ModConfig.resolveModel("gemini-5-live-translate"));
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel("gpt-4"));
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel("gemini-3.8-live"));
    }

    @Test
    void envKeyWins() {
        Properties props = new Properties();
        props.setProperty("apiKey", "file-key");
        ModConfig config = parse(props, "env-key");
        assertEquals("env-key", config.getApiKey());
        assertEquals("file-key", config.getStoredApiKey());
        assertTrue(config.isApiKeyFromEnvironment());
    }

    @Test
    void clampsNumbersAndSurvivesGarbage() {
        Properties props = new Properties();
        props.setProperty("maxWebSockets", "50");
        props.setProperty("originalAudioVolume", "7");
        ModConfig config = parse(props, null);
        assertEquals(ModConfig.MAX_WEB_SOCKETS_CAP, config.getMaxWebSockets());
        assertEquals(1f, config.getOriginalAudioVolume());

        props.setProperty("maxWebSockets", "lots");
        props.setProperty("originalAudioVolume", "loud");
        props.setProperty("enabled", "maybe");
        config = parse(props, null);
        assertEquals(ModConfig.MAX_WEB_SOCKETS_CAP, config.getMaxWebSockets());
        assertEquals(ModConfig.DEFAULT_ORIGINAL_VOLUME, config.getOriginalAudioVolume());
        assertFalse(config.isEnabled());
    }

    @Test
    void saveAndReloadRoundTrip() throws Exception {
        Path file = dir.resolve("sub/live_voice_translate.properties");
        ModConfig config = ModConfig.loadFrom(file, null);
        config.setApiKey("secret-key-1234");
        config.setModel("3.5");
        config.setTargetLanguage("pt-BR");
        config.setEnabled(true);
        config.setPrivacyAccepted(true);
        config.setSetupCompleted(true);
        config.setMaxWebSockets(2);
        config.setOriginalAudioVolume(0.5f);
        config.setRepeatSameLanguage(false);
        config.save();

        ModConfig reloaded = ModConfig.loadFrom(file, null);
        assertEquals("secret-key-1234", reloaded.getApiKey());
        assertEquals("models/gemini-3.5-live-translate-preview", reloaded.getModel());
        assertEquals("pt-BR", reloaded.getTargetLanguage("en_us"));
        assertTrue(reloaded.isActive());
        assertFalse(reloaded.shouldShowFirstRun());
        assertEquals(2, reloaded.getMaxWebSockets());
        assertEquals(0.5f, reloaded.getOriginalAudioVolume());
        assertFalse(reloaded.isRepeatSameLanguage());
        try {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        } catch (UnsupportedOperationException ignored) {
        }
    }

    @Test
    void corruptFileFallsBackToDefaults() throws Exception {
        Path file = dir.resolve("bad.properties");
        // Valid lines before the broken escape must not be half-applied.
        Files.write(file, "enabled=true\nprivacyAccepted=true\napiKey=k\nmodel=3.5\na=\\u12".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        ModConfig config = ModConfig.loadFrom(file, null);
        assertFalse(config.isActive());
        assertFalse(config.hasApiKey());
        assertEquals("models/gemini-4-live-translate", config.getModel());
        assertTrue(config.shouldShowFirstRun());
    }

    @Test
    void unknownLanguageFollowsGame() {
        Properties props = new Properties();
        props.setProperty("targetLanguage", "klingon");
        assertEquals("de", parse(props, null).getTargetLanguage("de_de"));
        props.setProperty("targetLanguage", "PT-br");
        assertEquals("PT-br", parse(props, null).getTargetLanguage("de_de"));
    }

    @Test
    void masksKeys() {
        assertEquals("", ModConfig.mask(""));
        assertEquals("••••", ModConfig.mask("abc"));
        assertEquals("••••••••wxyz", ModConfig.mask("AIzaSyabcdefwxyz"));
    }

    @Test
    void languageMapping() {
        assertEquals("pt-BR", Languages.fromMinecraft("pt_br"));
        assertEquals("zh-Hant", Languages.fromMinecraft("zh_tw"));
        assertEquals("zh-Hans", Languages.fromMinecraft("zh_cn"));
        assertEquals("ja", Languages.fromMinecraft("ja_jp"));
        assertEquals("en", Languages.fromMinecraft("lol_us"));
        assertEquals("en", Languages.fromMinecraft(null));
        assertEquals("German (de)", Languages.label("de"));
        assertTrue(Languages.search("ger").stream().anyMatch(l -> l.code.equals("de")));
        assertEquals(78, Languages.ALL.size());
    }
}
