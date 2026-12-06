package me.sshcrack.live_voice_translate;

import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Translation of one speaker's voice into one target language.
 * <p>
 * A Live API connection lasts about ten minutes and announces its end with a goAway. On goAway the session
 * opens a replacement connection and keeps feeding the old one until the replacement is ready, so a speaker
 * who talks through the limit loses no audio. Translation needs no conversation history, so the replacement
 * is a fresh session rather than a resumed one.
 */
public class PlayerTranslateSession implements TranslateConnection.Listener {

    static final long IDLE_TIMEOUT_MS = 5000;
    /**
     * Gemini keeps streaming (silent) output while a connection is open, so playback never fully drains;
     * after this long without input the session closes anyway. Translation lags ~2-4 s, so the tail has played.
     */
    static final long IDLE_HARD_TIMEOUT_MS = 8000;
    /**
     * The translate model only produces output while it receives input, so when a speaker stops (voice chat then
     * sends nothing) the last words would never be translated. After this gap without voice packets the session
     * sends silence instead, for {@link #TAIL_SILENCE_MS}.
     */
    static final long TAIL_GAP_MS = 200;
    /** Translation lags ~2-3 s behind the speech; this much silence lets the last sentence finish. */
    static final long TAIL_SILENCE_MS = 4000;
    /** The Live API docs recommend ~100 ms input chunks; voice chat delivers 20 ms frames. */
    static final int SEND_CHUNK_SAMPLES_16K = 1600;
    private static final int MAX_QUEUED_FRAMES = 100;

    private final UUID playerId;
    private final TranslateConnection.Factory connectionFactory;
    private final LongSupplier clock;
    private volatile Consumer<GeminiError> errorListener = e -> { };
    /** Whether the speaker's consent still holds; checked under the send lock right before anything is sent. */
    private volatile java.util.function.BooleanSupplier consentCheck = () -> true;
    private final ConcurrentLinkedQueue<short[]> translatedFrames = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedFrameCount = new AtomicInteger();
    private volatile long lastAudioTimestamp;
    private short[] pendingAudio = new short[0];
    /** This speaker's 48 to 16 kHz filter state. */
    private final AudioResampler.Decimator decimator = new AudioResampler.Decimator();

    /** Connection that receives new audio once ready. */
    private TranslateConnection current;
    /** Connection that announced goAway; still fed until {@link #current} is ready, then closed. */
    private TranslateConnection retiring;
    private boolean connectStarted;
    private boolean closed;
    /** The current connection closed without a replacement; the session can't translate any more. */
    private boolean failed;

    public PlayerTranslateSession(UUID playerId, String apiKey, String model, String targetLanguage, boolean echoTargetLanguage) {
        this(playerId, GeminiTranslateClientImpl.factory("session " + playerId, apiKey, model, targetLanguage, echoTargetLanguage));
    }

    /** @param connectionFactory opens each connection (own key, or a token from the server) */
    public PlayerTranslateSession(UUID playerId, TranslateConnection.Factory connectionFactory) {
        this(playerId, connectionFactory, System::currentTimeMillis);
    }

    /**
     * Set by the manager: the speaker's consent. Checked under the same lock as every send, so once a withdrawal is
     * published nothing more goes out, even from a voice frame or timer tick that started just before.
     */
    public void setConsentCheck(java.util.function.BooleanSupplier consentCheck) {
        this.consentCheck = consentCheck;
    }

    /** Called (on a socket thread) when the current connection fails or is closed by the server with an error. */
    public void setErrorListener(Consumer<GeminiError> errorListener) {
        this.errorListener = errorListener;
    }

    PlayerTranslateSession(UUID playerId, TranslateConnection.Factory connectionFactory, LongSupplier clock) {
        this.playerId = playerId;
        this.connectionFactory = connectionFactory;
        this.clock = clock;
        this.lastAudioTimestamp = clock.getAsLong();
    }

    public synchronized void connect() {
        if (closed || connectStarted) return;
        connectStarted = true;
        LiveVoiceTranslate.LOGGER.info("[Session {}] Connecting to Gemini...", playerId);
        current = connectionFactory.create(this);
        current.connect();
    }

    /** Feeds 48 kHz voice chat audio, sent on in ~100 ms chunks. Dropped while no connection is ready or after close. */
    public void feedAudio(short[] pcm48k) {
        short[] chunk;
        TranslateConnection target;
        synchronized (this) {
            lastAudioTimestamp = clock.getAsLong();
            target = closed || !consentCheck.getAsBoolean() ? null : audioTarget();
            if (target == null) {
                pendingAudio = new short[0];
                return;
            }
            short[] pcm16k = decimator.process(pcm48k);
            short[] joined = new short[pendingAudio.length + pcm16k.length];
            System.arraycopy(pendingAudio, 0, joined, 0, pendingAudio.length);
            System.arraycopy(pcm16k, 0, joined, pendingAudio.length, pcm16k.length);
            if (joined.length < SEND_CHUNK_SAMPLES_16K) {
                pendingAudio = joined;
                return;
            }
            pendingAudio = new short[0];
            chunk = joined;
            // Sent under the lock, so nothing goes out once close() (e.g. on withdrawn consent) has returned.
            target.sendAudio(chunk);
        }
    }

