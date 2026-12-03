package me.sshcrack.live_voice_translate.consent;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SpeakerConsentTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();

    @Test
    void nobodyIsAllowedWithoutAServerList() {
        SpeakerConsent consent = new SpeakerConsent();
        assertEquals(SpeakerConsent.Support.NONE, consent.snapshot().support);
        assertFalse(consent.allows(ALICE));
        assertFalse(consent.allows(null));
    }

    @Test
    void onlyListedSpeakersAreAllowed() {
        SpeakerConsent consent = new SpeakerConsent();
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, Collections.singletonList(ALICE));
        assertEquals(SpeakerConsent.Support.SUPPORTED, consent.snapshot().support);
        assertTrue(consent.allows(ALICE));
        assertFalse(consent.allows(BOB));
    }

    @Test
    void unknownProtocolOrNoticeVersionAllowsNobody() {
        SpeakerConsent consent = new SpeakerConsent();
        List<UUID> ids = Collections.singletonList(ALICE);
        consent.onServerList(ConsentNotice.PROTOCOL + 1, ConsentNotice.VERSION, true, ids);
        assertEquals(SpeakerConsent.Support.INCOMPATIBLE, consent.snapshot().support);
        assertFalse(consent.allows(ALICE));
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION + 1, true, ids);
        assertFalse(consent.allows(ALICE));
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION - 1, true, ids);
        assertFalse(consent.allows(ALICE));
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, null);
        assertFalse(consent.allows(ALICE));
    }

    @Test
    void unverifiedIdentitiesAllowNobody() {
        SpeakerConsent consent = new SpeakerConsent();
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, false, Collections.singletonList(ALICE));
        assertEquals(SpeakerConsent.Support.UNVERIFIED_IDENTITIES, consent.snapshot().support);
        assertFalse(consent.allows(ALICE));
    }

    @Test
    void newListReplacesOldOneAndResetClearsIt() {
        SpeakerConsent consent = new SpeakerConsent();
        AtomicInteger changes = new AtomicInteger();
        consent.addListener(s -> changes.incrementAndGet());
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, Arrays.asList(ALICE, BOB));
        assertTrue(consent.allows(BOB));
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, Collections.singletonList(ALICE));
        assertFalse(consent.allows(BOB), "withdrawal");
        consent.reset("left the server");
        assertFalse(consent.allows(ALICE));
        assertEquals(SpeakerConsent.Support.NONE, consent.snapshot().support);
        assertEquals(3, changes.get());
    }

    @Test
    void localRevocationRemovesAtOnceAndNeverAdds() {
        SpeakerConsent consent = new SpeakerConsent();
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, java.util.Arrays.asList(ALICE, BOB));
        consent.revokeLocally(ALICE);
        assertFalse(consent.allows(ALICE));
        assertTrue(consent.allows(BOB));
        consent.revokeLocally(null);
        SpeakerConsent empty = new SpeakerConsent();
        empty.revokeLocally(ALICE);
        assertFalse(empty.allows(ALICE));
        assertEquals(SpeakerConsent.Support.NONE, empty.snapshot().support);
    }
}
