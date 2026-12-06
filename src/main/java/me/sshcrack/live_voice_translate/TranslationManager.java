package me.sshcrack.live_voice_translate;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.audiochannel.ClientAudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.ClientLocationalAudioChannel;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import me.sshcrack.live_voice_translate.consent.SpeakerConsent;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Client-side listen translation: other players' voice chat audio is translated into the player's language and
 * played back only for them, from the speaker's position, with the original voice turned down.
 * <p>
 * One Gemini session per speaker, at most {@link ModConfig#getMaxWebSockets()} at once; extra speakers wait,
 * nearest first. Sessions close after five seconds of silence. Translation only runs while
 * {@link ModConfig#isActive()}.
 * <p>
 * Speaker consent gate: a speaker's audio is only ever touched (buffered, resampled or sent) if the server says that
 * speaker personally opted in ({@link SpeakerConsent}). Everyone else, and everyone on servers without a valid
 * consent list, is played unchanged and never sent. When a speaker's consent goes away their session is closed at
 * once and its unsent and untranslated audio is dropped.
 */
public class TranslationManager {

    private static final TranslationManager INSTANCE = new TranslationManager();
    private static final int FRAME = 960;
    /** Max buffered translation per speaker (5 s); older audio is dropped so playback can't fall far behind. */
    private static final int MAX_PLAYBACK_FRAMES = 250;

    public enum State {
        /** Translation is switched off (or setup not finished). */
        OFF,
        /** Switched on, but not connected to a voice chat server. */
        NO_VOICE_CHAT,
        /** Connected, but the server has no valid speaker consent list: nobody is translated. */
        NO_CONSENT_SUPPORT,
        /** No own key, and this server doesn't provide one (or the player doesn't use servers' keys). */
        NO_KEY,
        /** Ready: waiting for someone to talk. */
        READY,
        /** At least one translation session is open. */
        TRANSLATING,
        /** The last session failed; see {@link Status#error}. */
        ERROR
    }

    /** Snapshot for the settings screen. */
    public static final class Status {
        public final State state;
        public final int activeSessions;
        public final int waitingSpeakers;
        public final GeminiError error;
        public final long errorAt;
        public final long translatedFrames;
        /** Why nobody can be translated, or SUPPORTED. */
        public final SpeakerConsent.Support consentSupport;
        /** Speakers on this server who opted in. */
        public final int consentingSpeakers;

        Status(State state, int activeSessions, int waitingSpeakers, GeminiError error, long errorAt, long translatedFrames,
               SpeakerConsent.Snapshot consent) {
            this.state = state;
            this.activeSessions = activeSessions;
            this.waitingSpeakers = waitingSpeakers;
            this.error = error;
            this.errorAt = errorAt;
            this.translatedFrames = translatedFrames;
            this.consentSupport = consent.support;
            this.consentingSpeakers = consent.allowed.size();
        }
    }

    private static final class Speaker {
        final UUID id;
        final PlayerTranslateSession session;
        ClientAudioChannel channel;
        double[] position;
        boolean queued;
        /** The listener's Simple Voice Chat volume for this player, applied to the translation too. */
        volatile float volume = 1f;
        short[] carry = new short[0];
        final java.util.ArrayDeque<short[]> frames = new java.util.ArrayDeque<>();

        Speaker(UUID id, PlayerTranslateSession session) {
            this.id = id;
            this.session = session;
        }
    }

    private final Object lock = new Object();
    /** Ids of our own playback channels, so translated audio is never translated again. */
    private final java.util.Set<UUID> ownChannels = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<UUID, Speaker> speakers = new HashMap<>();
    private final SpeakerConsent consent;
    /** Speakers already logged as not translated (no consent), so the log isn't flooded; reset on every change. */
    private final java.util.Set<UUID> loggedRefusals = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LiveVoiceTranslate-Playback");
        t.setDaemon(true);
        return t;
    });

    /** Creates a speaker's session (replaced in tests so nothing connects to Gemini). */
    interface SessionFactory {
        /** @param serverKey connect with tokens from the server instead of the player's own key */
        PlayerTranslateSession create(UUID speaker, Settings settings, boolean serverKey);
    }

    volatile SessionFactory sessionFactory = (speaker, s, serverKey) -> new PlayerTranslateSession(speaker, serverKey
        ? TokenTranslateConnection.factory("session " + speaker, s.model, s.targetLanguage, s.echo)
        : GeminiTranslateClientImpl.factory("session " + speaker, s.apiKey, s.model, s.targetLanguage, s.echo));
    /** Whether the current server offers its key (replaced in tests). */
    volatile java.util.function.BooleanSupplier serverKeyOffered = () -> ServerKeyClient.get().isAvailable();
    private volatile VoicechatClientApi api;
    private volatile boolean voiceChatConnected;
    private volatile Settings settings = Settings.off();
    private volatile GeminiError lastError;
    private volatile long lastErrorAt;
    private volatile long blockedUntil;
    private volatile long translatedFrames;

    /** Shows a short message to the player (set by the client UI; no-op until then). */
    public static volatile Consumer<String> notifier = message -> { };
    /** Called when voice chat connects (set by the client UI, used for the privacy reminder). */
    public static volatile Runnable voiceChatNotice = () -> { };

    /** Config values one generation of sessions uses. */
    static final class Settings {
        final boolean active;
        final String apiKey, model, targetLanguage;
        final boolean echo;
        final int maxSockets;
        final float originalVolume;
        final boolean useServerKey;

        Settings(boolean active, String apiKey, String model, String targetLanguage, boolean echo, int maxSockets,
                 float originalVolume, boolean useServerKey) {
            this.active = active;
            this.apiKey = apiKey;
            this.model = model;
            this.targetLanguage = targetLanguage;
            this.echo = echo;
            this.maxSockets = maxSockets;
            this.originalVolume = originalVolume;
            this.useServerKey = useServerKey;
        }

        static Settings off() {
            return new Settings(false, "", ModConfig.DEFAULT_MODEL, "en", true, 1, 1f, false);
        }
    }

    private TranslationManager() {
        this(SpeakerConsent.get());
    }

    TranslationManager(SpeakerConsent consent) {
        this.consent = consent;
        consent.addListener(snapshot -> onConsentChanged());
        scheduler.scheduleAtFixedRate(this::safePump, 20, 20, TimeUnit.MILLISECONDS);
        scheduler.scheduleAtFixedRate(this::safeIdleCheck, 1, 1, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(this::safeTailSilence, 100, 100, TimeUnit.MILLISECONDS);
    }

    public static TranslationManager get() {
        return INSTANCE;
    }

    /** Applies the current config: closes every session, clears errors and starts fresh. */
    public void reload(ModConfig config, String gameLanguage) {
        Settings next = new Settings(config.isActive(), config.getApiKey(), config.getModel(),
            config.getTargetLanguage(gameLanguage), config.isRepeatSameLanguage(), config.getMaxWebSockets(),
            config.getOriginalAudioVolume(), config.isUseServerKey());
        // Under the lock, so a voice frame that read the old settings can't start a session after the clear.
        synchronized (lock) {
            settings = next;
        }
        closeAll();
        lastError = null;
        blockedUntil = 0;
        LiveVoiceTranslate.LOGGER.info("Translation {} (model {}, target language {})",
            next.active ? "on" : "off", next.model, next.targetLanguage);
    }

    public void onVoiceChatConnected(VoicechatClientApi api) {
        this.api = api;
        this.voiceChatConnected = true;
        voiceChatNotice.run();
    }

    public void onVoiceChatDisconnected() {
        synchronized (lock) {
            this.voiceChatConnected = false;
            this.api = null;
        }
        closeAll();
    }

    /**
     * Handles one received voice chat frame. Returns the audio to play instead (the original turned down while
     * a translation is running) or null to leave it unchanged.
     */
    public short[] onIncomingAudio(ClientReceiveSoundEvent event) {
        Settings s = settings;
        if (!s.active) return null;
        UUID id = event.getId();
        if (ownChannels.contains(id)) return null; // our own translation playback
        // Only a player's own microphone counts: proximity voice comes from the player's entity with the same id,
        // group voice as static sound. Locational sounds and entity sounds from another id are plugin audio, which
        // must not be translated under a player's consent.
        if (event instanceof ClientReceiveSoundEvent.LocationalSound) return null;
        if (event instanceof ClientReceiveSoundEvent.EntitySound
            && !id.equals(((ClientReceiveSoundEvent.EntitySound) event).getEntityId())) return null;
        if (!consent.allows(id)) {
            // No verified opt-in by this speaker: never buffer or send their audio, and stop anything running.
            if (dropSpeaker(id) || loggedRefusals.add(id)) {
                LiveVoiceTranslate.LOGGER.info("[Consent] Not translating {}: no opt-in from this speaker on this server", id);
            }
            return null;
        }
        short[] raw = event.getRawAudio();
        if (raw == null || raw.length == 0) return null;
        if (System.currentTimeMillis() < blockedUntil) return null;
        float volume = PlayerVolume.get(id);
        if (volume <= 0f) {
            // Muted in Simple Voice Chat by this listener: not translated, and nothing is sent.
            dropSpeaker(id);
            return null;
        }

        Speaker speaker;
        synchronized (lock) {
            if (settings != s || !voiceChatConnected) return null; // settings changed or voice chat left meanwhile
            speaker = speakers.get(id);
            if (speaker == null) {
                if (!consent.allows(id)) return null; // consent changed since the check above
                speaker = startSpeaker(id, s, event);
                if (speaker == null) return null;
            }
            speaker.volume = volume;
            if (event instanceof ClientReceiveSoundEvent.EntitySound && speaker.channel instanceof ClientLocationalAudioChannel) {
                // Proximity voice: the translation follows the speaker.
                double[] pos = entityPosition(((ClientReceiveSoundEvent.EntitySound) event).getEntityId());
                VoicechatClientApi currentApi = api;
                if (pos != null && currentApi != null) {
                    speaker.position = pos;
                    ((ClientLocationalAudioChannel) speaker.channel).setLocation(currentApi.createPosition(pos[0], pos[1], pos[2]));
                }
            }
        }
        if (speaker.queued || !speaker.session.isConnected()) {
            speaker.session.touch();
            return null;
        }
        speaker.session.feedAudio(raw);
        return duck(raw, s.originalVolume);
    }

    /** Closes sessions of speakers whose consent is gone and drops their pending audio. */
    void onConsentChanged() {
        loggedRefusals.clear();
        List<UUID> ids;
        synchronized (lock) {
            ids = new ArrayList<>(speakers.keySet());
        }
        for (UUID id : ids) {
            if (!consent.allows(id) && dropSpeaker(id)) {
                LiveVoiceTranslate.LOGGER.info("[Consent] Stopped translating {}: consent withdrawn or no longer valid", id);
            }
        }
    }

    /** Removes a speaker: closes their session and clears unsent and unplayed audio. Returns whether one existed. */
    private boolean dropSpeaker(UUID id) {
        Speaker speaker;
        synchronized (lock) {
            speaker = speakers.remove(id);
            if (speaker == null) return false;
            speaker.frames.clear();
            speaker.carry = new short[0];
            if (speaker.channel != null) ownChannels.remove(speaker.channel.getId());
            promoteWaiting();
        }
        speaker.session.close();
        return true;
    }

    static short[] scale(short[] pcm, float volume) {
        if (volume == 1f) return pcm;
        short[] out = new short[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            out[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(pcm[i] * volume)));
        }
        return out;
    }

    static short[] duck(short[] raw, float volume) {
        if (volume >= 1f) return null;
        short[] out = new short[raw.length];
        for (int i = 0; i < raw.length; i++) out[i] = (short) (raw[i] * volume);
        return out;
    }

    private Speaker startSpeaker(UUID id, Settings s, ClientReceiveSoundEvent event) {
        VoicechatClientApi api = this.api;
        if (api == null) return null;
        // The server's key where offered (and allowed), otherwise the player's own.
        boolean serverKey = s.useServerKey && serverKeyOffered.getAsBoolean();
        if (!serverKey && s.apiKey.isEmpty()) {
            onSessionError(id, new GeminiError(GeminiError.Kind.NO_KEY, ""));
            return null;
        }
        if (!serverKey && !ModConfig.isPlausibleKey(s.apiKey)) {
            // Never open a socket with a malformed key: it could end up in error messages.
            onSessionError(id, new GeminiError(GeminiError.Kind.INVALID_KEY, "malformed key"));
            return null;
        }
        PlayerTranslateSession session = sessionFactory.create(id, s, serverKey);
        if (serverKey) LiveVoiceTranslate.LOGGER.info("[TM] Translating {} with the server's key", id);
        session.setErrorListener(error -> onSessionError(id, error));
        session.setConsentCheck(() -> consent.allows(id));
        Speaker speaker = new Speaker(id, session);
        speaker.channel = createChannel(api, event);
        ownChannels.add(speaker.channel.getId());
        speakers.put(id, speaker);
        if (connectedCount() < s.maxSockets) {
            session.connect();
        } else {
            speaker.queued = true;
            LiveVoiceTranslate.LOGGER.info("[TM] Speaker {} waits ({} translations already running)", id, s.maxSockets);
        }
        return speaker;
    }

    /** Plays the translation from where the speaker is, like their voice. */
    private static ClientAudioChannel createChannel(VoicechatClientApi api, ClientReceiveSoundEvent event) {
        UUID channelId = UUID.randomUUID();
        if (event instanceof ClientReceiveSoundEvent.EntitySound) {
            // Simple Voice Chat's client entity channels send their audio as if from a player whose id is the
            // channel id, so with our own channel id they would play nothing; a locational channel that follows the
            // speaker (updated with every frame) is used instead.
            ClientReceiveSoundEvent.EntitySound e = (ClientReceiveSoundEvent.EntitySound) event;
            double[] pos = entityPosition(e.getEntityId());
            if (pos != null) {
                ClientLocationalAudioChannel channel = api.createLocationalAudioChannel(channelId, api.createPosition(pos[0], pos[1], pos[2]));
                channel.setDistance(e.getDistance());
                return channel;
            }
        }
        return api.createStaticAudioChannel(channelId);
    }

    private static double[] entityPosition(UUID id) {
        Object found = findEntity(id);
        if (!(found instanceof net.minecraft.world.entity.Entity)) return null;
        net.minecraft.world.entity.Entity entity = (net.minecraft.world.entity.Entity) found;
        return new double[]{entity.getX(), entity.getEyeY(), entity.getZ()};
    }

    private static Object findEntity(UUID id) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level == null) return null;
        Object player = mc.level.getPlayerByUUID(id);
        if (player != null) return player;
        for (net.minecraft.world.entity.Entity entity : mc.level.entitiesForRendering()) {
            if (id.equals(entity.getUUID())) return entity;
        }
        return null;
    }

    private void onSessionError(UUID speaker, GeminiError error) {
        long now = System.currentTimeMillis();
        boolean fresh = lastError == null || lastError.kind != error.kind || now - lastErrorAt > 60_000;
        lastError = error;
        lastErrorAt = now;
        switch (error.kind) {
            case INVALID_KEY:
            case BAD_LANGUAGE:
            case MODEL_UNAVAILABLE:
                blockedUntil = Long.MAX_VALUE; // until the settings change
                break;
            case QUOTA:
            case SERVER_LIMIT:
                blockedUntil = now + 60_000;
                break;
            default:
                blockedUntil = now + 10_000;
        }
        LiveVoiceTranslate.LOGGER.warn("[TM] Translation for {} failed: {}", speaker, error);
        if (fresh) {
            notifier.accept(blockedUntil == Long.MAX_VALUE
                ? error.message() + " Translation is paused; fix it in Mods > Live Voice Chat Translate > Config."
                : error.message());
        }
    }

    private int connectedCount() {
        int n = 0;
        for (Speaker s : speakers.values()) if (!s.queued) n++;
        return n;
    }

    private void safePump() {
        try {
            pump();
        } catch (Throwable t) {
            LiveVoiceTranslate.LOGGER.warn("[TM] Playback error: {}", t.toString());
        }
    }

    /** Every 20 ms: moves translated audio into 960-sample frames and plays one per speaker. */
    private void pump() {
        List<Speaker> snapshot;
        synchronized (lock) {
            if (speakers.isEmpty()) return;
            snapshot = new ArrayList<>(speakers.values());
        }
        for (Speaker speaker : snapshot) {
            short[] chunk;
            while ((chunk = speaker.session.pollTranslatedFrame()) != null) {
                short[] joined = Arrays.copyOf(speaker.carry, speaker.carry.length + chunk.length);
                System.arraycopy(chunk, 0, joined, speaker.carry.length, chunk.length);
                int off = 0;
                for (; off + FRAME <= joined.length; off += FRAME) {
                    if (speaker.frames.size() >= MAX_PLAYBACK_FRAMES) speaker.frames.pollFirst();
                    speaker.frames.addLast(Arrays.copyOfRange(joined, off, off + FRAME));
                }
                speaker.carry = Arrays.copyOfRange(joined, off, joined.length);
            }
            short[] frame = speaker.frames.pollFirst();
            // Checked right before playing: a speaker removed meanwhile (e.g. consent withdrawn) plays nothing more.
            if (frame != null && speaker.channel != null && !speaker.session.isDead()) {
                speaker.channel.play(scale(frame, speaker.volume));
                translatedFrames++;
            }
        }
    }

    /** Lets each translation finish after its speaker stops talking, see {@link PlayerTranslateSession#feedTailSilence()}. */
    private void safeTailSilence() {
        try {
            List<PlayerTranslateSession> sessions = new ArrayList<>();
            synchronized (lock) {
                for (Speaker speaker : speakers.values()) if (!speaker.queued) sessions.add(speaker.session);
            }
            for (PlayerTranslateSession session : sessions) session.feedTailSilence();
        } catch (Throwable t) {
            LiveVoiceTranslate.LOGGER.warn("[TM] Tail silence error: {}", t.toString());
        }
    }

    private void safeIdleCheck() {
        try {
            idleCheck();
        } catch (Throwable t) {
            LiveVoiceTranslate.LOGGER.warn("[TM] Idle check error: {}", t.toString());
        }
    }

    private void idleCheck() {
        List<PlayerTranslateSession> toClose = new ArrayList<>();
        synchronized (lock) {
            Iterator<Speaker> it = speakers.values().iterator();
            while (it.hasNext()) {
                Speaker speaker = it.next();
                boolean drained = speaker.frames.isEmpty();
                if (speaker.session.canClose(drained) || speaker.session.isDead()) {
                    toClose.add(speaker.session);
                    it.remove();
                }
            }
            if (!toClose.isEmpty()) promoteWaiting();
        }
        for (PlayerTranslateSession session : toClose) {
            LiveVoiceTranslate.LOGGER.info("[TM] Speaker {} went quiet, closing their translation", session.getPlayerId());
            session.close();
        }
    }

    /** Starts waiting speakers in free slots, nearest to the player first. */
    private void promoteWaiting() {
        Settings s = settings;
        List<Speaker> waiting = new ArrayList<>();
        for (Speaker speaker : speakers.values()) if (speaker.queued) waiting.add(speaker);
        if (waiting.isEmpty()) return;
        double[] me = playerPosition();
        waiting.sort(Comparator.comparingDouble(w -> distanceSq(w.position, me)));
        for (Speaker speaker : waiting) {
            if (connectedCount() >= s.maxSockets) break;
            speaker.queued = false;
            speaker.session.connect();
        }
    }

    private static double[] playerPosition() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null) return null;
        return new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()};
    }

    static double distanceSq(double[] a, double[] b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return dx * dx + dy * dy + dz * dz;
    }

    private void closeAll() {
        List<PlayerTranslateSession> toClose = new ArrayList<>();
        synchronized (lock) {
            for (Speaker speaker : speakers.values()) toClose.add(speaker.session);
            speakers.clear();
        }
        for (PlayerTranslateSession session : toClose) session.close();
    }

    public Status status() {
        Settings s = settings;
        SpeakerConsent.Snapshot consentSnapshot = consent.snapshot();
        int active = 0, waiting = 0;
        synchronized (lock) {
            for (Speaker speaker : speakers.values()) {
                if (speaker.queued) waiting++;
                else active++;
            }
        }
        State state;
        if (!s.active) state = State.OFF;
        else if (lastError != null && System.currentTimeMillis() < blockedUntil) state = State.ERROR;
        else if (!voiceChatConnected) state = State.NO_VOICE_CHAT;
        else if (consentSnapshot.support != SpeakerConsent.Support.SUPPORTED) state = State.NO_CONSENT_SUPPORT;
        else if (!hasKey(s)) state = State.NO_KEY;
        else if (active > 0) state = State.TRANSLATING;
        else state = State.READY;
        return new Status(state, active, waiting, lastError, lastErrorAt, translatedFrames, consentSnapshot);
    }

    public boolean isVoiceChatConnected() {
        return voiceChatConnected;
    }

    /** Whether this speaker's voice would be translated for this player right now (translation on and consent). */
    public boolean wouldTranslate(UUID speaker) {
        Settings s = settings;
        return s.active && voiceChatConnected && hasKey(s) && consent.allows(speaker);
    }

    /** Whether the current server's key is used for new translations (offered, and allowed by the player). */
    public boolean isUsingServerKey() {
        Settings s = settings;
        return s.active && s.useServerKey && serverKeyOffered.getAsBoolean();
    }

    private boolean hasKey(Settings s) {
        return (s.useServerKey && serverKeyOffered.getAsBoolean()) || !s.apiKey.isEmpty();
    }

    /** Whether a translation of this speaker is running now (connected, not waiting for a slot). */
    public boolean isTranslating(UUID speaker) {
        synchronized (lock) {
            Speaker s = speakers.get(speaker);
            return s != null && !s.queued && s.session.isConnected();
        }
    }

    public void shutdown() {
        closeAll();
        scheduler.shutdownNow();
    }
}
