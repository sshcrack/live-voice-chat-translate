package me.sshcrack.live_voice_translate.serverkey;

/**
 * Wire format of server-provided translation. A server that holds a Gemini API key offers it to mod clients; a client
 * then asks for one short-lived, single-use token per translation connection. The key itself never leaves the server.
 * <pre>
 *   offer    (server -> client): protocol, available
 *   request  (client -> server): protocol, requestId, model, targetLanguage, echoTargetLanguage
 *   response (server -> client): protocol, requestId, status, token (empty unless OK), retryAfterSeconds
 * </pre>
 * Messages with another protocol are ignored (fail closed: no server key).
 */
public final class ServerKeyProtocol {

    public static final int PROTOCOL = 1;
    public static final int MAX_MODEL_LENGTH = 100;
    public static final int MAX_LANGUAGE_LENGTH = 20;
    public static final int MAX_TOKEN_LENGTH = 1024;

    /** Result of a token request. */
    public enum Status {
        OK,
        /** The server has no key (any more). */
        UNAVAILABLE,
        /** This player asked for too many tokens; see retryAfterSeconds. */
        RATE_LIMITED,
        /** Unsupported model or language, or not allowed for this player (unverified identity). */
        REFUSED,
        /** Google didn't hand out a token (bad key, quota, network). */
        FAILED;

        public static Status of(int ordinal) {
            Status[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : FAILED;
        }
    }

    private ServerKeyProtocol() {
    }
}
