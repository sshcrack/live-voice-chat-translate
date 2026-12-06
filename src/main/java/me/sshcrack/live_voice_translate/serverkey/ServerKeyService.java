package me.sshcrack.live_voice_translate.serverkey;

import me.sshcrack.gemini_live_lib.auth.EphemeralTokenOptions;
import me.sshcrack.gemini_live_lib.auth.EphemeralTokens;
import me.sshcrack.gemini_live_lib.gson.BidiGenerateContentSetup;
import me.sshcrack.live_voice_translate.GeminiTranslateClientImpl;
import me.sshcrack.live_voice_translate.Languages;
import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol.Status;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Server side of server-provided translation, without Minecraft types: checks a player's token request, applies the
 * per-player limit and mints a token with the server's key on a background thread.
 * <p>
 * Each token is good for one Live session, which must start within a minute, and is locked to exactly the translate
 * setup the player asked for (model, target language, echo): Gemini ignores any other setup sent with it, so a token
 * can't be used for anything but translating into that language.
 */
public final class ServerKeyService {

    private static final Pattern MODEL = Pattern.compile("models/gemini-[a-z0-9.\\-]*live-translate[a-z0-9.\\-]*");
    private static final long HOUR_MS = 3_600_000L;
    private static final long WARN_INTERVAL_MS = 60_000L;

    /** Mints a token for one translate session. */
    public interface Minter {
        String mint(String apiKey, String model, String targetLanguage, boolean echoTargetLanguage) throws Exception;
    }

    public static final class Response {
        public final Status status;
        /** Empty unless {@link Status#OK}. */
        public final String token;
        public final int retryAfterSeconds;

        Response(Status status, String token, int retryAfterSeconds) {
            this.status = status;
            this.token = token == null ? "" : token;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        static Response of(Status status) {
            return new Response(status, "", 0);
        }

        @Override
        public String toString() {
            // Never the token.
            return "Response[" + status + (retryAfterSeconds > 0 ? ", retry in " + retryAfterSeconds + " s" : "") + "]";
        }
    }

    private static final ServerKeyService INSTANCE = new ServerKeyService(ServerKeyService::mintLocked, defaultExecutor(),
        System::currentTimeMillis);

    private final Minter minter;
    private final Executor executor;
    private final LongSupplier clock;
    private final Map<UUID, ArrayDeque<Long>> issued = new HashMap<>();
    private volatile ServerKeyConfig config = ServerKeyConfig.none();
    private volatile long lastWarnAt = -WARN_INTERVAL_MS;
    private final java.util.concurrent.atomic.AtomicLong tokensIssued = new java.util.concurrent.atomic.AtomicLong();

    ServerKeyService(Minter minter, Executor executor, LongSupplier clock) {
        this.minter = minter;
        this.executor = executor;
        this.clock = clock;
    }

    public static ServerKeyService get() {
        return INSTANCE;
    }

    public void configure(ServerKeyConfig config) {
        this.config = config;
    }

    public ServerKeyConfig config() {
        return config;
    }

    /** Tokens handed out since the server started. */
    public long tokensIssued() {
        return tokensIssued.get();
    }

    /** Whether this server offers its key. */
    public boolean available() {
        return config.hasKey();
    }

    /**
     * Handles one token request. {@code done} is called exactly once, on the calling thread for refusals and on a
     * background thread after minting.
     *
     * @param verified whether the server verified this player's identity (online mode, not an offline LAN guest)
     */
    public void request(UUID player, boolean verified, String model, String targetLanguage, boolean echo,
                        Consumer<Response> done) {
        ServerKeyConfig c = config;
        if (!c.hasKey()) {
            done.accept(Response.of(Status.UNAVAILABLE));
            return;
        }
        String normalized = normalizeModel(model);
        if (!verified || normalized == null || targetLanguage == null || Languages.byCode(targetLanguage) == null) {
            done.accept(Response.of(Status.REFUSED));
            return;
        }
        int retryAfter = takeSlot(player, c.tokensPerPlayerPerHour);
        if (retryAfter > 0) {
            done.accept(new Response(Status.RATE_LIMITED, "", retryAfter));
            return;
        }
        try {
            executor.execute(() -> done.accept(mint(c, normalized, targetLanguage, echo)));
        } catch (RejectedExecutionException e) {
            done.accept(new Response(Status.RATE_LIMITED, "", 5));
        }
    }

    private Response mint(ServerKeyConfig c, String model, String language, boolean echo) {
        try {
            String token = minter.mint(c.apiKey, model, language, echo);
            if (token == null || token.isEmpty() || token.length() > ServerKeyProtocol.MAX_TOKEN_LENGTH) {
                warn("Gemini returned no usable token");
                return Response.of(Status.FAILED);
            }
            tokensIssued.incrementAndGet();
            return new Response(Status.OK, token, 0);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Response.of(Status.FAILED);
        } catch (Exception e) {
            warn(me.sshcrack.gemini_live_lib.auth.SecretRedactor.redact(String.valueOf(e.getMessage())));
            return Response.of(Status.FAILED);
        }
    }

    private void warn(String detail) {
        long now = clock.getAsLong();
        if (now - lastWarnAt < WARN_INTERVAL_MS) return;
        lastWarnAt = now;
        LiveVoiceTranslate.LOGGER.warn("[ServerKey] Could not get a translation token with the server's key: {}", detail);
    }

    /** Records one token for this player if under the limit; otherwise returns the seconds until the next is allowed. */
    synchronized int takeSlot(UUID player, int perHour) {
        long now = clock.getAsLong();
        ArrayDeque<Long> times = issued.computeIfAbsent(player, id -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() >= HOUR_MS) times.pollFirst();
        if (times.size() >= perHour) {
            return (int) Math.max(1, (times.peekFirst() + HOUR_MS - now + 999) / 1000);
        }
        times.addLast(now);
        return 0;
    }

    /** {@code models/...} name of a Live Translate model, or null for anything else. */
    static String normalizeModel(String model) {
        if (model == null || model.length() > ServerKeyProtocol.MAX_MODEL_LENGTH) return null;
        String name = model.startsWith("models/") ? model : "models/" + model;
        return MODEL.matcher(name).matches() ? name : null;
    }

    /** The real minter: one use, start within a minute, setup locked to the requested translation. */
    static String mintLocked(String apiKey, String model, String language, boolean echo) throws Exception {
        BidiGenerateContentSetup setup = GeminiTranslateClientImpl.translateSetup(model, language, echo);
        return EphemeralTokens.create(apiKey, new EphemeralTokenOptions()
            .uses(1)
            .newSessionExpireAfter(Duration.ofMinutes(1))
            // A Live connection ends with a goAway after about ten minutes; the client then asks for a new token.
            .expireAfter(Duration.ofMinutes(30))
            .lockSetup(setup)).getToken();
    }

    private static Executor defaultExecutor() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), r -> {
            Thread t = new Thread(r, "LiveVoiceTranslate-ServerKey");
            t.setDaemon(true);
            return t;
        });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
