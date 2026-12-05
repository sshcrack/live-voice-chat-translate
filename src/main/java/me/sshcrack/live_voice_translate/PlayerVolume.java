package me.sshcrack.live_voice_translate;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Function;

/**
 * The listener's own per-player volume from Simple Voice Chat (its "adjust volume" screen), so a player turned down
 * or muted there is turned down or muted in translation too. Simple Voice Chat's API doesn't expose it, so it is read
 * from its client config by reflection; if that ever fails, every player counts as full volume.
 */
final class PlayerVolume {

    /** Replaced in tests. */
    static volatile Function<UUID, Float> lookup = PlayerVolume::fromVoiceChat;
    private static volatile java.lang.reflect.Field configField;
    private static volatile Method getVolume;
    private static volatile boolean failed;

    private PlayerVolume() {
    }

    /** 0 = muted, 1 = normal; Simple Voice Chat allows up to 4 (400 %). */
    static float get(UUID player) {
        Float v = lookup.apply(player);
        return v == null || v.isNaN() ? 1f : Math.max(0f, Math.min(4f, v));
    }

    private static Float fromVoiceChat(UUID player) {
        if (failed) return 1f;
        try {
            if (configField == null) {
                configField = Class.forName("de.maxhenkel.voicechat.VoicechatClient").getField("PLAYER_VOLUME_CONFIG");
            }
            Object config = configField.get(null); // re-read: Simple Voice Chat may replace it
            if (config == null) return 1f; // not loaded yet
            if (getVolume == null) getVolume = config.getClass().getMethod("getVolume", Object.class);
            return ((Number) getVolume.invoke(config, player)).floatValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            LiveVoiceTranslate.LOGGER.warn("[TM] Can't read Simple Voice Chat's per-player volumes ({}); translations play "
                + "at normal volume", e.toString());
            return 1f;
        }
    }
}
