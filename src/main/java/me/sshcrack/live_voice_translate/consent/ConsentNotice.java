package me.sshcrack.live_voice_translate.consent;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The speaker consent notice and the protocol that carries consent from the server to listeners.
 * <p>
 * A player's voice is only ever sent to Gemini after that player personally accepted this notice on the server
 * (see {@link ConsentStore}). Changing what the notice says means raising {@link #VERSION}: consents given to an
 * older version stop counting until the player accepts the new one.
 */
public final class ConsentNotice {

    /** Wire format of the server-to-client consent list. Clients ignore any other protocol (fail closed). */
    public static final int PROTOCOL = 1;
    /** Version of the notice text below. */
    public static final int VERSION = 1;
    /** Root command; players run {@code /voicetranslate consent} to read the notice and decide. */
    public static final String COMMAND = "voicetranslate";
    /** Upper bound for the consent list a client accepts in one message. */
    public static final int MAX_IDS = 10_000;

    /** The notice a speaker reads before opting in. */
    public static final List<String> TEXT = Collections.unmodifiableList(Arrays.asList(
        "Live Voice Chat Translate: let other players translate your voice? (notice v" + VERSION + ")",
        "If you agree, players on this server who use Live Voice Chat Translate send your Simple Voice Chat audio to "
            + "Google's Gemini API, using their own API key, and hear a translation. Nobody else hears it.",
        "Google processes your voice under the terms of that player's API key. On Gemini's free tier, Google may use "
            + "the audio to improve its products. The mod itself stores no recordings.",
        "This applies on this server only, to your own voice only, until you withdraw. Nobody can agree for you.",
        "Withdraw any time with /" + COMMAND + " consent withdraw: translation of your voice stops right away. "
            + "Audio already sent can't be recalled.",
        "Without your consent your voice is never sent to Gemini by this mod."
    ));

    private ConsentNotice() {
    }

    public static String acceptCommand() {
        return "/" + COMMAND + " consent accept " + VERSION;
    }

    public static String declineCommand() {
        return "/" + COMMAND + " consent decline";
    }

    public static String withdrawCommand() {
        return "/" + COMMAND + " consent withdraw";
    }

    public static String noticeCommand() {
        return "/" + COMMAND + " consent";
    }
}
