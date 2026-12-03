package me.sshcrack.live_voice_translate.consent;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The speaker consent notice and the protocol that carries consent.
 * <p>
 * A player's voice is only ever sent to Gemini while that player is connected with this mod and has switched on
 * "My voice" in the mod's own setup or settings: their client tells the server over the mod's channel, the server
 * lists them for listeners for that connection only (see {@link ConsentSessions}). Commands can explain or revoke,
 * never grant. Changing what the notice says means raising {@link #VERSION}: a switch turned on for an older notice
 * stops counting until the player turns it on again.
 */
public final class ConsentNotice {

    /** Wire format of the consent messages. Anything else is rejected (fail closed). */
    public static final int PROTOCOL = 2;
    /** Version of the notice text below. */
    public static final int VERSION = 2;
    /** Root command: {@code /voicetranslate consent} explains, {@code ... withdraw} revokes. */
    public static final String COMMAND = "voicetranslate";
    /** Upper bound for the consent list a client accepts in one message. */
    public static final int MAX_IDS = 10_000;

    /** The notice a speaker reads before switching on "My voice". */
    public static final List<String> TEXT = Collections.unmodifiableList(Arrays.asList(
        "If you switch this on, other players on the same server who use Live Voice Chat Translate send your "
            + "Simple Voice Chat audio to Google's Gemini API with their own API key, and hear a translation.",
        "Google processes your voice under the terms of that player's key; on Gemini's free tier Google may use it "
            + "to improve its products. The mod stores no recordings.",
        "Only your own voice, only while you are connected with this mod and the switch is on. Nobody can switch "
            + "it on for you, and it never applies without the mod.",
        "Switch it off any time (My voice in the mod's settings, or /" + COMMAND + " consent withdraw): translation "
            + "of your voice stops right away. Audio already sent can't be recalled."
    ));

    private ConsentNotice() {
    }

    public static String withdrawCommand() {
        return "/" + COMMAND + " consent withdraw";
    }

    public static String noticeCommand() {
        return "/" + COMMAND + " consent";
    }
}
