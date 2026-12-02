package me.sshcrack.live_voice_translate;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.audiochannel.ClientStaticAudioChannel;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.SpeakerConsent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The speaker consent gate: no audio of a speaker is buffered or sent unless the server lists that speaker as opted in,
 * and losing consent closes their session at once.
 */
class TranslationManagerConsentTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    /** 20 ms of non-silent 48 kHz audio, as voice chat delivers it. */
    private static final short[] FRAME = frame();

    private final List<PlayerTranslateSessionTest.FakeConnection> connections = new ArrayList<>();
    private final List<UUID> sessionsFor = new ArrayList<>();
    private SpeakerConsent consent;
    private TranslationManager manager;

    private static short[] frame() {
        short[] f = new short[960];
        for (int i = 0; i < f.length; i++) f[i] = (short) (Math.sin(i / 10.0) * 8000);
        return f;
    }

    @BeforeEach
    void setUp() throws Exception {
        consent = newConsent();
        manager = new TranslationManager(consent);
        manager.sessionFactory = (speaker, s) -> {
            sessionsFor.add(speaker);
            return new PlayerTranslateSession(speaker, listener -> {
                PlayerTranslateSessionTest.FakeConnection c = new PlayerTranslateSessionTest.FakeConnection(listener);
                connections.add(c);
                return c;
            }, System::currentTimeMillis);
        };
        Properties props = new Properties();
        props.setProperty("enabled", "true");
        props.setProperty("privacyAccepted", "true");
        props.setProperty("setupCompleted", "true");
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, "test-key"), "en_us");
        manager.onVoiceChatConnected(fakeApi());
    }

    private static SpeakerConsent newConsent() throws Exception {
        java.lang.reflect.Constructor<SpeakerConsent> c = SpeakerConsent.class.getDeclaredConstructor();
        c.setAccessible(true);
        return c.newInstance();
    }

    private void serverList(boolean verified, UUID... ids) {
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION, verified, Arrays.asList(ids));
    }

    private short[] speak(UUID speaker, int frames) {
        short[] last = null;
        for (int i = 0; i < frames; i++) last = manager.onIncomingAudio(sound(speaker));
        return last;
    }

    private int sentChunks() {
        int n = 0;
        for (PlayerTranslateSessionTest.FakeConnection c : connections) n += c.sent.size();
        return n;
    }

    @Test
    void nothingIsSentWithoutAServerConsentList() {
        assertNull(speak(ALICE, 50), "audio plays unchanged");
        assertTrue(sessionsFor.isEmpty(), "no session, no connection to Gemini");
        assertEquals(0, sentChunks());
        assertEquals(TranslationManager.State.NO_CONSENT_SUPPORT, manager.status().state);
    }

    @Test
    void onlySpeakersWhoOptedInAreTranslated() {
        serverList(true, ALICE);
        speak(BOB, 50);
        assertTrue(sessionsFor.isEmpty(), "Bob did not opt in");
        speak(ALICE, 1);
        assertEquals(Collections.singletonList(ALICE), sessionsFor);
        connections.get(0).becomeReady();
        speak(ALICE, 10);
        assertTrue(sentChunks() > 0, "Alice's audio is translated");
        int aliceChunks = sentChunks();
        speak(BOB, 50);
        assertEquals(aliceChunks, sentChunks(), "Bob still not sent");
        assertEquals(1, connections.size());
    }

    @Test
    void offlineModeServerAllowsNobody() {
        serverList(false, ALICE);
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty());
        assertEquals(TranslationManager.State.NO_CONSENT_SUPPORT, manager.status().state);
    }

    @Test
    void incompatibleListAllowsNobody() {
        consent.onServerList(ConsentNotice.PROTOCOL, ConsentNotice.VERSION + 1, true, Collections.singletonList(ALICE));
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty());
    }

    @Test
    void withdrawalClosesTheSessionAndDropsPendingAudio() {
        serverList(true, ALICE);
        speak(ALICE, 1);
        PlayerTranslateSessionTest.FakeConnection connection = connections.get(0);
        connection.becomeReady();
        speak(ALICE, 7); // 140 ms: one 100 ms chunk sent, 40 ms pending
        int before = connection.sent.size();
        assertEquals(1, before);
        serverList(true); // Alice withdrew
        assertTrue(connection.closed, "connection closed right away");
        assertNull(speak(ALICE, 50), "her audio plays unchanged");
        assertEquals(before, connection.sent.size(), "nothing more sent, pending 40 ms dropped");
        assertEquals(1, sessionsFor.size(), "no new session");
    }

    @Test
    void leavingTheServerStopsEverythingAndANewServerStartsEmpty() {
        serverList(true, ALICE);
        speak(ALICE, 1);
        connections.get(0).becomeReady();
        speak(ALICE, 5);
        consent.reset("left the server");
        assertTrue(connections.get(0).closed);
        speak(ALICE, 50);
        assertEquals(1, sessionsFor.size(), "no translation until the new server sends a list");
        serverList(true, BOB); // new server: Alice has not opted in there
        speak(ALICE, 50);
        assertEquals(1, sessionsFor.size());
        serverList(true, ALICE, BOB); // she opts in on this server too
        speak(ALICE, 1);
        assertEquals(2, sessionsFor.size());
    }

    @Test
    void translationOffSendsNothingEvenWithConsent() {
        Properties props = new Properties();
        props.setProperty("enabled", "false");
        props.setProperty("privacyAccepted", "true");
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, "test-key"), "en_us");
        serverList(true, ALICE);
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty());
    }

    private static ClientReceiveSoundEvent.StaticSound sound(UUID speaker) {
        short[] audio = FRAME.clone();
        return (ClientReceiveSoundEvent.StaticSound) Proxy.newProxyInstance(TranslationManagerConsentTest.class.getClassLoader(),
            new Class<?>[]{ClientReceiveSoundEvent.StaticSound.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getId": return speaker;
                    case "getRawAudio": return audio;
                    case "setRawAudio": return null;
                    case "isCancellable": return false;
                    case "cancel": return false;
                    case "isCancelled": return false;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    default: return null;
                }
            });
    }

    private static VoicechatClientApi fakeApi() {
        return (VoicechatClientApi) Proxy.newProxyInstance(TranslationManagerConsentTest.class.getClassLoader(),
            new Class<?>[]{VoicechatClientApi.class}, (proxy, method, args) -> {
                if (method.getName().equals("createStaticAudioChannel")) return fakeChannel((UUID) args[0]);
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return null;
            });
    }

    private static ClientStaticAudioChannel fakeChannel(UUID id) {
        return (ClientStaticAudioChannel) Proxy.newProxyInstance(TranslationManagerConsentTest.class.getClassLoader(),
            new Class<?>[]{ClientStaticAudioChannel.class}, (proxy, method, args) -> {
                if (method.getName().equals("getId")) return id;
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return null;
            });
    }
}
