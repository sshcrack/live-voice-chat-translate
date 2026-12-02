package me.sshcrack.live_voice_translate.consent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConsentStoreTest {

    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @TempDir
    Path dir;

    @Test
    void nobodyConsentsByDefault() {
        ConsentStore store = ConsentStore.load(dir.resolve(ConsentStore.FILE_NAME));
        assertFalse(store.consents(ALICE));
        assertTrue(store.consenting().isEmpty());
        assertFalse(store.hasDecided(ALICE));
    }

    @Test
    void acceptsOnlyTheCurrentNoticeVersion() throws IOException {
        ConsentStore store = ConsentStore.load(dir.resolve(ConsentStore.FILE_NAME));
        assertFalse(store.accept(ALICE, ConsentNotice.VERSION - 1, 1));
        assertFalse(store.accept(ALICE, ConsentNotice.VERSION + 1, 1));
        assertFalse(store.consents(ALICE));
        assertTrue(store.accept(ALICE, ConsentNotice.VERSION, 1));
        assertTrue(store.consents(ALICE));
        assertEquals(Collections.singleton(ALICE), store.consenting());
        assertFalse(store.consents(BOB));
    }

    @Test
    void withdrawalRemovesConsentAndIsRemembered() throws IOException {
        Path file = dir.resolve(ConsentStore.FILE_NAME);
        ConsentStore store = ConsentStore.load(file);
        store.accept(ALICE, ConsentNotice.VERSION, 1);
        store.decline(ALICE, 2);
        assertFalse(store.consents(ALICE));
        assertTrue(store.hasDecided(ALICE));
        ConsentStore reloaded = ConsentStore.load(file);
        assertFalse(reloaded.consents(ALICE));
        assertEquals(ConsentStore.Decision.DECLINED, reloaded.get(ALICE).decision);
    }

    @Test
    void consentSurvivesRestart() throws IOException {
        Path file = dir.resolve(ConsentStore.FILE_NAME);
        ConsentStore.load(file).accept(ALICE, ConsentNotice.VERSION, 5);
        ConsentStore reloaded = ConsentStore.load(file);
        assertTrue(reloaded.consents(ALICE));
        assertEquals(5, reloaded.get(ALICE).at);
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(content.contains(ALICE + "=accepted\\:" + ConsentNotice.VERSION + "\\:5")
            || content.contains(ALICE + "=accepted:" + ConsentNotice.VERSION + ":5"), content);
    }

    @Test
    void consentToAnOlderNoticeDoesNotCount() throws IOException {
        Path file = dir.resolve(ConsentStore.FILE_NAME);
        Files.write(file, (ALICE + "=accepted:" + (ConsentNotice.VERSION - 1) + ":1\n").getBytes(StandardCharsets.UTF_8));
        ConsentStore store = ConsentStore.load(file);
        assertNotNull(store.get(ALICE));
        assertFalse(store.consents(ALICE));
        assertTrue(store.consenting().isEmpty());
        assertFalse(store.hasDecided(ALICE), "an outdated acceptance must be asked again");
    }

    @Test
    void malformedEntriesCountAsNoConsent() throws IOException {
        Path file = dir.resolve(ConsentStore.FILE_NAME);
        Files.write(file, ("not-a-uuid=accepted:1:1\n"
            + ALICE + "=accepted:x:1\n"
            + BOB + "=maybe:1:1\n").getBytes(StandardCharsets.UTF_8));
        ConsentStore store = ConsentStore.load(file);
        assertTrue(store.consenting().isEmpty());
    }

    @Test
    void unreadableFileIsMovedAsideAndNobodyConsents() throws IOException {
        Path file = dir.resolve(ConsentStore.FILE_NAME);
        // A lone backslash-u escape makes Properties.load throw IllegalArgumentException.
        Files.write(file, (ALICE + "=accepted:1:1\nbroken=\\uZZZZ\n").getBytes(StandardCharsets.UTF_8));
        ConsentStore store = ConsentStore.load(file);
        assertTrue(store.consenting().isEmpty());
        assertFalse(Files.exists(file));
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith(ConsentStore.FILE_NAME + ".unreadable-")));
        }
    }

    @Test
    void acceptanceThatCannotBeSavedDoesNotCount() throws IOException {
        Path blocker = dir.resolve("blocker");
        Files.write(blocker, new byte[0]);
        ConsentStore store = ConsentStore.load(blocker.resolve("sub").resolve(ConsentStore.FILE_NAME));
        assertThrows(IOException.class, () -> store.accept(ALICE, ConsentNotice.VERSION, 1));
        assertFalse(store.consents(ALICE));
    }

    @Test
    void withdrawalThatCannotBeSavedStillTakesEffect() throws IOException {
        Path file = dir.resolve("sub").resolve(ConsentStore.FILE_NAME);
        ConsentStore store = ConsentStore.load(file);
        store.accept(ALICE, ConsentNotice.VERSION, 1);
        // Make the directory unusable for the temp file: replace it with a file.
        Files.delete(file);
        Files.delete(dir.resolve("sub"));
        Files.write(dir.resolve("sub"), new byte[0]);
        assertThrows(IOException.class, () -> store.decline(ALICE, 2));
        assertFalse(store.consents(ALICE));
    }
}
