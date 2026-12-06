package me.sshcrack.live_voice_translate.serverkey;

import me.sshcrack.live_voice_translate.GeminiError;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class ServerKeyClientTest {

    private final ServerKeyClient client = new ServerKeyClient();
    private final List<Integer> sentIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        ServerKeyClient.sender = (protocol, id, model, language, echo) -> false;
    }

    private void connected() {
        ServerKeyClient.sender = (protocol, id, model, language, echo) -> {
            sentIds.add(id);
            return true;
        };
        client.onOffer(ServerKeyProtocol.PROTOCOL, true);
    }

    private static GeminiError.Kind failure(CompletableFuture<String> future) {
        ExecutionException e = assertThrows(ExecutionException.class, future::get);
        return ((ServerKeyClient.TokenException) e.getCause()).error.kind;
    }

    @Test
    void noOfferNoRequest() {
        assertFalse(client.isAvailable());
        assertEquals(GeminiError.Kind.SERVER_KEY, failure(client.requestToken("m", "de", true)));
        client.onOffer(ServerKeyProtocol.PROTOCOL + 1, true);
        assertFalse(client.isAvailable(), "other protocols are ignored");
    }

    @Test
    void tokenArrives() throws Exception {
        connected();
        CompletableFuture<String> future = client.requestToken("models/gemini-4-live-translate", "de", true);
        assertEquals(1, sentIds.size());
        client.onResponse(ServerKeyProtocol.PROTOCOL, sentIds.get(0), Status.OK.ordinal(), "auth_tokens/x", 0);
        assertEquals("auth_tokens/x", future.get());
        // A late duplicate changes nothing.
        client.onResponse(ServerKeyProtocol.PROTOCOL, sentIds.get(0), Status.FAILED.ordinal(), "", 0);
    }

    @Test
    void refusalsBecomePlayerMessages() {
        connected();
        CompletableFuture<String> limited = client.requestToken("m", "de", true);
        client.onResponse(ServerKeyProtocol.PROTOCOL, sentIds.get(0), Status.RATE_LIMITED.ordinal(), "", 30);
        assertEquals(GeminiError.Kind.SERVER_LIMIT, failure(limited));

        CompletableFuture<String> gone = client.requestToken("m", "de", true);
        client.onResponse(ServerKeyProtocol.PROTOCOL, sentIds.get(1), Status.UNAVAILABLE.ordinal(), "", 0);
        assertEquals(GeminiError.Kind.SERVER_KEY, failure(gone));
        assertFalse(client.isAvailable());
    }

    @Test
    void leavingTheServerFailsOpenRequests() {
        connected();
        CompletableFuture<String> future = client.requestToken("m", "de", true);
        client.reset();
        assertFalse(client.isAvailable());
        assertEquals(GeminiError.Kind.SERVER_KEY, failure(future));
    }
}
