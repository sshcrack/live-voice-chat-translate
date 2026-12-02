package me.sshcrack.live_voice_translate;

/**
 * One Live API connection carrying a translate session. {@link PlayerTranslateSession} owns one or two of
 * these at a time (two while handing over after a goAway); the seam keeps that logic testable without a socket.
 */
public interface TranslateConnection {

    /** Starts connecting; returns immediately. */
    void connect();

    /** True once the socket is open and the server acknowledged the setup. */
    boolean isReady();

    /** Sends 16 kHz mono PCM. Only call while {@link #isReady()}. */
    void sendAudio(short[] pcm16k);

    void close();

    /** Callbacks from a connection to its owner. Called on socket threads. */
    interface Listener {
        void onReady(TranslateConnection connection);

        void onTranslatedAudio(TranslateConnection connection, short[] pcm, int sampleRate);

        /** The server will close this connection soon. */
        void onGoAway(TranslateConnection connection, String timeLeft);

        void onClosed(TranslateConnection connection, int code, String reason, boolean remote);

        /** A socket-level error; a close usually follows. */
        default void onError(TranslateConnection connection, Exception error) {
        }
    }

    interface Factory {
        TranslateConnection create(Listener listener);
    }
}
