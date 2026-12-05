package me.sshcrack.live_voice_translate.consent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side: players who are connected right now with a compatible mod client that reported "My voice" on.
 * <p>
 * Only the mod's own channel on the player's current connection can add someone ({@link #onClientState}); nothing
 * is stored on disk, so logging out, a server restart or rejoining without the mod ends it. Fail closed: a
 * different protocol or notice version, or a server that can't verify identities, removes the player.
 */
public final class ConsentSessions {

    public enum Result {
        /** The player's voice may now be translated. */
        ON,
        /** The player switched it off. */
        OFF,
        /** Different protocol or notice version: not counted. */
        REJECTED_VERSION,
        /** Offline-mode server: identities aren't verified, not counted. */
        REJECTED_UNVERIFIED
    }

    private final Set<UUID> consenting = new LinkedHashSet<>();

    /** Handles a state report that arrived over this player's own connection on the mod channel. */
    public synchronized Result onClientState(UUID player, int protocol, int noticeVersion, boolean on, boolean identitiesVerified) {
        if (protocol != ConsentNotice.PROTOCOL || noticeVersion != ConsentNotice.VERSION) {
            consenting.remove(player);
            return Result.REJECTED_VERSION;
        }
        if (!identitiesVerified) {
            consenting.remove(player);
            return Result.REJECTED_UNVERIFIED;
        }
        if (on) {
            consenting.add(player);
            return Result.ON;
        }
        consenting.remove(player);
        return Result.OFF;
    }

    /**
     * True if the id is the one Minecraft derives from the name for unauthenticated (offline) profiles, e.g. a LAN
     * guest whose login couldn't be verified on an otherwise authenticating server. Such identities are never trusted.
     */
    public static boolean isOfflineProfile(UUID id, String name) {
        return id.version() == 3
            && id.equals(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /** Ends a player's consent (logout or withdrawal). Returns whether they were listed. */
    public synchronized boolean remove(UUID player) {
        return consenting.remove(player);
    }

    public synchronized boolean contains(UUID player) {
        return consenting.contains(player);
    }

    public synchronized List<UUID> list() {
        return new ArrayList<>(consenting);
    }

    public synchronized void clear() {
        consenting.clear();
    }
}
