package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class PlayerTranslateSessionTest {

    /** 100 ms of 48 kHz audio = one 1600-sample chunk at 16 kHz. */
    private static final short[] HUNDRED_MS_48K = new short[4800];
    private static final short[] TWENTY_MS_48K = new short[960];

    static class FakeConnection implements TranslateConnection {
        final Listener listener;
        boolean connected, ready, closed;
        final List<short[]> sent = new ArrayList<>();

        FakeConnection(Listener listener) {
            this.listener = listener;
        }

        @Override public void connect() { connected = true; }
        @Override public boolean isReady() { return ready && !closed; }
        @Override public void sendAudio(short[] pcm16k) { sent.add(pcm16k); }
        @Override public void close() { closed = true; }

        void becomeReady() {
            ready = true;
            listener.onReady(this);
        }
    }

    private final List<FakeConnection> connections = new ArrayList<>();
    private final AtomicLong now = new AtomicLong(1_000);
    private PlayerTranslateSession session;

    @BeforeEach
    void setUp() {
        session = new PlayerTranslateSession(UUID.randomUUID(), listener -> {
            FakeConnection c = new FakeConnection(listener);
            connections.add(c);
            return c;
        }, now::get);
    }

    @Test
    void dropsAudioUntilReadyThenSendsHundredMsChunks() {
        session.connect();
        FakeConnection first = connections.get(0);
        assertTrue(first.connected);
        session.feedAudio(HUNDRED_MS_48K);
        assertFalse(session.isConnected());
        assertTrue(first.sent.isEmpty());

        first.becomeReady();
        for (int i = 0; i < 4; i++) session.feedAudio(TWENTY_MS_48K);
        assertTrue(first.sent.isEmpty(), "80 ms is buffered");
        session.feedAudio(TWENTY_MS_48K);
        assertEquals(1, first.sent.size());
        assertEquals(PlayerTranslateSession.SEND_CHUNK_SAMPLES_16K, first.sent.get(0).length);
    }

    @Test
    void keepsSendingSilenceAfterTheSpeakerStopsSoTheLastWordsAreTranslated() {
        session.connect();
        FakeConnection c = connections.get(0);
        c.becomeReady();
        session.feedAudio(HUNDRED_MS_48K);
        for (int i = 0; i < 2; i++) session.feedAudio(TWENTY_MS_48K); // 40 ms left over, not sent yet
        assertEquals(1, c.sent.size());

        session.feedTailSilence(); // still talking (no gap yet)
        assertEquals(1, c.sent.size());

        now.addAndGet(PlayerTranslateSession.TAIL_GAP_MS);
        session.feedTailSilence();
        assertEquals(2, c.sent.size(), "the left-over audio goes out, padded with silence");
        assertEquals(PlayerTranslateSession.SEND_CHUNK_SAMPLES_16K, c.sent.get(1).length);

        while (now.get() < 1_000 + PlayerTranslateSession.TAIL_GAP_MS + PlayerTranslateSession.TAIL_SILENCE_MS + 1_000) {
            now.addAndGet(100);
            session.feedTailSilence();
        }
        int silent = c.sent.size() - 1;
        assertEquals(PlayerTranslateSession.TAIL_SILENCE_MS / 100, silent, "about TAIL_SILENCE_MS of silence in 100 ms chunks, then nothing");
        for (short[] chunk : c.sent.subList(2, c.sent.size())) {
            assertEquals(PlayerTranslateSession.SEND_CHUNK_SAMPLES_16K, chunk.length);
            for (short v : chunk) assertEquals(0, v);
        }
        assertTrue(session.isIdle(), "silence doesn't count as the speaker talking");
    }

    @Test
    void nothingIsSentOnceConsentIsGoneEvenBeforeTheSessionIsClosed() {
        boolean[] allowed = {true};
        session.setConsentCheck(() -> allowed[0]);
        session.connect();
        FakeConnection c = connections.get(0);
        c.becomeReady();
        session.feedAudio(HUNDRED_MS_48K);
        session.feedAudio(TWENTY_MS_48K);
        assertEquals(1, c.sent.size());
        allowed[0] = false; // withdrawal published, close not yet called
        session.feedAudio(HUNDRED_MS_48K);
        now.addAndGet(PlayerTranslateSession.TAIL_GAP_MS);
        session.feedTailSilence();
        assertEquals(1, c.sent.size(), "no speech and no buffered tail after the withdrawal");
    }

    @Test
    void sendsNoSilenceAfterClose() {
        session.connect();
        FakeConnection c = connections.get(0);
        c.becomeReady();
        session.feedAudio(HUNDRED_MS_48K);
        session.close();
        now.addAndGet(PlayerTranslateSession.TAIL_GAP_MS + 100);
        session.feedTailSilence();
        assertEquals(1, c.sent.size());
    }

    @Test
    void sendsNoSilenceBeforeAnyConnectionIsReady() {
        session.connect();
        now.addAndGet(PlayerTranslateSession.TAIL_GAP_MS + 100);
        session.feedTailSilence();
        assertTrue(connections.get(0).sent.isEmpty());
    }

    @Test
    void goAwayHandsOverWithoutDroppingAudio() {
        session.connect();
        FakeConnection first = connections.get(0);
        first.becomeReady();

        first.listener.onGoAway(first, "10s");
        assertEquals(2, connections.size());
        FakeConnection second = connections.get(1);
        assertTrue(second.connected);

        // Replacement not ready yet: the old connection keeps receiving audio.
        session.feedAudio(HUNDRED_MS_48K);
        assertEquals(1, first.sent.size());
        assertTrue(session.isConnected());

        second.becomeReady();
        assertTrue(first.closed, "old connection closed once the replacement is ready");
        session.feedAudio(HUNDRED_MS_48K);
        assertEquals(1, first.sent.size());
        assertEquals(1, second.sent.size());
    }

    @Test
    void ignoresGoAwayFromAConnectionAlreadyBeingReplaced() {
        session.connect();
        FakeConnection first = connections.get(0);
        first.becomeReady();
        first.listener.onGoAway(first, "10s");
        first.listener.onGoAway(first, "5s");
        assertEquals(2, connections.size());
    }

    @Test
    void closeClosesBothConnectionsAndLateReadyIsClosed() {
        session.connect();
        FakeConnection first = connections.get(0);
        first.becomeReady();
        first.listener.onGoAway(first, "10s");
        FakeConnection second = connections.get(1);

        session.close();
        assertTrue(first.closed);
        assertTrue(second.closed);
        assertFalse(session.isConnected());
    }

    @Test
    void idleAfterTimeout() {
        session.connect();
        assertFalse(session.isIdle());
        now.addAndGet(PlayerTranslateSession.IDLE_TIMEOUT_MS + 1);
        assertTrue(session.isIdle());
        session.feedAudio(TWENTY_MS_48K);
        assertFalse(session.isIdle());
    }

    @Test
    void closesWhenDrainedOrAfterHardTimeout() {
        session.connect();
        now.addAndGet(PlayerTranslateSession.IDLE_TIMEOUT_MS + 1);
        assertTrue(session.canClose(true));
        assertFalse(session.canClose(false), "still playing the translation tail");
        now.set(1_000 + PlayerTranslateSession.IDLE_HARD_TIMEOUT_MS + 1);
        assertTrue(session.canClose(false), "Gemini's endless silent output must not keep it open");
    }

    @Test
    void translatedAudioIsResampledTo48k() {
        session.onTranslatedAudio(null, new short[2400], 24000);
        short[] frame = session.pollTranslatedFrame();
        assertNotNull(frame);
        assertEquals(4800, frame.length);
        assertNull(session.pollTranslatedFrame());
    }
}
