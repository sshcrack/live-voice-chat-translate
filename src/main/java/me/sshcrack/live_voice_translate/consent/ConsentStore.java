package me.sshcrack.live_voice_translate.consent;

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side record of each player's own decision about having their voice translated, kept per world in
 * {@code live_voice_translate_consent.properties}. One line per player: {@code <uuid>=<accepted|declined>:<notice
 * version>:<epoch millis>}. Nothing else about the player is stored.
 * <p>
 * Fail closed: a missing, unreadable or malformed entry means "no consent". Only acceptances of the current
 * {@link ConsentNotice#VERSION} count.
 */
public final class ConsentStore {

    public static final String FILE_NAME = "live_voice_translate_consent.properties";

    public enum Decision { ACCEPTED, DECLINED }

    public static final class Entry {
        public final Decision decision;
        public final int noticeVersion;
        public final long at;

        Entry(Decision decision, int noticeVersion, long at) {
            this.decision = decision;
            this.noticeVersion = noticeVersion;
            this.at = at;
        }

        /** Whether this entry lets the player's voice be translated now. */
        public boolean isCurrentConsent() {
            return decision == Decision.ACCEPTED && noticeVersion == ConsentNotice.VERSION;
        }

        String encode() {
            return decision.name().toLowerCase(Locale.ROOT) + ":" + noticeVersion + ":" + at;
        }

        static Entry decode(String value) {
            String[] parts = value.trim().split(":");
            if (parts.length != 3) return null;
            Decision decision;
            if (parts[0].equals("accepted")) decision = Decision.ACCEPTED;
            else if (parts[0].equals("declined")) decision = Decision.DECLINED;
            else return null;
            try {
                return new Entry(decision, Integer.parseInt(parts[1]), Long.parseLong(parts[2]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final Path file;
    private final Map<UUID, Entry> entries = new HashMap<>();

    private ConsentStore(Path file) {
        this.file = file;
    }

    /** An empty store that is never written (used when no world is loaded). */
    public static ConsentStore inMemory() {
        return new ConsentStore(null);
    }

    /**
     * Loads the store. An unreadable file is moved aside and the store starts empty, so nobody counts as having
     * consented.
     */
    public static ConsentStore load(Path file) {
        ConsentStore store = new ConsentStore(file);
        if (file == null || !Files.exists(file)) return store;
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            props.load(in);
        } catch (IOException | IllegalArgumentException e) {
            LiveVoiceTranslate.LOGGER.error("[Consent] Could not read {} ({}); treating every player as not consented",
                file, e.getClass().getSimpleName());
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".unreadable-" + System.currentTimeMillis()));
            } catch (IOException ignored) {
            }
            return store;
        }
        int skipped = 0;
        for (String key : props.stringPropertyNames()) {
            UUID id;
            try {
                id = UUID.fromString(key.trim());
            } catch (IllegalArgumentException e) {
                skipped++;
                continue;
            }
            Entry entry = Entry.decode(props.getProperty(key));
            if (entry == null) {
                skipped++;
                continue;
            }
            store.entries.put(id, entry);
        }
        if (skipped > 0) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Ignored {} malformed entries in {} (treated as not consented)", skipped, file);
        }
        return store;
    }

    public synchronized Entry get(UUID player) {
        return entries.get(player);
    }

    /** Whether the player currently consents to having their voice translated. */
    public synchronized boolean consents(UUID player) {
        Entry entry = entries.get(player);
        return entry != null && entry.isCurrentConsent();
    }

    /** Whether the player has made any decision about the current notice (to avoid repeating the intro). */
    public synchronized boolean hasDecided(UUID player) {
        Entry entry = entries.get(player);
        return entry != null && (entry.decision == Decision.DECLINED || entry.noticeVersion == ConsentNotice.VERSION);
    }

    /** Players whose voice may be translated, i.e. who accepted the current notice. */
    public synchronized Set<UUID> consenting() {
        Set<UUID> ids = new LinkedHashSet<>();
        for (Map.Entry<UUID, Entry> e : entries.entrySet()) {
            if (e.getValue().isCurrentConsent()) ids.add(e.getKey());
        }
        return Collections.unmodifiableSet(ids);
    }

    /**
     * Records the player's own acceptance of notice {@code noticeVersion}. Refused (returns false, nothing changes)
     * unless that is the current notice. Persisted before it counts: if saving fails, the acceptance is undone.
     */
    public synchronized boolean accept(UUID player, int noticeVersion, long now) throws IOException {
        if (noticeVersion != ConsentNotice.VERSION) return false;
        Entry previous = entries.put(player, new Entry(Decision.ACCEPTED, noticeVersion, now));
        try {
            save();
        } catch (IOException e) {
            if (previous == null) entries.remove(player);
            else entries.put(player, previous);
            throw e;
        }
        return true;
    }

    /**
     * Records that the player declines or withdraws. Takes effect in memory even if saving fails (fail closed);
     * the save error is rethrown so it can be reported.
     */
    public synchronized void decline(UUID player, long now) throws IOException {
        entries.put(player, new Entry(Decision.DECLINED, ConsentNotice.VERSION, now));
        save();
    }

    private void save() throws IOException {
        if (file == null) return;
        Properties props = new Properties();
        for (Map.Entry<UUID, Entry> e : entries.entrySet()) props.setProperty(e.getKey().toString(), e.getValue().encode());
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, "live_voice_translate_consent", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(tmp)) {
                props.store(out, "Live Voice Chat Translate: players' own decisions about voice translation. "
                    + "uuid=accepted|declined:noticeVersion:epochMillis");
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
