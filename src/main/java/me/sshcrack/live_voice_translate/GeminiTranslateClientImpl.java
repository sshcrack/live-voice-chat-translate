package me.sshcrack.live_voice_translate;

import com.google.gson.JsonObject;
import me.sshcrack.gemini_live_lib.GeminiLiveTranslateClient;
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
        super(apiKey, model, targetLanguage, true, null);
        this.label = label;
        this.listener = listener;
        this.transcripts = transcripts;
    }

    public static TranslateConnection.Factory factory(String label, String apiKey, String model, String targetLanguage) {
        return listener -> new GeminiTranslateClientImpl(label, apiKey, model, targetLanguage, false, listener);
    }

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
        LiveVoiceTranslate.LOGGER.info("[WS] {} closed (code={}, reason='{}', remote={})", label, code, reason, remote);
        super.onClose(code, reason, remote);
        listener.onClosed(this, code, reason, remote);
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
        LiveVoiceTranslate.LOGGER.error("[WS] {} error", label, ex);
    }
}
