package me.sshcrack.live_voice_translate;

import java.util.Locale;

/** A Gemini connection problem, turned into something a player can act on. Never contains the API key. */
public final class GeminiError {

    public enum Kind {
        INVALID_KEY("The API key was rejected. Check that you copied the whole key."),
        QUOTA("Your Gemini quota or rate limit is used up. Wait a bit or check your plan in Google AI Studio."),
        BAD_LANGUAGE("Gemini does not accept this target language. Pick another one."),
        MODEL_UNAVAILABLE("This translation model is not available for your key. Try the other model in Advanced settings."),
        NETWORK("Could not reach Google's Gemini servers. Check your internet connection."),
        TIMEOUT("Gemini did not answer in time. Check your connection and try again."),
        NO_KEY("No API key: add one in the settings, or play on a server that provides translation."),
        SERVER_KEY("The server's translation key isn't working right now. Try again later, or use your own key."),
        SERVER_LIMIT("You've reached this server's translation limit for now. Try again later, or use your own key."),
        OTHER("Gemini closed the connection unexpectedly.");

        public final String advice;

        Kind(String advice) {
            this.advice = advice;
        }
    }

    public final Kind kind;
    /** Server reason or exception type, for the details line. */
    public final String detail;

    public GeminiError(Kind kind, String detail) {
        this.kind = kind;
        this.detail = detail == null ? "" : scrub(detail);
    }

    /** Classifies a close of a connection that did not end normally. Returns null for a normal close. */
    public static GeminiError fromClose(int code, String reason, boolean remote) {
        String r = reason == null ? "" : reason;
        String lower = r.toLowerCase(Locale.ROOT);
        if (lower.contains("api key")) return new GeminiError(Kind.INVALID_KEY, r);
        if (lower.contains("quota") || lower.contains("rate limit") || lower.contains("resource_exhausted") || code == 1013)
            return new GeminiError(Kind.QUOTA, r);
        if (lower.contains("language")) return new GeminiError(Kind.BAD_LANGUAGE, r);
        if (lower.contains("not found") || lower.contains("not supported") || lower.contains("model"))
            return new GeminiError(Kind.MODEL_UNAVAILABLE, r);
        if (lower.contains("deadline")) return new GeminiError(Kind.TIMEOUT, r);
        if (code == 1000 || (!remote && code == 1006 && r.isEmpty())) return null;
        if (code == 1006 || code == -1 || code == 1002) return new GeminiError(Kind.NETWORK, r.isEmpty() ? "connection lost (" + code + ")" : r);
        return new GeminiError(Kind.OTHER, "code " + code + (r.isEmpty() ? "" : ": " + r));
    }

    public static GeminiError fromException(Exception e) {
        if (e instanceof me.sshcrack.live_voice_translate.serverkey.ServerKeyClient.TokenException) {
            return ((me.sshcrack.live_voice_translate.serverkey.ServerKeyClient.TokenException) e).error;
        }
        String type = e.getClass().getSimpleName();
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException
            || e instanceof java.net.NoRouteToHostException || e instanceof java.net.SocketException) {
            return new GeminiError(Kind.NETWORK, type);
        }
        if (e instanceof java.net.SocketTimeoutException) return new GeminiError(Kind.TIMEOUT, type);
        return new GeminiError(Kind.OTHER, type);
    }

    /** Defensive: strips anything that looks like a key or a URL query from server text. */
    static String scrub(String text) {
        return text.replaceAll("AIza[0-9A-Za-z_\\-]{10,}", "<key>").replaceAll("AQ\\.[0-9A-Za-z_.\\-]{10,}", "<key>")
            .replaceAll("(key|access_token)=[^&\\s]+", "$1=<key>");
    }

    public String message() {
        return kind.advice;
    }

    @Override
    public String toString() {
        return kind + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
}
