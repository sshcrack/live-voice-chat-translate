package me.sshcrack.live_voice_translate;

import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class TokenTranslateConnectionTest {

    private final CompletableFuture<String> token = new CompletableFuture<>();
    private final List<String> tokensUsed = new ArrayList<>();
    private final List<PlayerTranslateSessionTest.FakeConnection> sockets = new ArrayList<>();
    private final List<String> events = new ArrayList<>();
    private TranslateConnection outer;

    private final TranslateConnection.Listener owner = new TranslateConnection.Listener() {
        @Override public void onReady(TranslateConnection c) { events.add("ready:" + (c == outer)); }
        @Override public void onTranslatedAudio(TranslateConnection c, short[] pcm, int rate) { events.add("audio:" + (c == outer)); }
        @Override public void onGoAway(TranslateConnection c, String timeLeft) { events.add("goAway:" + (c == outer)); }
        @Override public void onClosed(TranslateConnection c, int code, String reason, boolean remote) { events.add("closed:" + (c == outer)); }
        @Override public void onError(TranslateConnection c, Exception e) { events.add("error:" + GeminiError.fromException(e).kind); }
    };

    private TokenTranslateConnection create() {
        TokenTranslateConnection c = new TokenTranslateConnection("test", "models/gemini-4-live-translate", "de", true, owner,
            () -> token, (t, relay) -> {
                tokensUsed.add(t);
                PlayerTranslateSessionTest.FakeConnection socket = new PlayerTranslateSessionTest.FakeConnection(relay);
                sockets.add(socket);
                return socket;
            });
        outer = c;
        return c;
    }

    @Test
    void opensWithTheTokenAndReportsAsItself() {
        TokenTranslateConnection c = create();
        c.connect();
        assertTrue(sockets.isEmpty(), "nothing opens before the token");
        assertFalse(c.isReady());
        token.complete("auth_tokens/abc");
        assertEquals(List.of("auth_tokens/abc"), tokensUsed);
        assertTrue(sockets.get(0).connected);
        sockets.get(0).becomeReady();
        assertTrue(c.isReady());
        c.sendAudio(new short[1600]);
        assertEquals(1, sockets.get(0).sent.size());
        sockets.get(0).listener.onGoAway(sockets.get(0), "10s");
        assertEquals(List.of("ready:true", "goAway:true"), events);
        c.close();
        assertTrue(sockets.get(0).closed);
    }

    @Test
    void noTokenFailsTheConnection() {
        TokenTranslateConnection c = create();
        c.connect();
        token.completeExceptionally(new ServerKeyClient.TokenException(new GeminiError(GeminiError.Kind.SERVER_LIMIT, "")));
        assertEquals(List.of("error:SERVER_LIMIT", "closed:true"), events);
        assertTrue(sockets.isEmpty());
    }

    @Test
    void closedBeforeTheTokenOpensNothing() {
        TokenTranslateConnection c = create();
        c.connect();
        c.close();
        token.complete("auth_tokens/abc");
        assertTrue(sockets.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void sessionFailsCleanlyWithoutAToken() {
        List<GeminiError> errors = new ArrayList<>();
        PlayerTranslateSession session = new PlayerTranslateSession(java.util.UUID.randomUUID(), listener ->
            new TokenTranslateConnection("t", "models/gemini-4-live-translate", "de", true, listener,
                () -> token, (t, relay) -> new PlayerTranslateSessionTest.FakeConnection(relay)));
        session.setErrorListener(errors::add);
        session.connect();
        token.completeExceptionally(new ServerKeyClient.TokenException(new GeminiError(GeminiError.Kind.SERVER_KEY, "")));
        assertTrue(session.isDead());
        assertEquals(GeminiError.Kind.SERVER_KEY, errors.get(0).kind);
    }
}
