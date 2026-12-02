package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ModConfigTest {

    @Test
    void defaultsToGemini4LiveTranslate() {
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel(null));
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel("  "));
        assertEquals("models/gemini-4-live-translate", ModConfig.fromProperties(new Properties(), "k").getModel());
    }

    @Test
    void keeps35Selectable() {
        assertEquals("models/gemini-3.5-live-translate-preview", ModConfig.resolveModel("3.5"));
        assertEquals("models/gemini-3.5-live-translate-preview", ModConfig.resolveModel("gemini-3.5-live-translate-preview"));
        assertEquals("models/gemini-3.5-live-translate-preview", ModConfig.resolveModel("models/gemini-3.5-live-translate-preview"));
    }

    @Test
    void aliasesAndPassThrough() {
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel("4"));
        assertEquals("models/gemini-4-live-translate", ModConfig.resolveModel(" Gemini-4 "));
        assertEquals("models/some-future-model", ModConfig.resolveModel("some-future-model"));
    }

    @Test
    void envKeyWinsAndBlankKeyDisables() {
        Properties props = new Properties();
        props.setProperty("apiKey", "file-key");
        assertEquals("env-key", ModConfig.fromProperties(props, "env-key").getApiKey());
        assertEquals("file-key", ModConfig.fromProperties(props, "").getApiKey());
        assertFalse(ModConfig.fromProperties(new Properties(), null).isEnabled());
    }

    @Test
    void clampsNumbersAndSurvivesGarbage() {
        Properties props = new Properties();
        props.setProperty("maxWebSockets", "50");
        props.setProperty("originalAudioVolume", "7");
        ModConfig config = ModConfig.fromProperties(props, "k");
        assertEquals(ModConfig.MAX_WEB_SOCKETS_CAP, config.getMaxWebSockets());
        assertEquals(1f, config.getOriginalAudioVolume());

        props.setProperty("maxWebSockets", "lots");
        props.setProperty("originalAudioVolume", "loud");
        config = ModConfig.fromProperties(props, "k");
        assertEquals(ModConfig.MAX_WEB_SOCKETS_CAP, config.getMaxWebSockets());
        assertEquals(0.15f, config.getOriginalAudioVolume());
    }
}
