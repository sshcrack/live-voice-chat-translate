package me.sshcrack.live_voice_translate;

import me.sshcrack.gemini_live_lib.auth.GeminiCredential;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * A translate connection that uses the server's key: {@link #connect()} first asks the server for a single-use token
 * locked to this translation, then opens the Live session with it. To its owner it looks like any other connection.
 */
final class TokenTranslateConnection implements TranslateConnection {

    private final String label, model, targetLanguage;
    private final boolean echo;
    private final Listener listener;
    private final Supplier<CompletableFuture<String>> tokens;
    private final Sockets sockets;
    private TranslateConnection socket;
    private boolean closed;

    /** Creates the Live session once the token is there; {@code relay} reports as this connection. */
    interface Sockets {
        TranslateConnection create(String token, Listener relay);
    }

    /**
     * @param tokens  asks for a token (the server, or a test double)
     * @param sockets creates the session with the token
     */
    TokenTranslateConnection(String label, String model, String targetLanguage, boolean echo, Listener listener,
                             Supplier<CompletableFuture<String>> tokens, Sockets sockets) {
        this.label = label;
        this.model = model;
        this.targetLanguage = targetLanguage;
        this.echo = echo;
        this.listener = listener;
        this.tokens = tokens;
        this.sockets = sockets;
    }

    /** Connections that each get a token from the current server. */
    static Factory factory(String label, String model, String targetLanguage, boolean echo) {
        return listener -> new TokenTranslateConnection(label, model, targetLanguage, echo, listener,
            () -> ServerKeyClient.get().requestToken(model, targetLanguage, echo),
            (token, relay) -> new GeminiTranslateClientImpl(label, GeminiCredential.ephemeralToken(token), model,
                targetLanguage, echo, false, relay));
    }

    @Override
    public void connect() {
        CompletableFuture<String> request;
        try {
            request = tokens.get();
        } catch (RuntimeException e) {
            fail(e);
            return;
        }
        request.whenComplete((value, error) -> {
            if (error != null) {
                fail(error instanceof CompletionException && error.getCause() != null ? error.getCause() : error);
            } else {
                open(value);
            }
        });
    }

    private void open(String value) {
        TranslateConnection created;
        synchronized (this) {
            if (closed) return;
            try {
                created = sockets.create(value, relay());
            } catch (RuntimeException e) {
                created = null;
            }
            socket = created;
        }
        if (created == null) {
            fail(new IllegalStateException("could not create the session"));
            return;
        }
        try {
            created.connect();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void fail(Throwable error) {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        LiveVoiceTranslate.LOGGER.info("[WS] {}: no token from the server ({})", label, GeminiError.scrub(String.valueOf(error.getMessage())));
        Exception e = error instanceof Exception ? (Exception) error : new RuntimeException(error);
        listener.onError(this, e);
        listener.onClosed(this, 1000, "", false);
    }

    /** Reports the session's events as this connection, so the owner sees one connection throughout. */
    private Listener relay() {
        TokenTranslateConnection outer = this;
        return new Listener() {
            @Override public void onReady(TranslateConnection c) { listener.onReady(outer); }
            @Override public void onTranslatedAudio(TranslateConnection c, short[] pcm, int sampleRate) {
                listener.onTranslatedAudio(outer, pcm, sampleRate);
            }
            @Override public void onGoAway(TranslateConnection c, String timeLeft) { listener.onGoAway(outer, timeLeft); }
            @Override public void onClosed(TranslateConnection c, int code, String reason, boolean remote) {
                listener.onClosed(outer, code, reason, remote);
            }
            @Override public void onError(TranslateConnection c, Exception error) { listener.onError(outer, error); }
        };
    }

    @Override
    public boolean isReady() {
        TranslateConnection s;
        synchronized (this) {
            s = socket;
        }
        return s != null && s.isReady();
    }

    @Override
    public void sendAudio(short[] pcm16k) {
        TranslateConnection s;
        synchronized (this) {
            s = socket;
        }
        if (s != null) s.sendAudio(pcm16k);
    }

    @Override
    public void close() {
        TranslateConnection s;
        synchronized (this) {
            closed = true;
            s = socket;
        }
        if (s != null) s.close();
    }

    @Override
    public String toString() {
        return "TokenTranslateConnection[" + label + ", " + model + " -> " + targetLanguage + "]";
    }
}
