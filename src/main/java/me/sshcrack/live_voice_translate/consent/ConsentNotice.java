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
    public static final int VERSION = 4;
    /** Root command: {@code /voicetranslate consent} explains, {@code ... withdraw} revokes. */
    public static final String COMMAND = "voicetranslate";
    /** Upper bound for the consent list a client accepts in one message. */
    public static final int MAX_IDS = 10_000;

    /** The notice a speaker reads before switching on "My voice". */
    public static final List<String> TEXT = Collections.unmodifiableList(Arrays.asList(
        "Players with this mod can then send your voice chat audio to Google Gemini, with their own API key or one "
            + "the server provides, to hear it translated. Google's terms apply (the free tier may use it to improve "
            + "Google's products). The mod records nothing.",
        "Only while you're connected with this mod and the switch is on. Turn it off any time and translation "
            + "stops at once; audio already sent can't be recalled."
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
