package me.sshcrack.live_voice_translate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Checks a key by opening one translate session and closing it right away. Only runs when the player
 * presses "Test"; sends no audio.
 */
public final class GeminiKeyCheck {

    /** Some setup problems (e.g. a bad language) are reported just after setup completes. */
    static final long SETTLE_MS = 1500;
    static final long TIMEOUT_MS = 15000;

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "live-voice-translate-key-check");
        t.setDaemon(true);
        return t;
    });

    /** Result: {@code error == null} means the key works. */
    public static final class Result {
        public final GeminiError error;
        public final long millis;

        Result(GeminiError error, long millis) {
            this.error = error;
            this.millis = millis;
        }

        public boolean ok() {
            return error == null;
        }
    }

    private GeminiKeyCheck() {
    }

    public static CompletableFuture<Result> check(String apiKey, String model, String targetLanguage) {
        CompletableFuture<Result> result = new CompletableFuture<>();
        long start = System.currentTimeMillis();
        if (apiKey == null || apiKey.trim().isEmpty()) {
            result.complete(new Result(new GeminiError(GeminiError.Kind.INVALID_KEY, "no key entered"), 0));
            return result;
        }
        final GeminiTranslateClientImpl[] holder = new GeminiTranslateClientImpl[1];
        TranslateConnection.Listener listener = new TranslateConnection.Listener() {
            @Override public void onReady(TranslateConnection c) {
                TIMER.schedule(() -> {
                    if (result.complete(new Result(null, System.currentTimeMillis() - start))) c.close();
                }, SETTLE_MS, TimeUnit.MILLISECONDS);
            }

            @Override public void onTranslatedAudio(TranslateConnection c, short[] pcm, int sampleRate) {
            }

            @Override public void onGoAway(TranslateConnection c, String timeLeft) {
            }

            @Override public void onClosed(TranslateConnection c, int code, String reason, boolean remote) {
                GeminiError error = GeminiError.fromClose(code, reason, remote);
                if (error == null) error = new GeminiError(GeminiError.Kind.OTHER, "closed before setup finished");
                result.complete(new Result(error, System.currentTimeMillis() - start));
            }

            @Override public void onError(TranslateConnection c, Exception e) {
                result.complete(new Result(GeminiError.fromException(e), System.currentTimeMillis() - start));
            }
        };
        holder[0] = new GeminiTranslateClientImpl("key check", apiKey.trim(), model, targetLanguage, false, listener);
        TIMER.schedule(() -> {
            if (result.complete(new Result(new GeminiError(GeminiError.Kind.TIMEOUT, "no answer within 15 s"), TIMEOUT_MS))) {
                holder[0].close();
            }
        }, TIMEOUT_MS, TimeUnit.MILLISECONDS);
        try {
            holder[0].connect();
        } catch (RuntimeException e) {
            result.complete(new Result(GeminiError.fromException(e), System.currentTimeMillis() - start));
        }
        return result;
    }
}
