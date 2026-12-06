package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class GeminiErrorTest {

    @TempDir
    Path dir;

    @Test
    void classifiesRealServerReasons() {
        // Reasons observed from the live API (2026-12-02).
        assertEquals(GeminiError.Kind.INVALID_KEY,
            GeminiError.fromClose(1007, "API key not valid. Please pass a valid API key.", true).kind);
        assertEquals(GeminiError.Kind.BAD_LANGUAGE, GeminiError.fromClose(1007,
            "target_language_code is not a valid BCP-47 language code. Use a supported code such as \"es\" or \"en-US\".", true).kind);
        assertEquals(GeminiError.Kind.MODEL_UNAVAILABLE, GeminiError.fromClose(1008,
            "models/gemini-does-not-exist is not found for API version v1beta, or is not supported for bidiGenerateContent.", true).kind);
        assertEquals(GeminiError.Kind.QUOTA,
            GeminiError.fromClose(1011, "You exceeded your current quota, please check your plan", true).kind);
        assertEquals(GeminiError.Kind.TIMEOUT, GeminiError.fromClose(1006, "Gemini startup deadline exceeded", false).kind);
        assertEquals(GeminiError.Kind.NETWORK, GeminiError.fromClose(1006, "", true).kind);
        assertNull(GeminiError.fromClose(1000, "", true));
        assertNull(GeminiError.fromClose(1006, "", false), "our own close");
        assertEquals(GeminiError.Kind.NETWORK, GeminiError.fromException(new java.net.UnknownHostException("x")).kind);
    }

    @Test
    void scrubsKeysAndQueryStrings() {
        String scrubbed = GeminiError.scrub("failed wss://host/path?key=AIzaSyABCDEFGHIJKLMNOP123 and AIzaSyZZZZZZZZZZZZZZZ");
        assertFalse(scrubbed.contains("AIzaSyABCDEF"));
        assertFalse(scrubbed.contains("AIzaSyZZZZ"));
        assertTrue(scrubbed.contains("key=<key>"));
    }

    @Test
    void scrubsNewStyleKeysAndTokens() {
        String scrubbed = GeminiError.scrub("bad AQ.FakeTestKeyNotReal_0000-0000 at ?access_token=FakeTokenNotReal0000");
        assertFalse(scrubbed.contains("FakeTestKeyNotReal"));
        assertFalse(scrubbed.contains("FakeTokenNotReal"));
        assertTrue(scrubbed.contains("access_token=<key>"));
    }

    @Test
    void duckScalesAndFullVolumeLeavesAudioAlone() {
        assertNull(TranslationManager.duck(new short[]{100}, 1f));
        assertArrayEquals(new short[]{25, -50}, TranslationManager.duck(new short[]{100, -200}, 0.25f));
        assertArrayEquals(new short[]{0, 0}, TranslationManager.duck(new short[]{100, -200}, 0f));
    }

    @Test
    void wavReaderConvertsStereo24kToMono48k() throws Exception {
        short[] stereo = {100, 300, -100, -300};
        byte[] pcm = AudioResampler.shortsToLittleEndianBytes(stereo);
        Path wav = dir.resolve("t.wav");
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(44 + pcm.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
            .putShort((short) 2).putInt(24000).putInt(24000 * 4).putShort((short) 4).putShort((short) 16)
            .put("data".getBytes()).putInt(pcm.length).put(pcm);
        java.nio.file.Files.write(wav, h.array());
        short[] mono = WavReader.read48kMono(wav);
        assertEquals(4, mono.length);
        assertEquals(200, mono[0]);
        assertThrows(java.io.IOException.class, () -> WavReader.read48kMono(dir.resolve("t.wav").resolveSibling("nope.wav")));
    }
}
