package me.sshcrack.live_voice_translate.serverkey;

import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol.Status;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ServerKeyServiceTest {

    private static final String KEY = "unit-test-placeholder-not-a-key-0000";
    private static final String TOKEN = "auth_tokens/test-placeholder";
    private static final UUID PLAYER = UUID.randomUUID();

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final List<String> minted = new ArrayList<>();
    private final List<ServerKeyService.Response> responses = new ArrayList<>();

    private ServerKeyService service(ServerKeyService.Minter minter, int perHour) {
        ServerKeyService service = new ServerKeyService(minter, Runnable::run, now::get);
        service.configure(new ServerKeyConfig(KEY, perHour, false));
        return service;
    }

    private ServerKeyService service() {
        return service((key, model, language, echo) -> {
            minted.add(key + "|" + model + "|" + language + "|" + echo);
            return TOKEN;
        }, 3);
    }

    private ServerKeyService.Response ask(ServerKeyService service, boolean verified, String model, String language) {
        service.request(PLAYER, verified, model, language, true, responses::add);
        return responses.get(responses.size() - 1);
    }

    @Test
    void mintsALockedTokenForTheRequestedTranslation() {
        ServerKeyService service = service();
        ServerKeyService.Response r = ask(service, true, "models/gemini-4-live-translate", "de");
        assertEquals(Status.OK, r.status);
        assertEquals(TOKEN, r.token);
        assertEquals(List.of(KEY + "|models/gemini-4-live-translate|de|true"), minted);
        assertEquals(1, service.tokensIssued());
        assertFalse(r.toString().contains(TOKEN), "never print the token");
    }

    @Test
    void noKeyMeansUnavailable() {
        ServerKeyService service = service();
        service.configure(ServerKeyConfig.none());
        assertFalse(service.available());
        assertEquals(Status.UNAVAILABLE, ask(service, true, "models/gemini-4-live-translate", "de").status);
        assertTrue(minted.isEmpty());
    }

    @Test
    void refusesUnverifiedPlayersAndAnythingButTranslation() {
        ServerKeyService service = service();
        assertEquals(Status.REFUSED, ask(service, false, "models/gemini-4-live-translate", "de").status);
        assertEquals(Status.REFUSED, ask(service, true, "models/gemini-3.1-flash-live-preview", "de").status);
        assertEquals(Status.REFUSED, ask(service, true, "models/../gemini-live-translate", "de").status);
        assertEquals(Status.REFUSED, ask(service, true, "models/gemini-4-live-translate", "klingon").status);
        assertEquals(Status.REFUSED, ask(service, true, null, "de").status);
        assertTrue(minted.isEmpty());
        assertEquals("models/gemini-3.5-live-translate-preview", ServerKeyService.normalizeModel("gemini-3.5-live-translate-preview"));
    }

    @Test
    void limitsTokensPerPlayerPerHour() {
        ServerKeyService service = service();
        for (int i = 0; i < 3; i++) assertEquals(Status.OK, ask(service, true, "gemini-4-live-translate", "en").status);
        ServerKeyService.Response limited = ask(service, true, "gemini-4-live-translate", "en");
        assertEquals(Status.RATE_LIMITED, limited.status);
        assertEquals(3600, limited.retryAfterSeconds);
        // Someone else isn't affected.
        service.request(UUID.randomUUID(), true, "gemini-4-live-translate", "en", true, responses::add);
        assertEquals(Status.OK, responses.get(responses.size() - 1).status);
        now.addAndGet(3_600_000);
        assertEquals(Status.OK, ask(service, true, "gemini-4-live-translate", "en").status);
    }

    @Test
    void googleErrorsBecomeFailedWithoutDetails() {
        ServerKeyService service = service((key, model, language, echo) -> {
            throw new java.io.IOException("HTTP 400 for key=" + key);
        }, 3);
        ServerKeyService.Response r = ask(service, true, "gemini-4-live-translate", "en");
        assertEquals(Status.FAILED, r.status);
        assertEquals("", r.token);
    }

    @Test
    void lockedSetupIsTheTranslateSetup() {
        me.sshcrack.gemini_live_lib.gson.BidiGenerateContentSetup setup =
            me.sshcrack.live_voice_translate.GeminiTranslateClientImpl.translateSetup("models/gemini-4-live-translate", "pt-BR", false);
        String json = me.sshcrack.gemini_live_lib.gson.ClientMessages.setup(setup);
        assertTrue(json.contains("models/gemini-4-live-translate"), json);
        assertTrue(json.contains("pt-BR"), json);
        assertFalse(json.contains("Transcription"), json);
    }
}
