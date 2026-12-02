package me.sshcrack.live_voice_translate;

import me.sshcrack.gemini_live_lib.gson.BidiGenerateContentSetup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in live check against the real Live API. Skipped unless these are set:
 * <ul>
 *   <li>{@code LIVE_TRANSLATE_SMOKE_KEY_FILE}: a file containing {@code geminiApiKey: "..."} (e.g. a YACL json5),
 *       or just the key. The key is never printed.</li>
 *   <li>{@code LIVE_TRANSLATE_SMOKE_WAV}: 48 kHz mono 16-bit speech, streamed in real time as 20 ms voice chat frames.</li>
 *   <li>optional {@code LIVE_TRANSLATE_SMOKE_OUT}: directory for the translated WAV.</li>
 *   <li>optional system/env {@code LIVE_TRANSLATE_SMOKE_MODEL} (default gemini-4-live-translate) and
 *       {@code LIVE_TRANSLATE_SMOKE_TARGET} (default en).</li>
 * </ul>
 * Run: {@code ./gradlew :1.21.1-fabric:test --tests '*LiveTranslateSmokeTest*'}
 */
class LiveTranslateSmokeTest {

    private static final int FRAME_48K = 960;
    private static final long FRAME_MS = 20;
    private static final long TAIL_WAIT_MS = 8000;

    @Test
    void translatesRecordedSpeech() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        String wav = System.getenv("LIVE_TRANSLATE_SMOKE_WAV");
        assumeTrue(keyFile != null && wav != null, "live smoke test not configured");

        String apiKey = readApiKey(Paths.get(keyFile));
        String model = ModConfig.resolveModel(envOr("LIVE_TRANSLATE_SMOKE_MODEL", "gemini-4-live-translate"));
        String target = envOr("LIVE_TRANSLATE_SMOKE_TARGET", "en");
        short[] speech = readWav48kMono(Paths.get(wav));

        long[] readyAt = {0};
        AtomicLong firstAudioAt = new AtomicLong();
        AtomicLong firstOutputTranscriptAt = new AtomicLong();
        StringBuffer inputTranscript = new StringBuffer();
        StringBuffer outputTranscript = new StringBuffer();
        ByteArrayOutputStream translated = new ByteArrayOutputStream();
        AtomicBoolean goAway = new AtomicBoolean();

        TranslateConnection.Factory factory = listener -> new GeminiTranslateClientImpl(
            "smoke", apiKey, model, target, true, new TranslateConnection.Listener() {
                @Override public void onReady(TranslateConnection c) {
                    readyAt[0] = System.nanoTime();
                    listener.onReady(c);
                }

                @Override public void onTranslatedAudio(TranslateConnection c, short[] pcm, int sampleRate) {
                    firstAudioAt.compareAndSet(0, System.nanoTime());
                    synchronized (translated) {
                        byte[] bytes = AudioResampler.shortsToLittleEndianBytes(AudioResampler.resample(pcm, sampleRate, 24000));
                        translated.write(bytes, 0, bytes.length);
                    }
                    listener.onTranslatedAudio(c, pcm, sampleRate);
                }

                @Override public void onGoAway(TranslateConnection c, String timeLeft) {
                    goAway.set(true);
                    listener.onGoAway(c, timeLeft);
                }

                @Override public void onClosed(TranslateConnection c, int code, String reason, boolean remote) {
                    listener.onClosed(c, code, reason, remote);
                }
            }) {
            @Override public void onInputTranscription(String text) {
                inputTranscript.append(text);
            }

            @Override public void onOutputTranscription(String text) {
                firstOutputTranscriptAt.compareAndSet(0, System.nanoTime());
                outputTranscript.append(text);
            }
        };

        PlayerTranslateSession session = new PlayerTranslateSession(UUID.randomUUID(), factory, System::currentTimeMillis);
        long connectStart = System.nanoTime();
        session.connect();
        long deadline = System.currentTimeMillis() + 15_000;
        while (!session.isConnected() && System.currentTimeMillis() < deadline) Thread.sleep(20);
        assertTrue(session.isConnected(), "setup did not complete within 15 s");

