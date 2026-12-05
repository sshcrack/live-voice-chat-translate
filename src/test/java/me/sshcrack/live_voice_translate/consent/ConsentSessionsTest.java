package me.sshcrack.live_voice_translate.consent;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConsentSessionsTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    private static final int P = ConsentNotice.PROTOCOL, V = ConsentNotice.VERSION;

    @Test
    void nobodyWithoutAReportFromTheirModClient() {
        ConsentSessions sessions = new ConsentSessions();
        assertTrue(sessions.list().isEmpty());
        assertFalse(sessions.contains(ALICE));
    }

    @Test
    void onOnlyFromAMatchingReportOnAVerifiedServer() {
        ConsentSessions sessions = new ConsentSessions();
        assertEquals(ConsentSessions.Result.ON, sessions.onClientState(ALICE, P, V, true, true));
        assertEquals(Collections.singletonList(ALICE), sessions.list());
        assertEquals(ConsentSessions.Result.OFF, sessions.onClientState(ALICE, P, V, false, true));
        assertTrue(sessions.list().isEmpty());
    }

    @Test
    void versionMismatchRemovesAndNeverAdds() {
        ConsentSessions sessions = new ConsentSessions();
        sessions.onClientState(ALICE, P, V, true, true);
        assertEquals(ConsentSessions.Result.REJECTED_VERSION, sessions.onClientState(ALICE, P + 1, V, true, true));
        assertFalse(sessions.contains(ALICE));
        assertEquals(ConsentSessions.Result.REJECTED_VERSION, sessions.onClientState(BOB, P, V - 1, true, true));
        assertEquals(ConsentSessions.Result.REJECTED_VERSION, sessions.onClientState(BOB, P, V + 1, true, true));
        assertFalse(sessions.contains(BOB));
    }

    @Test
    void offlineModeNeverAdds() {
        ConsentSessions sessions = new ConsentSessions();
        assertEquals(ConsentSessions.Result.REJECTED_UNVERIFIED, sessions.onClientState(ALICE, P, V, true, false));
        assertFalse(sessions.contains(ALICE));
    }

    @Test
    void logoutOrWithdrawalEndsItAndNothingPersists() {
        ConsentSessions sessions = new ConsentSessions();
        sessions.onClientState(ALICE, P, V, true, true);
        sessions.onClientState(BOB, P, V, true, true);
        assertTrue(sessions.remove(ALICE));
        assertFalse(sessions.remove(ALICE));
        assertEquals(Collections.singletonList(BOB), sessions.list());
        sessions.clear(); // server restart
        assertTrue(sessions.list().isEmpty());
    }

    @Test
    void offlineProfilesAreRecognised() {
        UUID offline = UUID.nameUUIDFromBytes("OfflinePlayer:Guest".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(ConsentSessions.isOfflineProfile(offline, "Guest"));
        assertFalse(ConsentSessions.isOfflineProfile(UUID.fromString("11111111-1111-4111-8111-111111111111"), "Guest"));
        assertFalse(ConsentSessions.isOfflineProfile(offline, "SomeoneElse"));
    }
}
