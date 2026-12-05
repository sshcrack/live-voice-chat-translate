package me.sshcrack.live_voice_translate.consent;

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.ModConfig;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Client-side: the player's own "My voice" switch, reported to the server over the mod's channel. Sent once per
 * connection when the server's first consent list arrives (so only to servers running the mod) and again whenever
 * the player changes it. The server only counts it for this connection.
 */
public final class MyVoice {

    /** Sends a state report to the server; returns false if the server has no compatible mod channel. */
    public interface Sender {
        boolean send(int protocol, int noticeVersion, boolean on);
    }

    public static volatile Sender sender = (protocol, notice, on) -> false;
    public static volatile Supplier<ModConfig> config = ModConfig::get;
    /** Shows a short message to the player (set by the client UI). */
    public static volatile Consumer<String> notifier = message -> { };
    /** The local player's id while connected, or null (set by the client UI). */
    public static volatile Supplier<UUID> self = () -> null;
    private static volatile boolean reportedThisConnection;

    private MyVoice() {
    }

    /** New or closed connection: report again once the next server sends its list. */
    public static void onConnectionReset() {
        reportedThisConnection = false;
    }

    /** A consent list arrived: the server runs the mod. Reports the switch the first time per connection. */
    public static void onServerList() {
        if (reportedThisConnection) return;
        reportedThisConnection = true;
        report();
    }

    /** Sends the current switch state (after the player changed it). */
    public static boolean report() {
        boolean on = config.get().isSharingMyVoice();
        // Switching off takes effect here at once (e.g. in single player, where this client also listens), before
        // the server's new list arrives.
        if (!on) SpeakerConsent.get().revokeLocally(self.get());
        boolean sent;
        try {
            sent = sender.send(protocol(), ConsentNotice.VERSION, on);
        } catch (RuntimeException e) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Could not report My voice: {}", e.toString());
            sent = false;
        }
        if (sent) LiveVoiceTranslate.LOGGER.info("[Consent] Told the server: my voice may {}be translated", on ? "" : "not ");
        return sent;
    }

    /** The server revoked (e.g. /voicetranslate consent withdraw): switch it off here too. */
    public static void onServerRevoked() {
        ModConfig c = config.get();
        if (!c.isSharingMyVoice()) {
            report();
            return;
        }
        c.setSharingMyVoice(false);
        try {
            c.save();
        } catch (IOException e) {
            LiveVoiceTranslate.LOGGER.error("[Consent] Could not save My voice = off: {}", e.toString());
        }
        SpeakerConsent.get().revokeLocally(self.get());
        // Confirm "off" to the server, so it ends up off even if the switch was turned on again meanwhile.
        report();
        LiveVoiceTranslate.LOGGER.info("[Consent] My voice switched off (withdrawn on the server)");
        notifier.accept("My voice is now off: other players no longer translate your voice.");
    }

    /** Protocol this client speaks; only a devtools test build can change it, to check that servers reject mismatches. */
    static int protocol() {
        int override = me.sshcrack.live_voice_translate.devtools.DevFlags.CONSENT_PROTOCOL_OVERRIDE;
        return override >= 0 ? override : ConsentNotice.PROTOCOL;
    }
}
