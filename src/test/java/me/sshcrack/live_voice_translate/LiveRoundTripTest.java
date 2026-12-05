package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in round trip against the real Live API, driven by {@code scripts/live-roundtrip.sh}: synthetic speech is
 * streamed through {@link PlayerTranslateSession} the way the mod does in game (20 ms voice chat frames in real
 * time, nothing while the speaker is quiet, tail silence every 100 ms, the idle close every second), and the
 * translated audio is written per case for an independent transcription (Whisper) by
 * {@code scripts/roundtrip_check.py}. This test only checks that audio came back and nothing arrived after close.
 * <p>
 * Needs {@code LIVE_TRANSLATE_SMOKE_KEY_FILE} (see {@link LiveTranslateSmokeTest}), {@code LIVE_TRANSLATE_ROUNDTRIP_IN}
 * (folder with the input clips, 48 kHz mono 16-bit) and {@code LIVE_TRANSLATE_ROUNDTRIP_OUT}. Optional
 * {@code LIVE_TRANSLATE_ROUNDTRIP_CASES}: comma-separated case names to run.
 */
class LiveRoundTripTest {

    private static final int FRAME_48K = 960;
    private static final long FRAME_MS = 20;
    /** How long a case keeps running after its input ends; longer than the idle close so that is exercised. */
    private static final long AFTER_INPUT_MS = 10_000;

    /**
     * One scenario. {@code script} is a list of steps: a clip name (streamed in real time), {@code gap:MS} (the
     * speaker is quiet, voice chat sends nothing), {@code quiet:MS} (voice chat sends silent frames, e.g. open mic
     * in a quiet room), {@code chop:CLIP:TALK_MS:GAP_MS} (clip streamed in bursts, like push-to-talk taps) or
     * {@code withdraw} (the speaker withdraws consent: the manager closes the session).
     */
    static final class Case {
        final String name, target;
        final boolean echo;
        final String[] script;

        Case(String name, String target, boolean echo, String... script) {
            this.name = name;
            this.target = target;
            this.echo = echo;
            this.script = script;
        }

        String name() { return name; }
        String target() { return target; }
        boolean echo() { return echo; }
        String[] script() { return script; }
    }

    static final List<Case> CASES = java.util.Arrays.asList(
        new Case("continuous_de_en", "en", true, "long_de"),
        new Case("short_de_en", "en", true, "short_de"),
        new Case("pause_de_en", "en", true, "pause_a_de", "gap:3000", "pause_b_de"),
        new Case("chopped_de_en", "en", true, "chop:long_de:1500:400"),
        new Case("continuous_de_es", "es", true, "long_de"),
        new Case("english_echo_en", "en", true, "english_en"),
        new Case("english_no_echo_en", "en", false, "english_en"),
        new Case("withdraw_de_en", "en", true, "long_de@6000", "withdraw"),
        new Case("quiet_room_en", "en", true, "quiet:6000")
    );

