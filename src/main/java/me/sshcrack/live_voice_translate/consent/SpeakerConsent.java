package me.sshcrack.live_voice_translate.consent;

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Client-side view of which speakers on the current server personally opted in to having their voice translated.
 * <p>
 * The only source is the consent list the server sends (it knows each player's authenticated identity and
 * records their own decision). Fail closed: before a valid list arrives for the current connection, after
 * disconnecting, with an unknown protocol or notice version, or on an offline-mode server, nobody is allowed.
 */
public final class SpeakerConsent {

    public enum Support {
        /** No consent list from this server (it doesn't run the mod, or not this version): nobody is translated. */
        NONE,
        /** The server sent a list in a format or notice version this client doesn't know: nobody is translated. */
        INCOMPATIBLE,
        /** The server doesn't verify player identities (offline mode): nobody is translated. */
        UNVERIFIED_IDENTITIES,
        /** Valid list: only the players in it are translated. */
        SUPPORTED
    }

    public static final class Snapshot {
        public final Support support;
        public final Set<UUID> allowed;

        Snapshot(Support support, Set<UUID> allowed) {
            this.support = support;
            this.allowed = allowed;
        }

        static final Snapshot NONE = new Snapshot(Support.NONE, Collections.emptySet());
    }

    private static final SpeakerConsent INSTANCE = new SpeakerConsent();

    private volatile Snapshot snapshot = Snapshot.NONE;
    private final CopyOnWriteArrayList<Consumer<Snapshot>> listeners = new CopyOnWriteArrayList<>();

    SpeakerConsent() {
    }

    public static SpeakerConsent get() {
        return INSTANCE;
    }

    /** Whether this speaker's voice may be sent for translation right now. */
    public boolean allows(UUID speaker) {
        Snapshot s = snapshot;
        return speaker != null && s.support == Support.SUPPORTED && s.allowed.contains(speaker);
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    /** Called with every change, on the thread that made it. */
    public void addListener(Consumer<Snapshot> listener) {
        listeners.add(listener);
    }

    /** Forgets everything (joining or leaving a server). */
    public void reset(String reason) {
        if (snapshot != Snapshot.NONE) LiveVoiceTranslate.LOGGER.info("[Consent] Cleared consent list ({})", reason);
        update(Snapshot.NONE);
    }

    /**
     * Removes one speaker from the current list right away, without waiting for the server (the local player
     * switched their own voice off; the server's next list confirms it). Can only remove, never add.
     */
    public void revokeLocally(UUID speaker) {
        Snapshot s = snapshot;
        if (speaker == null || !s.allowed.contains(speaker)) return;
        Set<UUID> allowed = new HashSet<>(s.allowed);
        allowed.remove(speaker);
        LiveVoiceTranslate.LOGGER.info("[Consent] Removed {} from the consent list locally (switched off here)", speaker);
        update(new Snapshot(s.support, Collections.unmodifiableSet(allowed)));
    }

    /** Handles the consent list sent by the server. Anything unexpected allows nobody. */
    public void onServerList(int protocol, int noticeVersion, boolean identitiesVerified, Collection<UUID> ids) {
        Snapshot next;
        if (protocol != ConsentNotice.PROTOCOL || noticeVersion != ConsentNotice.VERSION || ids == null
            || ids.size() > ConsentNotice.MAX_IDS) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Server sent an incompatible consent list (protocol {}, notice v{}); "
                + "translating nobody. Server and client need the same Live Voice Chat Translate version.", protocol, noticeVersion);
            next = new Snapshot(Support.INCOMPATIBLE, Collections.emptySet());
        } else if (!identitiesVerified) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Server does not verify player identities (offline mode); translating nobody");
            next = new Snapshot(Support.UNVERIFIED_IDENTITIES, Collections.emptySet());
        } else {
            Set<UUID> allowed = new HashSet<>();
            for (UUID id : ids) if (id != null) allowed.add(id);
            next = new Snapshot(Support.SUPPORTED, Collections.unmodifiableSet(allowed));
            LiveVoiceTranslate.LOGGER.info("[Consent] Server consent list: {} speaker(s) opted in", allowed.size());
        }
        update(next);
    }

    private void update(Snapshot next) {
        snapshot = next;
        for (Consumer<Snapshot> listener : listeners) {
            try {
                listener.accept(next);
            } catch (RuntimeException e) {
                LiveVoiceTranslate.LOGGER.warn("[Consent] Listener failed: {}", e.toString());
            }
        }
    }
}
