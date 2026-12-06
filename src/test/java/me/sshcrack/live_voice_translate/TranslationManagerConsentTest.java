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

    private static final String KEY = "AIzaUnitTestKey000000000000000000000000";
    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    /** 20 ms of non-silent 48 kHz audio, as voice chat delivers it. */
    private static final short[] FRAME = frame();

    private final List<PlayerTranslateSessionTest.FakeConnection> connections = new ArrayList<>();
    private final List<UUID> sessionsFor = new ArrayList<>();
    private final List<Boolean> viaServerKey = new ArrayList<>();
    private boolean serverOffers;
    private SpeakerConsent consent;
    private TranslationManager manager;

    private static short[] frame() {
        short[] f = new short[960];
        for (int i = 0; i < f.length; i++) f[i] = (short) (Math.sin(i / 10.0) * 8000);
        return f;
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        PlayerVolume.lookup = id -> 1f;
    }

    @BeforeEach
    void setUp() throws Exception {
        PlayerVolume.lookup = id -> 1f;
        consent = newConsent();
        manager = new TranslationManager(consent);
        manager.serverKeyOffered = () -> serverOffers;
        manager.sessionFactory = (speaker, s, serverKey) -> {
            sessionsFor.add(speaker);
            viaServerKey.add(serverKey);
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
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, KEY), "en_us");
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
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, KEY), "en_us");
        serverList(true, ALICE);
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty());
    }

    @Test
    void pluginAudioIsNeverTranslatedUnderAPlayersConsent() {
        serverList(true, ALICE);
        // A plugin's locational channel, or an entity channel whose id isn't the entity's, using Alice's id.
        for (int i = 0; i < 50; i++) assertNull(manager.onIncomingAudio(event(ClientReceiveSoundEvent.LocationalSound.class, ALICE, null)));
        for (int i = 0; i < 50; i++) assertNull(manager.onIncomingAudio(event(ClientReceiveSoundEvent.EntitySound.class, ALICE, BOB)));
        assertTrue(sessionsFor.isEmpty());
    }

    @Test
    void playerMutedInVoiceChatIsNotTranslated() {
        serverList(true, ALICE);
        PlayerVolume.lookup = id -> id.equals(ALICE) ? 0f : 1f;
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty(), "muted by the listener: nothing sent");
        PlayerVolume.lookup = id -> 0.5f;
        speak(ALICE, 1);
        assertEquals(1, sessionsFor.size());
        connections.get(0).becomeReady();
        speak(ALICE, 5);
        PlayerVolume.lookup = id -> 0f; // muted mid-sentence
        speak(ALICE, 1);
        assertTrue(connections.get(0).closed);
    }

    @Test
    void malformedKeyOpensNoConnection() {
        Properties props = new Properties();
        props.setProperty("enabled", "true");
        props.setProperty("privacyAccepted", "true");
        props.setProperty("setupCompleted", "true");
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, "AIza key pasted with spaces"), "en_us");
        serverList(true, ALICE);
        speak(ALICE, 50);
        assertTrue(sessionsFor.isEmpty());
        assertEquals(GeminiError.Kind.INVALID_KEY, manager.status().error.kind);
    }

    private void reloadWith(String key, boolean useServerKey) {
        Properties props = new Properties();
        props.setProperty("enabled", "true");
        props.setProperty("privacyAccepted", "true");
        props.setProperty("setupCompleted", "true");
        props.setProperty("useServerKey", String.valueOf(useServerKey));
        manager.reload(ModConfig.fromProperties(Paths.get("unused.properties"), props, key), "en_us");
    }

    @Test
    void usesTheServersKeyWhereOfferedEvenWithAnOwnKey() {
        serverOffers = true;
        serverList(true, ALICE);
        speak(ALICE, 5);
        assertEquals(Collections.singletonList(true), viaServerKey);
        assertTrue(manager.isUsingServerKey());
    }

    @Test
    void ownKeyWhenTheServerOffersNoneOrThePlayerOptedOut() {
        serverList(true, ALICE, BOB);
        speak(ALICE, 5);
        serverOffers = true;
        reloadWith(KEY, false);
        serverList(true, ALICE, BOB);
        speak(BOB, 5);
        assertEquals(Arrays.asList(false, false), viaServerKey);
        assertFalse(manager.isUsingServerKey());
    }

    @Test
    void withoutAnyKeyNothingIsOpenedAndStatusSaysSo() {
        reloadWith("", true);
        serverList(true, ALICE);
        assertEquals(TranslationManager.State.NO_KEY, manager.status().state);
        assertFalse(manager.wouldTranslate(ALICE));
        speak(ALICE, 20);
        assertTrue(sessionsFor.isEmpty());

        // The same settings work as soon as the server offers its key.
        serverOffers = true;
        reloadWith("", true);
        serverList(true, ALICE);
        assertTrue(manager.wouldTranslate(ALICE));
        speak(ALICE, 5);
        assertEquals(Collections.singletonList(true), viaServerKey);
    }

    @Test
    void serverKeyStillNeedsTheSpeakersConsent() {
        serverOffers = true;
        reloadWith("", true);
        serverList(true, BOB);
        speak(ALICE, 20);
        assertTrue(sessionsFor.isEmpty());
    }

    @Test
    void scalesTranslationByTheListenersVolume() {
        short[] in = {1000, -1000, 30000};
        assertArrayEquals(new short[]{500, -500, 15000}, TranslationManager.scale(in, 0.5f));
        assertArrayEquals(new short[]{4000, -4000, Short.MAX_VALUE}, TranslationManager.scale(in, 4f));
        assertSame(in, TranslationManager.scale(in, 1f));
    }

    @SuppressWarnings("unchecked")
    private static <T extends ClientReceiveSoundEvent> T event(Class<T> type, UUID id, UUID entity) {
        short[] audio = FRAME.clone();
        return (T) Proxy.newProxyInstance(TranslationManagerConsentTest.class.getClassLoader(), new Class<?>[]{type},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getId": return id;
                    case "getEntityId": return entity;
                    case "getRawAudio": return audio;
                    case "getDistance": return 48f;
                    case "isWhispering": return false;
                    case "isCancellable": case "cancel": case "isCancelled": return false;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    default: return null;
                }
            });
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
