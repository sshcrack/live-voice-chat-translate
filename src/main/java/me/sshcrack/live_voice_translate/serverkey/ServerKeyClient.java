package me.sshcrack.live_voice_translate.serverkey;

import me.sshcrack.live_voice_translate.GeminiError;
import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol.Status;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Client side of server-provided translation: whether the current server offers its key, and token requests. Every
 * new connection starts without an offer until that server sends one.
 */
public final class ServerKeyClient {

    static final long TIMEOUT_MS = 20_000;

    /** Sends a request over the mod channel; false if this server has no channel for it. Set by the loader glue. */
    public interface Sender {
        boolean send(int protocol, int requestId, String model, String targetLanguage, boolean echoTargetLanguage);
    }

    /** A token request that didn't produce a token; carries what to tell the player. */
    public static final class TokenException extends java.io.IOException {
        public final GeminiError error;

        public TokenException(GeminiError error) {
            super(error.toString());
            this.error = error;
        }
    }

    public static volatile Sender sender = (protocol, id, model, language, echo) -> false;

    private static final ServerKeyClient INSTANCE = new ServerKeyClient();
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LiveVoiceTranslate-ServerKeyTimeout");
        t.setDaemon(true);
        return t;
    });

    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Map<Integer, CompletableFuture<String>> pending = new ConcurrentHashMap<>();
    private volatile boolean available;

    ServerKeyClient() {
    }

    public static ServerKeyClient get() {
        return INSTANCE;
    }

    /** Whether the server this client is connected to offers its key. */
    public boolean isAvailable() {
        return available;
    }

    public void onOffer(int protocol, boolean offered) {
        boolean now = protocol == ServerKeyProtocol.PROTOCOL && offered;
        if (now != available) {
            LiveVoiceTranslate.LOGGER.info("[ServerKey] This server {} translation with its own key",
                now ? "provides" : "no longer provides");
        }
        available = now;
    }

    /** Joining or leaving a server: no offer until the new server sends one; open requests fail. */
    public void reset() {
        available = false;
        for (Integer id : pending.keySet()) fail(id, new GeminiError(GeminiError.Kind.SERVER_KEY, "left the server"));
    }

    /** Asks the server for a token for one translate session. Completes exceptionally with a {@link TokenException}. */
    public CompletableFuture<String> requestToken(String model, String targetLanguage, boolean echoTargetLanguage) {
        CompletableFuture<String> result = new CompletableFuture<>();
        if (!available) {
            result.completeExceptionally(new TokenException(new GeminiError(GeminiError.Kind.SERVER_KEY, "not offered")));
            return result;
        }
        int id = nextId.getAndIncrement();
        pending.put(id, result);
        boolean sent;
        try {
            sent = sender.send(ServerKeyProtocol.PROTOCOL, id, model, targetLanguage, echoTargetLanguage);
        } catch (RuntimeException e) {
            sent = false;
        }
        if (!sent) {
            fail(id, new GeminiError(GeminiError.Kind.SERVER_KEY, "no channel"));
            return result;
        }
        TIMER.schedule(() -> fail(id, new GeminiError(GeminiError.Kind.TIMEOUT, "no token from the server")),
            TIMEOUT_MS, TimeUnit.MILLISECONDS);
        return result;
    }

    public void onResponse(int protocol, int requestId, int status, String token, int retryAfterSeconds) {
        CompletableFuture<String> future = pending.remove(requestId);
        if (future == null) return;
        Status s = protocol == ServerKeyProtocol.PROTOCOL ? Status.of(status) : Status.FAILED;
        if (s == Status.OK && token != null && !token.isEmpty()) {
            future.complete(token);
            return;
        }
        GeminiError error;
        switch (s) {
            case RATE_LIMITED:
                error = new GeminiError(GeminiError.Kind.SERVER_LIMIT, "retry in " + retryAfterSeconds + " s");
                break;
            case UNAVAILABLE:
                available = false;
                error = new GeminiError(GeminiError.Kind.SERVER_KEY, "no longer offered");
                break;
            case REFUSED:
                error = new GeminiError(GeminiError.Kind.SERVER_KEY, "refused (language, model or unverified account)");
                break;
            default:
                error = new GeminiError(GeminiError.Kind.SERVER_KEY, "the server couldn't get a token from Google");
        }
        future.completeExceptionally(new TokenException(error));
    }

    private void fail(int id, GeminiError error) {
        CompletableFuture<String> future = pending.remove(id);
        if (future != null) future.completeExceptionally(new TokenException(error));
    }
}