    /**
     * Called every 100 ms. Once the speaker has been quiet for {@link #TAIL_GAP_MS}, sends 100 ms of silence (the
     * first chunk carries any left-over audio), for {@link #TAIL_SILENCE_MS}, so Gemini finishes the translation.
     * Doesn't count as the speaker talking, and sends nothing after {@link #close()}.
     */
    public void feedTailSilence() {
        synchronized (this) {
            // Decided under the lock, so a voice frame arriving meanwhile is never padded or sent early.
            long quiet = clock.getAsLong() - lastAudioTimestamp;
            if (quiet < TAIL_GAP_MS || quiet >= TAIL_GAP_MS + TAIL_SILENCE_MS) return;
            TranslateConnection target = closed || !consentCheck.getAsBoolean() ? null : audioTarget();
            if (target == null) return;
            short[] chunk = new short[SEND_CHUNK_SAMPLES_16K];
            System.arraycopy(pendingAudio, 0, chunk, 0, Math.min(pendingAudio.length, chunk.length));
            pendingAudio = new short[0];
            target.sendAudio(chunk);
        }
    }

    /** Marks the speaker as still talking while their session waits for a free slot. */
    public void touch() {
        lastAudioTimestamp = clock.getAsLong();
    }

    private synchronized TranslateConnection audioTarget() {
        if (current != null && current.isReady()) return current;
        if (retiring != null && retiring.isReady()) return retiring;
        return null;
    }

    @Override
    public void onReady(TranslateConnection connection) {
        TranslateConnection toClose = null;
        synchronized (this) {
            if (closed) {
                toClose = connection;
            } else if (connection == current && retiring != null) {
                LiveVoiceTranslate.LOGGER.info("[Session {}] Replacement connection ready, closing the old one", playerId);
                toClose = retiring;
                retiring = null;
            }
        }
        if (toClose != null) toClose.close();
    }

    @Override
    public void onGoAway(TranslateConnection connection, String timeLeft) {
        TranslateConnection replacement;
        synchronized (this) {
            if (closed || connection != current) return;
            LiveVoiceTranslate.LOGGER.info("[Session {}] goAway (timeLeft={}), opening a replacement connection", playerId, timeLeft);
            if (retiring != null) retiring.close();
            retiring = connection;
            replacement = connectionFactory.create(this);
            current = replacement;
        }
        replacement.connect();
    }

    @Override
    public void onClosed(TranslateConnection connection, int code, String reason, boolean remote) {
        boolean wasCurrent;
        synchronized (this) {
            if (connection == retiring) retiring = null;
            wasCurrent = connection == current && !closed;
            if (wasCurrent) failed = true;
        }
        // If the current connection drops, the session stops being connected; the manager closes it once idle
        // and opens a new one when the speaker talks again.
        if (wasCurrent) {
            GeminiError error = GeminiError.fromClose(code, reason, remote);
            if (error != null) errorListener.accept(error);
        }
    }

    @Override
    public void onError(TranslateConnection connection, Exception error) {
        boolean wasCurrent;
        synchronized (this) {
            wasCurrent = connection == current && !closed;
        }
        if (wasCurrent) errorListener.accept(GeminiError.fromException(error));
    }

    /** True once a connection was started and none can take audio, i.e. the session failed or ended. */
    public synchronized boolean isDead() {
        return closed || failed;
    }

    @Override
    public void onTranslatedAudio(TranslateConnection connection, short[] pcm, int sampleRate) {
        enqueueTranslatedFrame(AudioResampler.resample(pcm, sampleRate, 48000));
    }

    public void enqueueTranslatedFrame(short[] pcm48k) {
        if (queuedFrameCount.get() >= MAX_QUEUED_FRAMES) {
            translatedFrames.poll();
        } else {
            queuedFrameCount.incrementAndGet();
        }
        translatedFrames.add(pcm48k);
    }

    public short[] pollTranslatedFrame() {
        short[] frame = translatedFrames.poll();
        if (frame != null) {
            queuedFrameCount.decrementAndGet();
        }
        return frame;
    }

    public boolean isIdle() {
        return (clock.getAsLong() - lastAudioTimestamp) > IDLE_TIMEOUT_MS;
    }

    /** Whether the session can be closed: idle and its playback finished, or idle for a long time. */
    public boolean canClose(boolean playbackDrained) {
        long idle = clock.getAsLong() - lastAudioTimestamp;
        return idle > IDLE_HARD_TIMEOUT_MS || (idle > IDLE_TIMEOUT_MS && playbackDrained);
    }

    /** True while some connection can take audio, including during a goAway handover. */
    public boolean isConnected() {
        return audioTarget() != null;
    }

    public void close() {
        TranslateConnection a, b;
        synchronized (this) {
            closed = true;
            pendingAudio = new short[0];
            a = current;
            b = retiring;
            current = null;
            retiring = null;
        }
        if (a != null) a.close();
        if (b != null) b.close();
        while (pollTranslatedFrame() != null) {
            // drop translated audio that was not played yet
        }
    }

    public UUID getPlayerId() {
        return playerId;
    }
}
