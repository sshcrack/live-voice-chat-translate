package me.sshcrack.live_voice_translate;

import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.audiochannel.ClientAudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.ClientEntityAudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.ClientLocationalAudioChannel;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;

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

        Status(State state, int activeSessions, int waitingSpeakers, GeminiError error, long errorAt, long translatedFrames) {
            this.state = state;
            this.activeSessions = activeSessions;
            this.waitingSpeakers = waitingSpeakers;
            this.error = error;
            this.errorAt = errorAt;
            this.translatedFrames = translatedFrames;
        }
    }

    private static final class Speaker {
        final UUID id;
        final PlayerTranslateSession session;
        ClientAudioChannel channel;
        double[] position;
        boolean queued;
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
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LiveVoiceTranslate-Playback");
        t.setDaemon(true);
        return t;
    });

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

        Settings(boolean active, String apiKey, String model, String targetLanguage, boolean echo, int maxSockets, float originalVolume) {
            this.active = active;
            this.apiKey = apiKey;
            this.model = model;
            this.targetLanguage = targetLanguage;
            this.echo = echo;
            this.maxSockets = maxSockets;
            this.originalVolume = originalVolume;
        }

        static Settings off() {
            return new Settings(false, "", ModConfig.DEFAULT_MODEL, "en", true, 1, 1f);
        }
    }

    private TranslationManager() {
        scheduler.scheduleAtFixedRate(this::safePump, 20, 20, TimeUnit.MILLISECONDS);
        scheduler.scheduleAtFixedRate(this::safeIdleCheck, 1, 1, TimeUnit.SECONDS);
    }

    public static TranslationManager get() {
        return INSTANCE;
    }

    /** Applies the current config: closes every session, clears errors and starts fresh. */
    public void reload(ModConfig config, String gameLanguage) {
        Settings next = new Settings(config.isActive(), config.getApiKey(), config.getModel(),
            config.getTargetLanguage(gameLanguage), config.isRepeatSameLanguage(), config.getMaxWebSockets(),
            config.getOriginalAudioVolume());
        closeAll();
        settings = next;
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
        this.voiceChatConnected = false;
        closeAll();
        this.api = null;
    }

    /**
     * Handles one received voice chat frame. Returns the audio to play instead (the original turned down while
     * a translation is running) or null to leave it unchanged.
     */
    public short[] onIncomingAudio(ClientReceiveSoundEvent event) {
        Settings s = settings;
        if (!s.active) return null;
        short[] raw = event.getRawAudio();
        if (raw == null || raw.length == 0) return null;
        if (System.currentTimeMillis() < blockedUntil) return null;

        UUID id = event.getId();
        if (ownChannels.contains(id)) return null;
        Speaker speaker;
        synchronized (lock) {
            speaker = speakers.get(id);
            if (speaker == null) {
                speaker = startSpeaker(id, s, event);
                if (speaker == null) return null;
            }
            if (event instanceof ClientReceiveSoundEvent.LocationalSound) {
                Position p = ((ClientReceiveSoundEvent.LocationalSound) event).getPosition();
                speaker.position = new double[]{p.getX(), p.getY(), p.getZ()};
                if (speaker.channel instanceof ClientLocationalAudioChannel) {
                    ((ClientLocationalAudioChannel) speaker.channel).setLocation(p);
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

    static short[] duck(short[] raw, float volume) {
        if (volume >= 1f) return null;
        short[] out = new short[raw.length];
        for (int i = 0; i < raw.length; i++) out[i] = (short) (raw[i] * volume);
        return out;
    }

    private Speaker startSpeaker(UUID id, Settings s, ClientReceiveSoundEvent event) {
        VoicechatClientApi api = this.api;
        if (api == null) return null;
        PlayerTranslateSession session = new PlayerTranslateSession(id, s.apiKey, s.model, s.targetLanguage, s.echo);
        session.setErrorListener(error -> onSessionError(id, error));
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
            ClientReceiveSoundEvent.EntitySound e = (ClientReceiveSoundEvent.EntitySound) event;
            Object entity = findEntity(e.getEntityId());
            if (entity != null) {
                ClientEntityAudioChannel channel = api.createEntityAudioChannel(channelId, api.fromEntity(entity));
                channel.setDistance(e.getDistance());
                return channel;
            }
        } else if (event instanceof ClientReceiveSoundEvent.LocationalSound) {
            ClientReceiveSoundEvent.LocationalSound e = (ClientReceiveSoundEvent.LocationalSound) event;
            ClientLocationalAudioChannel channel = api.createLocationalAudioChannel(channelId, e.getPosition());
            channel.setDistance(e.getDistance());
            return channel;
        }
        return api.createStaticAudioChannel(channelId);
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
            if (frame != null && speaker.channel != null) {
                speaker.channel.play(frame);
                translatedFrames++;
            }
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
        else if (active > 0) state = State.TRANSLATING;
        else state = State.READY;
        return new Status(state, active, waiting, lastError, lastErrorAt, translatedFrames);
    }

    public boolean isVoiceChatConnected() {
        return voiceChatConnected;
    }

    public void shutdown() {
        closeAll();
        scheduler.shutdownNow();
    }
}
