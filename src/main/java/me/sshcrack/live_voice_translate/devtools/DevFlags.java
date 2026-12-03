package me.sshcrack.live_voice_translate.devtools;

/**
 * Test-only switches. They exist only in builds made with {@code -Plive_voice_translate.devtools=true}; in every
 * other build (including releases) they are compile-time constants with the safe value, so no system property,
 * environment variable or config can turn them on.
 */
public final class DevFlags {

    //? if devtools {
    /*// Treat an offline-mode dedicated server's identities as verified (local multi-client tests only).
    public static final boolean TRUST_OFFLINE_IDENTITIES = Boolean.getBoolean("live_voice_translate.test.trustOfflineIdentities");
    // Consent protocol this client reports, to test that servers reject mismatches (-1: the real one).
    public static final int CONSENT_PROTOCOL_OVERRIDE = Integer.getInteger("live_voice_translate.test.consentProtocol", -1);
    *///?} else {
    public static final boolean TRUST_OFFLINE_IDENTITIES = false;
    public static final int CONSENT_PROTOCOL_OVERRIDE = -1;
    //?}

    private DevFlags() {
    }
}
