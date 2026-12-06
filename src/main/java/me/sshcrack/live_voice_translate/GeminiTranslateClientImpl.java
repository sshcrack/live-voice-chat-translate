package me.sshcrack.live_voice_translate;

import com.google.gson.JsonObject;
import me.sshcrack.gemini_live_lib.GeminiLiveTranslateClient;
import me.sshcrack.gemini_live_lib.auth.GeminiCredential;
import me.sshcrack.gemini_live_lib.gson.BidiGenerateContentSetup;
import me.sshcrack.gemini_live_lib.gson.ClientMessages;
import me.sshcrack.gemini_live_lib.gson.RealtimeInput;
import me.sshcrack.gemini_live_lib.websocket.handshake.ServerHandshake;

/** A Gemini Live translate socket, adapted to {@link TranslateConnection}. */
public class GeminiTranslateClientImpl extends GeminiLiveTranslateClient implements TranslateConnection {

    private final String label;
    private final TranslateConnection.Listener listener;
    private final boolean transcripts;

    /**
     * @param model       {@code models/...} resource name, see {@link ModConfig#resolveModel(String)}
     * @param transcripts request input/output transcripts (used for captions and the smoke test)
     */
    public GeminiTranslateClientImpl(String label, String apiKey, String model, String targetLanguage,
                                     boolean transcripts, TranslateConnection.Listener listener) {
        this(label, apiKey, model, targetLanguage, true, transcripts, listener);
    }

    /** @param echoTargetLanguage repeat speech that is already in the target language */
    public GeminiTranslateClientImpl(String label, String apiKey, String model, String targetLanguage, boolean echoTargetLanguage,
                                     boolean transcripts, TranslateConnection.Listener listener) {
        this(label, GeminiCredential.apiKey(apiKey), model, targetLanguage, echoTargetLanguage, transcripts, listener);
    }

    /** @param credential the player's own key, or a token from the server ({@link GeminiCredential#ephemeralToken}) */
    public GeminiTranslateClientImpl(String label, GeminiCredential credential, String model, String targetLanguage,
                                     boolean echoTargetLanguage, boolean transcripts, TranslateConnection.Listener listener) {
        super(credential, model, targetLanguage, echoTargetLanguage, null);
        this.label = label;
        this.listener = listener;
        this.transcripts = transcripts;
    }

    public static TranslateConnection.Factory factory(String label, String apiKey, String model, String targetLanguage, boolean echoTargetLanguage) {
        return listener -> new GeminiTranslateClientImpl(label, apiKey, model, targetLanguage, echoTargetLanguage, false, listener);
    }

    /**
     * The setup a session for this translation sends, without transcripts. The server locks tokens to it, so it must
     * be built exactly like a real session's. Creating the client opens nothing.
     */
    public static BidiGenerateContentSetup translateSetup(String model, String targetLanguage, boolean echoTargetLanguage) {
        return new GeminiTranslateClientImpl("setup", GeminiCredential.apiKey("unused"), model, targetLanguage,
            echoTargetLanguage, false, NO_LISTENER).getSetup();
    }

    private static final TranslateConnection.Listener NO_LISTENER = new TranslateConnection.Listener() {
        @Override public void onReady(TranslateConnection connection) { }
        @Override public void onTranslatedAudio(TranslateConnection connection, short[] pcm, int sampleRate) { }
        @Override public void onGoAway(TranslateConnection connection, String timeLeft) { }
        @Override public void onClosed(TranslateConnection connection, int code, String reason, boolean remote) { }
    };

    @Override
    public BidiGenerateContentSetup getSetup() {
        BidiGenerateContentSetup setup = super.getSetup();
        if (transcripts) {
            setup.inputAudioTranscription = new JsonObject();
            setup.outputAudioTranscription = new JsonObject();
        }
        return setup;
    }

    @Override
    public void onOpen(ServerHandshake handshakedata) {
        LiveVoiceTranslate.LOGGER.debug("[WS] {} connected to Gemini ({})", label, getModel());
        super.onOpen(handshakedata);
    }

    @Override
    public void onSetupComplete() {
        LiveVoiceTranslate.LOGGER.info("[WS] {} setup complete ({}), ready for audio", label, getModel());
        listener.onReady(this);
    }

    @Override
    public void onGoAway(String timeLeft) {
        LiveVoiceTranslate.LOGGER.info("[WS] {} received goAway (timeLeft={})", label, timeLeft);
        listener.onGoAway(this, timeLeft);
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        LiveVoiceTranslate.LOGGER.info("[WS] {} closed (code={}, reason='{}', remote={})", label, code,
            reason == null ? "" : GeminiError.scrub(reason), remote);
        super.onClose(code, reason, remote);
        listener.onClosed(this, code, reason, remote);
    }

    /**
     * Closes at once: audio still queued for sending is dropped rather than flushed, so nothing more reaches Gemini
     * after a withdrawal even on a stalled connection.
     */
    @Override
    public void close() {
        if (isOpen()) closeConnection(1000, "");
        else super.close();
    }

    @Override
    public boolean isReady() {
        return isOpen() && isSetupComplete();
    }

    @Override
    public void sendAudio(short[] pcm16k) {
        addPromptAudio(pcm16k);
    }

    @Override
    public void addPromptAudio(short[] audio16k) {
        byte[] bytes = AudioResampler.shortsToLittleEndianBytes(audio16k);
        RealtimeInput input = new RealtimeInput();
        input.audio = new RealtimeInput.Blob("audio/pcm;rate=16000", bytes);
        send(ClientMessages.input(input));
    }

    @Override
    public void onTranslatedAudio(byte[] audio, int sampleRate) {
        listener.onTranslatedAudio(this, AudioResampler.littleEndianBytesToShorts(audio), sampleRate);
    }

    @Override
    public void onQuotaExceeded() {
        LiveVoiceTranslate.LOGGER.warn("[WS] {} quota exceeded", label);
    }

    @Override
    public void onError(Exception ex) {
        // Exception text only: no stack, URL or request data, so the key never reaches the log.
        LiveVoiceTranslate.LOGGER.warn("[WS] {} error: {}", label, GeminiError.scrub(String.valueOf(ex)));
        listener.onError(this, ex);
    }
}