    @Test
    void roundTrip() throws Exception {
        String keyFile = System.getenv("LIVE_TRANSLATE_SMOKE_KEY_FILE");
        String in = System.getenv("LIVE_TRANSLATE_ROUNDTRIP_IN");
        String out = System.getenv("LIVE_TRANSLATE_ROUNDTRIP_OUT");
        assumeTrue(keyFile != null && in != null && out != null, "live round trip not configured");
        String apiKey = LiveTranslateSmokeTest.readApiKey(Paths.get(keyFile));
        String model = ModConfig.resolveModel(System.getenv().getOrDefault("LIVE_TRANSLATE_SMOKE_MODEL", "gemini-4-live-translate"));
        String only = System.getenv("LIVE_TRANSLATE_ROUNDTRIP_CASES");
        List<String> failures = new ArrayList<>();
        for (Case c : CASES) {
            if (only != null && !only.trim().isEmpty() && !java.util.Arrays.asList(only.split(",")).contains(c.name())) continue;
            String problem = run(c, apiKey, model, Paths.get(in), Paths.get(out));
            if (problem != null) failures.add(c.name() + ": " + problem);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private String run(Case c, String apiKey, String model, Path in, Path out) throws Exception {
        ByteArrayOutputStream translated = new ByteArrayOutputStream();
        AtomicLong afterClose = new AtomicLong();
        AtomicBoolean closedFlag = new AtomicBoolean();
        StringBuffer modelTranscript = new StringBuffer();
        long[] firstAudioAt = {0};
        TranslateConnection.Factory factory = listener -> new GeminiTranslateClientImpl(
            "roundtrip " + c.name(), apiKey, model, c.target(), c.echo(), true, new TranslateConnection.Listener() {
                @Override public void onReady(TranslateConnection conn) { listener.onReady(conn); }
                @Override public void onTranslatedAudio(TranslateConnection conn, short[] pcm, int rate) {
                    short[] at24k = AudioResampler.resample(pcm, rate, 24000);
                    if (closedFlag.get()) {
                        afterClose.addAndGet(at24k.length);
                        return;
                    }
                    if (firstAudioAt[0] == 0 && !isSilent(at24k)) firstAudioAt[0] = System.currentTimeMillis();
                    byte[] bytes = AudioResampler.shortsToLittleEndianBytes(at24k);
                    synchronized (translated) {
                        translated.write(bytes, 0, bytes.length);
                    }
                    listener.onTranslatedAudio(conn, pcm, rate);
                }
                @Override public void onGoAway(TranslateConnection conn, String timeLeft) { listener.onGoAway(conn, timeLeft); }
                @Override public void onClosed(TranslateConnection conn, int code, String reason, boolean remote) {
                    listener.onClosed(conn, code, reason, remote);
                }
            }) {
            @Override public void onOutputTranscription(String text) {
                if (!closedFlag.get()) modelTranscript.append(text);
            }
        };

        PlayerTranslateSession session = new PlayerTranslateSession(UUID.randomUUID(), factory, System::currentTimeMillis);
        session.connect();
        long deadline = System.currentTimeMillis() + 15_000;
        while (!session.isConnected() && System.currentTimeMillis() < deadline) Thread.sleep(20);
        if (!session.isConnected()) return "setup did not complete within 15 s";

        // The manager's timers, as in game: tail silence every 100 ms, idle close every second.
        long start = System.currentTimeMillis();
        long[] closedAt = {0};
        String[] closedBy = {"-"};
        Thread timers = new Thread(() -> {
            long nextIdle = System.currentTimeMillis() + 1000;
            while (!closedFlag.get()) {
                session.feedTailSilence();
                if (System.currentTimeMillis() >= nextIdle) {
                    nextIdle += 1000;
                    // In game, playback never fully drains (Gemini streams silent audio), so drained is false.
                    if (session.canClose(false) || session.isDead()) {
                        synchronized (closedFlag) {
                            if (closedFlag.compareAndSet(false, true)) {
                                closedAt[0] = System.currentTimeMillis();
                                closedBy[0] = session.isDead() ? "dead" : "idle";
                                session.close();
                            }
                        }
                    }
                }
                try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            }
        }, "roundtrip-timers");
        timers.setDaemon(true);
        timers.start();

        for (String step : c.script()) {
            if (closedFlag.get()) break;
            if (step.equals("withdraw")) {
                synchronized (closedFlag) {
                    if (closedFlag.compareAndSet(false, true)) {
                        closedAt[0] = System.currentTimeMillis();
                        closedBy[0] = "withdraw";
                        session.close();
                    }
                }
            } else if (step.startsWith("gap:")) {
                Thread.sleep(Long.parseLong(step.substring(4)));
            } else if (step.startsWith("quiet:")) {
                stream(session, new short[(int) (48 * Long.parseLong(step.substring(6)))], closedFlag);
            } else if (step.startsWith("chop:")) {
                String[] p = step.split(":");
                short[] clip = LiveTranslateSmokeTest.readWav48kMono(in.resolve(p[1] + ".wav"));
                int talk = 48 * Integer.parseInt(p[2]);
                for (int off = 0; off < clip.length && !closedFlag.get(); off += talk) {
                    short[] burst = new short[Math.min(talk, clip.length - off)];
                    System.arraycopy(clip, off, burst, 0, burst.length);
                    stream(session, burst, closedFlag);
                    Thread.sleep(Long.parseLong(p[3]));
                }
            } else {
                String[] p = step.split("@");
                short[] clip = LiveTranslateSmokeTest.readWav48kMono(in.resolve(p[0] + ".wav"));
                if (p.length > 1) clip = java.util.Arrays.copyOf(clip, Math.min(clip.length, 48 * Integer.parseInt(p[1])));
                stream(session, clip, closedFlag);
            }
        }
        long inputEnd = System.currentTimeMillis();
        while (!closedFlag.get() && System.currentTimeMillis() < inputEnd + AFTER_INPUT_MS) Thread.sleep(50);
        Thread.sleep(1500); // anything still arriving after close is counted
        boolean closedInTime = closedFlag.get();
        if (!closedInTime) {
            synchronized (closedFlag) {
                closedFlag.set(true);
                closedAt[0] = System.currentTimeMillis();
                closedBy[0] = "test end";
                session.close();
            }
        }
        timers.interrupt();

        byte[] pcm;
        synchronized (translated) {
            pcm = translated.toByteArray();
        }
        Files.createDirectories(out);
        LiveTranslateSmokeTest.writeWav(out.resolve(c.name() + ".wav"), pcm, 24000);
        String json = String.format(Locale.ROOT,
            "{\"case\":\"%s\",\"target\":\"%s\",\"echo\":%s,\"inputSeconds\":%.2f,\"firstAudioMs\":%d,\"closedBy\":\"%s\","
                + "\"closedAfterInputEndMs\":%d,\"audioSeconds\":%.2f,\"audioAfterCloseMs\":%d,\"modelTranscript\":\"%s\"}\n",
            c.name(), c.target(), c.echo(), (inputEnd - start) / 1000.0, firstAudioAt[0] == 0 ? -1 : firstAudioAt[0] - start,
            closedBy[0], closedAt[0] - inputEnd, pcm.length / 2 / 24000.0, afterClose.get() * 1000 / 24000,
            modelTranscript.toString().trim().replace("\\", "\\\\").replace("\"", "\\\""));
        Files.write(out.resolve(c.name() + ".json"), json.getBytes(StandardCharsets.UTF_8));
        System.out.print(json);

        if (afterClose.get() > 24000 / 5) return "translated audio kept arriving after the session was closed";
        if (c.script()[0].startsWith("quiet:")) return null;
        if (c.name().equals("english_no_echo_en")) return null; // may legitimately stay silent; the checker decides
        if (firstAudioAt[0] == 0) return "no translated speech";
        return null;
    }

    /** Streams audio as 20 ms voice chat frames in real time. */
    private static void stream(PlayerTranslateSession session, short[] clip, AtomicBoolean stop) throws InterruptedException {
        long next = System.currentTimeMillis();
        for (int off = 0; off < clip.length && !stop.get(); off += FRAME_48K) {
            short[] frame = new short[FRAME_48K];
            System.arraycopy(clip, off, frame, 0, Math.min(FRAME_48K, clip.length - off));
            session.feedAudio(frame);
            next += FRAME_MS;
            long sleep = next - System.currentTimeMillis();
            if (sleep > 0) Thread.sleep(sleep);
        }
    }

    private static boolean isSilent(short[] pcm) {
        for (short s : pcm) if (Math.abs(s) > 300) return false;
        return true;
    }
}
