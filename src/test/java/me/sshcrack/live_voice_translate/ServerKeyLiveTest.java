package me.sshcrack.live_voice_translate;

import me.sshcrack.gemini_live_lib.auth.GeminiCredential;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyService;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyTestAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in live check of server-provided translation: the "server" mints a locked single-use token with the real key,
 * the "client" translates synthetic speech with only that token, through the same {@link PlayerTranslateSession} and
 * {@link TokenTranslateConnection} as in game. Also checks that a token can't start a second session. Needs
 * {@code LIVE_TRANSLATE_SMOKE_KEY_FILE} (see {@link LiveTranslateSmokeTest}) and {@code LIVE_TRANSLATE_SERVERKEY_WAV}
 * (48 kHz mono speech); optional {@code LIVE_TRANSLATE_SERVERKEY_OUT} for the translated WAV. Never prints the key or
 * a token.
 */
class ServerKeyLiveTest {

    private static final int FRAME_48K = 960;

    @AfterEach
    void tearDown() {
        ServerKeyClient.sender = (protocol, id, model, language, echo) -> false;
        ServerKeyClient.get().reset();
    }

    @Test
    void translatesWithAServerToken() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        String wav = System.getenv("LIVE_TRANSLATE_SERVERKEY_WAV");
        assumeTrue(keyFile != null && wav != null, "live server key test not configured");
        String apiKey = LiveTranslateSmokeTest.readApiKey(Paths.get(keyFile));
        String model = ModConfig.resolveModel("gemini-4-live-translate");
        String target = "en";

        // Server side, as in game (own thread pool, per-player limit), wired straight to the client.
        ServerKeyService service = ServerKeyTestAccess.realService(apiKey);
        UUID listener = UUID.randomUUID();
        ServerKeyClient client = ServerKeyClient.get();
        ServerKeyClient.sender = (protocol, id, m, language, echo) -> {
            service.request(listener, true, m, language, echo, r ->
                client.onResponse(ServerKeyProtocol.PROTOCOL, id, r.status.ordinal(), r.token, r.retryAfterSeconds));
            return true;
        };
        client.onOffer(ServerKeyProtocol.PROTOCOL, true);

        PlayerTranslateSession session = new PlayerTranslateSession(UUID.randomUUID(),
            TokenTranslateConnection.factory("serverkey live", model, target, true));
        StringBuilder errors = new StringBuilder();
        session.setErrorListener(e -> errors.append(e).append(' '));
        session.connect();
        long deadline = System.currentTimeMillis() + 20_000;
        while (!session.isConnected() && System.currentTimeMillis() < deadline) Thread.sleep(20);
        assertTrue(session.isConnected(), "no session with a server token: " + errors);

        short[] speech = LiveTranslateSmokeTest.readWav48kMono(Paths.get(wav));
        ByteArrayOutputStream translated = new ByteArrayOutputStream();
        long start = System.currentTimeMillis();
        int frames = speech.length / FRAME_48K;
        long end = start + frames * 20L + 9_000;
        int sent = 0;
        while (System.currentTimeMillis() < end) {
            long now = System.currentTimeMillis();
            while (sent < frames && start + sent * 20L <= now) {
                session.feedAudio(java.util.Arrays.copyOfRange(speech, sent * FRAME_48K, (sent + 1) * FRAME_48K));
                sent++;
            }
            session.feedTailSilence();
            short[] out;
            while ((out = session.pollTranslatedFrame()) != null) {
                byte[] bytes = AudioResampler.shortsToLittleEndianBytes(out);
                translated.write(bytes, 0, bytes.length);
            }
            Thread.sleep(10);
        }
        session.close();
        short[] pcm = AudioResampler.littleEndianBytesToShorts(translated.toByteArray());
        double loudSeconds = loudSamples(pcm) / 48000.0;
        String out = System.getenv("LIVE_TRANSLATE_SERVERKEY_OUT");
        if (out != null) writeWav48k(Paths.get(out), pcm);
        System.out.println("SERVERKEY_LIVE: tokens=" + service.tokensIssued() + " translatedAudio=" + pcm.length / 48000.0
            + "s loud=" + loudSeconds + "s errors=" + errors);
        assertTrue(loudSeconds > 1.0, "no translated speech came back: " + errors);
        assertEquals(1, service.tokensIssued());
    }

    @Test
    void aTokenStartsOnlyOneSession() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        assumeTrue(keyFile != null && System.getenv("LIVE_TRANSLATE_SERVERKEY_WAV") != null, "live server key test not configured");
        String apiKey = LiveTranslateSmokeTest.readApiKey(Paths.get(keyFile));
        String model = ModConfig.resolveModel("gemini-4-live-translate");
        String token = ServerKeyTestAccess.mint(apiKey, model, "en", true);
        assertTrue(token.startsWith("auth_tokens/"));

        assertNull(open(token, model), "first session with the token");
        String second = open(token, model);
        assertNotNull(second, "a used token must not start a second session");
        System.out.println("SERVERKEY_LIVE: second use rejected (" + second + ")");
    }

    /** Opens one session with the token; null if setup completed, otherwise why not. */
    private static String open(String token, String model) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        GeminiTranslateClientImpl c = new GeminiTranslateClientImpl("token check", GeminiCredential.ephemeralToken(token),
            model, "en", true, false, new TranslateConnection.Listener() {
                @Override public void onReady(TranslateConnection conn) { result.complete(null); }
                @Override public void onTranslatedAudio(TranslateConnection conn, short[] pcm, int rate) { }
                @Override public void onGoAway(TranslateConnection conn, String timeLeft) { }
                @Override public void onClosed(TranslateConnection conn, int code, String reason, boolean remote) {
                    result.complete("closed " + code + " " + GeminiError.scrub(String.valueOf(reason)));
                }
                @Override public void onError(TranslateConnection conn, Exception e) {
                    result.complete("error " + e.getClass().getSimpleName());
                }
            });
        c.connect();
        try {
            return result.get(20, TimeUnit.SECONDS);
        } finally {
            c.close();
        }
    }

    private static int loudSamples(short[] pcm) {
        int n = 0;
        for (short s : pcm) if (Math.abs(s) > 1000) n++;
        return n * 4; // speech is loud only part of the time; a rough measure of seconds with voice
    }

    private static void writeWav48k(Path path, short[] pcm) throws java.io.IOException {
        byte[] data = AudioResampler.shortsToLittleEndianBytes(pcm);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + data.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + data.length).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16)
            .putShort((short) 1).putShort((short) 1).putInt(48000).putInt(96000).putShort((short) 2).putShort((short) 16)
            .put("data".getBytes()).putInt(data.length).put(data);
        Files.write(path, b.array());
    }
}
