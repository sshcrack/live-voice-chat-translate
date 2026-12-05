package me.sshcrack.live_voice_translate;

import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.MyVoice;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/** The speaker's own "My voice" switch: off by default, reported once per connection, revocable by the server. */
class MyVoiceTest {

    @TempDir
    Path dir;
    private ModConfig config;
    private final List<String> sent = new ArrayList<>();
    private boolean serverHasChannel = true;
    private static final java.util.UUID ALICE = java.util.UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final java.util.UUID BOB = java.util.UUID.fromString("22222222-2222-4222-8222-222222222222");
    private java.util.UUID account = ALICE;

    @BeforeEach
    void setUp() {
        config = ModConfig.fromProperties(dir.resolve("c.properties"), new Properties(), "");
        MyVoice.config = () -> config;
        MyVoice.sender = (protocol, notice, on) -> {
            if (!serverHasChannel) return false;
            sent.add(protocol + "/" + notice + "/" + on);
            return true;
        };
        MyVoice.onConnectionReset();
        ModConfig.account = () -> account;
    }

    @AfterEach
    void tearDown() {
        MyVoice.config = ModConfig::get;
        MyVoice.sender = (protocol, notice, on) -> false;
        ModConfig.account = () -> null;
    }

    @Test
    void switchBelongsToTheAccountThatTurnedItOn() throws Exception {
        config.setSharingMyVoice(true);
        config.save();
        account = BOB; // another account launched from the same game folder
        assertFalse(config.isSharingMyVoice());
        assertFalse(ModConfig.loadFrom(dir.resolve("c.properties"), "").isSharingMyVoice());
        MyVoice.onServerList();
        assertEquals(ConsentNotice.PROTOCOL + "/" + ConsentNotice.VERSION + "/false", sent.get(0));
        account = ALICE;
        assertTrue(ModConfig.loadFrom(dir.resolve("c.properties"), "").isSharingMyVoice());
    }

    @Test
    void cantSwitchOnWithoutAKnownAccount() {
        account = null;
        config.setSharingMyVoice(true);
        assertFalse(config.isSharingMyVoice());
        account = ALICE;
        assertFalse(config.isSharingMyVoice(), "nothing was stored for anyone");
    }

    @Test
    void switchSavedBeforeAccountsCountedNeedsAFreshOptIn() {
        Properties props = new Properties();
        props.setProperty("shareMyVoice", "true");
        props.setProperty("shareMyVoiceNotice", String.valueOf(ConsentNotice.VERSION));
        assertFalse(ModConfig.fromProperties(dir.resolve("o.properties"), props, "").isSharingMyVoice());
    }

    @Test
    void serverWithdrawalIsConfirmedEvenIfSwitchedOnAgainMeanwhile() {
        config.setSharingMyVoice(true);
        MyVoice.onServerRevoked();
        assertFalse(config.isSharingMyVoice());
        assertEquals(ConsentNotice.PROTOCOL + "/" + ConsentNotice.VERSION + "/false", sent.get(sent.size() - 1),
            "the client tells the server it is off, so both end up off");
    }

    @Test
    void offByDefaultAndListenerSettingsNeverTurnItOn() {
        assertFalse(config.isSharingMyVoice());
        config.setPrivacyAccepted(true);
        config.setEnabled(true);
        assertFalse(config.isSharingMyVoice(), "the listener's acknowledgement is not speaker consent");
    }

    @Test
    void reportedOnceWhenTheServerListArrivesThenOnChanges() {
        config.setSharingMyVoice(true);
        MyVoice.onServerList();
        MyVoice.onServerList();
        assertEquals(1, sent.size());
        assertEquals(ConsentNotice.PROTOCOL + "/" + ConsentNotice.VERSION + "/true", sent.get(0));
        config.setSharingMyVoice(false);
        MyVoice.report();
        assertEquals(ConsentNotice.PROTOCOL + "/" + ConsentNotice.VERSION + "/false", sent.get(1));
        MyVoice.onConnectionReset(); // new server
        MyVoice.onServerList();
        assertEquals(3, sent.size());
    }

    @Test
    void switchingOffStopsLocallyBeforeTheServerAnswers() {
        java.util.UUID own = java.util.UUID.randomUUID();
        MyVoice.self = () -> own;
        me.sshcrack.live_voice_translate.consent.SpeakerConsent consent = me.sshcrack.live_voice_translate.consent.SpeakerConsent.get();
        try {
            consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, true, java.util.Collections.singletonList(own));
            assertTrue(consent.allows(own));
            config.setSharingMyVoice(false);
            MyVoice.report();
            assertFalse(consent.allows(own), "own voice must stop before the server's new list arrives");
        } finally {
            MyVoice.self = () -> null;
            consent.reset("test");
        }
    }

    @Test
    void testHooksCantBeEnabledInNormalBuilds() {
        // The old test properties must do nothing outside devtools builds (releases are never devtools builds).
        System.setProperty("live_voice_translate.test.trustOfflineIdentities", "true");
        System.setProperty("live_voice_translate.test.consentProtocol", "99");
        try {
            assertFalse(me.sshcrack.live_voice_translate.devtools.DevFlags.TRUST_OFFLINE_IDENTITIES);
            assertEquals(-1, me.sshcrack.live_voice_translate.devtools.DevFlags.CONSENT_PROTOCOL_OVERRIDE);
            config.setSharingMyVoice(true);
            MyVoice.onServerList();
            assertEquals(ConsentNotice.PROTOCOL + "/" + ConsentNotice.VERSION + "/true", sent.get(0));
        } finally {
            System.clearProperty("live_voice_translate.test.trustOfflineIdentities");
            System.clearProperty("live_voice_translate.test.consentProtocol");
        }
    }

    @Test
    void notReportedWithoutTheModChannel() {
        serverHasChannel = false;
        config.setSharingMyVoice(true);
        assertFalse(MyVoice.report());
        assertTrue(sent.isEmpty());
    }

    @Test
    void consentForAnOlderNoticeDoesNotCount() throws Exception {
        Properties props = new Properties();
        props.setProperty("shareMyVoice", "true");
        props.setProperty("shareMyVoiceNotice", String.valueOf(ConsentNotice.VERSION - 1));
        ModConfig old = ModConfig.fromProperties(dir.resolve("o.properties"), props, "");
        assertFalse(old.isSharingMyVoice());
        props.setProperty("shareMyVoiceNotice", "garbage");
        assertFalse(ModConfig.fromProperties(dir.resolve("o.properties"), props, "").isSharingMyVoice());
    }

    @Test
    void switchSurvivesSaveAndServerRevocationTurnsItOff() throws Exception {
        config.setSharingMyVoice(true);
        config.save();
        assertTrue(ModConfig.loadFrom(dir.resolve("c.properties"), "").isSharingMyVoice());
        MyVoice.onServerRevoked();
        assertFalse(config.isSharingMyVoice());
        assertFalse(ModConfig.loadFrom(dir.resolve("c.properties"), "").isSharingMyVoice());
    }
}