        long streamStart = System.nanoTime();
        long next = System.currentTimeMillis();
        for (int off = 0; off + FRAME_48K <= speech.length; off += FRAME_48K) {
            short[] frame = new short[FRAME_48K];
            System.arraycopy(speech, off, frame, 0, FRAME_48K);
            session.feedAudio(frame);
            next += FRAME_MS;
            long sleep = next - System.currentTimeMillis();
            if (sleep > 0) Thread.sleep(sleep);
        }
        long streamEnd = System.nanoTime();
        Thread.sleep(TAIL_WAIT_MS);
        session.close();

        double speechSeconds = speech.length / 48000.0;
        double outSeconds;
        synchronized (translated) {
            outSeconds = translated.size() / 2 / 24000.0;
        }
        System.out.printf(Locale.ROOT, "%n=== Live translate smoke (%s -> %s) ===%n", model, target);
        System.out.printf(Locale.ROOT, "setup (connect -> setupComplete): %d ms%n", ms(connectStart, readyAt[0]));
        System.out.printf(Locale.ROOT, "first translated audio after stream start: %s%n", fmt(streamStart, firstAudioAt.get()));
        System.out.printf(Locale.ROOT, "first output transcript after stream start: %s%n", fmt(streamStart, firstOutputTranscriptAt.get()));
        System.out.printf(Locale.ROOT, "input streamed: %.1f s (real time, %d ms), translated audio received: %.1f s, goAway: %s%n",
            speechSeconds, ms(streamStart, streamEnd), outSeconds, goAway.get());
        System.out.println("input transcript:  " + inputTranscript.toString().trim());
        System.out.println("output transcript: " + outputTranscript.toString().trim());

        String outDir = System.getenv("LIVE_TRANSLATE_SMOKE_OUT");
        if (outDir != null) {
            Path out = Paths.get(outDir, "translated-" + model.replace("models/", "") + ".wav");
            synchronized (translated) {
                writeWav(out, translated.toByteArray(), 24000);
            }
            System.out.println("translated audio: " + out);
        }

        assertTrue(firstAudioAt.get() != 0, "no translated audio received");
        assertTrue(outSeconds > speechSeconds * 0.3, "translated audio much shorter than the input");
    }

    private static String envOr(String name, String fallback) {
        String value = System.getProperty(name, System.getenv(name));
        return value == null || value.isBlank() ? fallback : value;
    }

    private static long ms(long fromNanos, long toNanos) {
        return (toNanos - fromNanos) / 1_000_000;
    }

    private static String fmt(long fromNanos, long toNanos) {
        return toNanos == 0 ? "never" : ms(fromNanos, toNanos) + " ms";
    }

    static String readApiKey(Path file) throws IOException {
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("geminiApiKey\"?\\s*[:=]\\s*\"([^\"]+)\"").matcher(content);
        String key = m.find() ? m.group(1) : content.trim();
        assertFalse(key.isEmpty() || key.contains("\n"), "no API key found in " + file);
        return key;
    }

    static short[] readWav48kMono(Path path) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
        buf.position(12);
        int channels = 0, rate = 0, bits = 0;
        while (buf.remaining() >= 8) {
            String id = new String(new byte[]{buf.get(), buf.get(), buf.get(), buf.get()}, StandardCharsets.US_ASCII);
            int size = buf.getInt();
            if (id.equals("fmt ")) {
                buf.getShort();
                channels = buf.getShort();
                rate = buf.getInt();
                buf.getInt();
                buf.getShort();
                bits = buf.getShort();
                buf.position(buf.position() + size - 16);
            } else if (id.equals("data")) {
                assertEquals(1, channels, "mono WAV expected");
                assertEquals(48000, rate, "48 kHz WAV expected");
                assertEquals(16, bits, "16-bit WAV expected");
                short[] samples = new short[Math.min(size, buf.remaining()) / 2];
                buf.asShortBuffer().get(samples);
                return samples;
            } else {
                buf.position(buf.position() + size + (size & 1));
            }
        }
        throw new IOException("no data chunk in " + path);
    }

    static void writeWav(Path path, byte[] pcm, int rate) throws IOException {
        Files.createDirectories(path.getParent());
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length)
            .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
            .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
            .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length);
        byte[] all = new byte[44 + pcm.length];
        System.arraycopy(header.array(), 0, all, 0, 44);
        System.arraycopy(pcm, 0, all, 44, pcm.length);
        Files.write(path, all);
    }

    /** The in-game "Test key" path, against the real API: a good key passes, a made-up one is reported as invalid. */
    @Test
    void keyCheckAcceptsRealKeyAndRejectsBogusKey() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        assumeTrue(keyFile != null, "live smoke test not configured");
        String apiKey = readApiKey(Paths.get(keyFile));
        GeminiKeyCheck.Result good = GeminiKeyCheck.check(apiKey, ModConfig.DEFAULT_MODEL, "de").get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(good.ok(), "real key rejected: " + good.error);
        GeminiKeyCheck.Result bad = GeminiKeyCheck.check("AIzaSyInvalidKeyForTesting0000000000000", ModConfig.DEFAULT_MODEL, "de")
            .get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(GeminiError.Kind.INVALID_KEY, bad.error.kind);
        GeminiKeyCheck.Result badLanguage = GeminiKeyCheck.check(apiKey, ModConfig.DEFAULT_MODEL, "xx-nope")
            .get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(GeminiError.Kind.BAD_LANGUAGE, badLanguage.error.kind);
        System.out.printf(Locale.ROOT, "%n=== Key check === good: %d ms, bogus: %s, bad language: %s%n",
            good.millis, bad.error.kind, badLanguage.error.kind);
    }

    /**
     * Checks whether the translate model accepts {@code sessionResumption} in the setup and hands out handles.
     * Extra opt-in: {@code LIVE_TRANSLATE_SMOKE_RESUMPTION=true}.
     */
    @Test
    void probeSessionResumption() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        String wav = System.getenv("LIVE_TRANSLATE_SMOKE_WAV");
        assumeTrue(keyFile != null && wav != null && "true".equals(System.getenv("LIVE_TRANSLATE_SMOKE_RESUMPTION")),
            "resumption probe not configured");
        String apiKey = readApiKey(Paths.get(keyFile));
        String model = ModConfig.resolveModel(envOr("LIVE_TRANSLATE_SMOKE_MODEL", "gemini-4-live-translate"));
        short[] speech = readWav48kMono(Paths.get(wav));

        AtomicBoolean ready = new AtomicBoolean();
        AtomicLong handles = new AtomicLong();
        AtomicBoolean resumable = new AtomicBoolean();
        StringBuffer closeInfo = new StringBuffer();
        TranslateConnection.Listener listener = new TranslateConnection.Listener() {
            @Override public void onReady(TranslateConnection c) { ready.set(true); }
            @Override public void onTranslatedAudio(TranslateConnection c, short[] pcm, int sampleRate) { }
            @Override public void onGoAway(TranslateConnection c, String timeLeft) { }
            @Override public void onClosed(TranslateConnection c, int code, String reason, boolean remote) {
                closeInfo.append(code).append(' ').append(reason);
            }
        };
        GeminiTranslateClientImpl client = new GeminiTranslateClientImpl("resumption-probe", apiKey, model, "en", false, listener) {
            @Override public BidiGenerateContentSetup getSetup() {
                BidiGenerateContentSetup setup = super.getSetup();
                setup.sessionResumption = new BidiGenerateContentSetup.SessionResumptionConfig();
                return setup;
            }

            @Override public void onSessionResumptionUpdate(String newHandle, boolean isResumable) {
                if (newHandle != null && !newHandle.isEmpty()) handles.incrementAndGet();
                if (isResumable) resumable.set(true);
            }
        };
        client.connect();
        long deadline = System.currentTimeMillis() + 15_000;
        while (!ready.get() && closeInfo.length() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(20);
        if (ready.get()) {
            int frames = Math.min(speech.length / 4800, 60); // up to 6 s in 100 ms chunks
            for (int i = 0; i < frames && client.isReady(); i++) {
                short[] chunk = new short[4800];
                System.arraycopy(speech, i * 4800, chunk, 0, 4800);
                client.sendAudio(AudioResampler.resample(chunk, 48000, 16000));
                Thread.sleep(100);
            }
            Thread.sleep(3000);
        }
        client.close();
        System.out.printf(Locale.ROOT, "%n=== Session resumption probe (%s) ===%nsetup accepted: %s, handles received: %d, resumable seen: %s, close: %s%n",
            model, ready.get(), handles.get(), resumable.get(), closeInfo.length() == 0 ? "-" : closeInfo);
    }
}
