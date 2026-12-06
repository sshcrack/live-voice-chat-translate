package me.sshcrack.live_voice_translate;

import me.sshcrack.gemini_live_lib.GeminiLiveModels;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.Properties;

/**
 * Settings, stored in {@code config/live_voice_translate.properties}. Edited through the in-game setup
 * screen; the file can also be edited by hand. The {@code GEMINI_API_KEY} environment variable, if set,
 * is used instead of the stored key.
 * <p>
 * Translation stays off until the player has accepted the privacy notice and turned it on.
 */
public class ModConfig {

    public static final String DEFAULT_MODEL = GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE;
    public static final int MAX_WEB_SOCKETS_CAP = 3;
    public static final float DEFAULT_ORIGINAL_VOLUME = 0.25f;

    private static ModConfig INSTANCE;

    private final Path path;
    private final String envApiKey;

    private String apiKey = "";
    private String model = DEFAULT_MODEL;
    /** BCP-47 code, or empty for "same as the game language". */
    private String targetLanguage = "";
    private boolean enabled;
    private boolean privacyAccepted;
    private boolean setupCompleted;
    private boolean setupSkipped;
    private int maxWebSockets = MAX_WEB_SOCKETS_CAP;
    private float originalAudioVolume = DEFAULT_ORIGINAL_VOLUME;
    private boolean repeatSameLanguage = true;
    /** Use the server's key on servers that offer one (instead of the player's own). */
    private boolean useServerKey = true;
    /** The player's own consent for their own voice ("My voice"), and the notice version it was given for. */
    private boolean shareMyVoice;
    private int shareMyVoiceNotice;
    /** The Minecraft account (profile id) that switched My voice on; the switch counts only for that account. */
    private String shareMyVoiceAccount = "";

    ModConfig(Path path, String envApiKey) {
        this.path = path;
        this.envApiKey = envApiKey == null ? "" : envApiKey.trim();
    }

    /**
     * Maps a configured model name to a {@code models/...} resource name. Short aliases {@code 4} and
     * {@code 3.5} pick the two translate models; other Live Translate ids are passed through so a newer one
     * can be tried. Blank or non-translate models mean the default.
     */
    public static String resolveModel(String configured) {
        if (configured == null || configured.trim().isEmpty()) return DEFAULT_MODEL;
        String value = configured.trim();
        switch (value.toLowerCase(Locale.ROOT)) {
            case "4":
            case "gemini-4":
                return GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE;
            case "3.5":
            case "gemini-3.5":
                return GeminiLiveModels.GEMINI_3_5_LIVE_TRANSLATE_PREVIEW;
            default:
                if (value.toLowerCase(Locale.ROOT).contains("live-translate")) return GeminiLiveModels.resourceName(value);
                LiveVoiceTranslate.LOGGER.warn("Unsupported model '{}' in config (only Live Translate models work), using {}", value, DEFAULT_MODEL);
                return DEFAULT_MODEL;
        }
    }

    /** Reads settings from parsed properties. Unknown or garbage values fall back to defaults. */
    static ModConfig fromProperties(Path path, Properties props, String envApiKey) {
        ModConfig c = new ModConfig(path, envApiKey);
        c.apiKey = props.getProperty("apiKey", "").trim();
        c.model = resolveModel(props.getProperty("model"));
        String language = props.getProperty("targetLanguage", "").trim();
        if (!language.isEmpty() && Languages.byCode(language) == null) {
            LiveVoiceTranslate.LOGGER.warn("Unsupported targetLanguage '{}' in config, following the game language", language);
            language = "";
        }
        c.targetLanguage = language;
        c.enabled = bool(props, "enabled", false);
        c.privacyAccepted = bool(props, "privacyAccepted", false);
        c.setupCompleted = bool(props, "setupCompleted", false);
        c.setupSkipped = bool(props, "setupSkipped", false);
        c.repeatSameLanguage = bool(props, "repeatSameLanguage", true);
        c.useServerKey = bool(props, "useServerKey", true);
        c.shareMyVoice = bool(props, "shareMyVoice", false);
        try {
            c.shareMyVoiceNotice = Integer.parseInt(props.getProperty("shareMyVoiceNotice", "0").trim());
        } catch (NumberFormatException e) {
            c.shareMyVoice = false;
        }
        c.shareMyVoiceAccount = props.getProperty("shareMyVoiceAccount", "").trim();
        try {
            c.setMaxWebSockets(Integer.parseInt(props.getProperty("maxWebSockets", String.valueOf(MAX_WEB_SOCKETS_CAP)).trim()));
        } catch (NumberFormatException e) {
            LiveVoiceTranslate.LOGGER.warn("Invalid maxWebSockets value in config, using {}", MAX_WEB_SOCKETS_CAP);
        }
        try {
            c.setOriginalAudioVolume(Float.parseFloat(props.getProperty("originalAudioVolume", String.valueOf(DEFAULT_ORIGINAL_VOLUME)).trim()));
        } catch (NumberFormatException e) {
            LiveVoiceTranslate.LOGGER.warn("Invalid originalAudioVolume value in config, using {}", DEFAULT_ORIGINAL_VOLUME);
        }
        return c;
    }

    private static boolean bool(Properties props, String key, boolean fallback) {
        String value = props.getProperty(key);
        return value == null ? fallback : Boolean.parseBoolean(value.trim());
    }

    static Path defaultPath() {
        String configDir = System.getProperty("live_voice_translate.config_dir", "config");
        return Paths.get(configDir, LiveVoiceTranslate.MOD_ID + ".properties");
    }

    static ModConfig loadFrom(Path path, String envApiKey) {
        Properties props = new Properties();
        if (Files.exists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException | IllegalArgumentException e) {
                LiveVoiceTranslate.LOGGER.error("Could not read {}, using defaults (translation stays off until set up again): {}",
                    path, e.getClass().getSimpleName());
                props = new Properties();
            }
        }
        return fromProperties(path, props, envApiKey);
    }

    public static synchronized ModConfig load() {
        if (INSTANCE == null) {
            INSTANCE = loadFrom(defaultPath(), System.getenv("GEMINI_API_KEY"));
        }
        return INSTANCE;
    }

    public static synchronized ModConfig get() {
        return load();
    }

    /** Writes the settings. The file holds the API key, so it is made owner-readable only where supported. */
    public synchronized void save() throws IOException {
        Properties props = new Properties();
        props.setProperty("apiKey", apiKey);
        props.setProperty("model", model.replace("models/", ""));
        props.setProperty("targetLanguage", targetLanguage);
        props.setProperty("enabled", String.valueOf(enabled));
        props.setProperty("privacyAccepted", String.valueOf(privacyAccepted));
        props.setProperty("setupCompleted", String.valueOf(setupCompleted));
        props.setProperty("setupSkipped", String.valueOf(setupSkipped));
        props.setProperty("maxWebSockets", String.valueOf(maxWebSockets));
        props.setProperty("originalAudioVolume", String.valueOf(originalAudioVolume));
        props.setProperty("repeatSameLanguage", String.valueOf(repeatSameLanguage));
        props.setProperty("useServerKey", String.valueOf(useServerKey));
        props.setProperty("shareMyVoice", String.valueOf(shareMyVoice));
        props.setProperty("shareMyVoiceNotice", String.valueOf(shareMyVoiceNotice));
        props.setProperty("shareMyVoiceAccount", shareMyVoiceAccount);

        Path dir = path.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, LiveVoiceTranslate.MOD_ID, ".tmp");
        try {
            try {
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // Not a POSIX file system (Windows): the user profile's own permissions apply.
            }
            try (OutputStream out = Files.newOutputStream(tmp)) {
                props.store(out, "Live Voice Chat Translate. Edit in game: Mods > Live Voice Chat Translate > Config.");
            }
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** The key in use: the environment variable if set, otherwise the stored one. */
    public String getApiKey() {
        return !envApiKey.isEmpty() ? envApiKey : apiKey;
    }

    public String getStoredApiKey() {
        return apiKey;
    }

    public boolean isApiKeyFromEnvironment() {
        return !envApiKey.isEmpty();
    }

    public boolean hasApiKey() {
        return !getApiKey().isEmpty();
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    /** The Live API model as a {@code models/...} resource name. */
    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = resolveModel(model);
    }

    /** The configured language code, empty meaning "follow the game language". */
    public String getConfiguredTargetLanguage() {
        return targetLanguage;
    }

    /** The language to translate into: the configured one, or the game language mapped to a supported code. */
    public String getTargetLanguage(String gameLanguage) {
        return targetLanguage.isEmpty() ? Languages.fromMinecraft(gameLanguage) : targetLanguage;
    }

    public void setTargetLanguage(String code) {
        this.targetLanguage = code == null ? "" : code.trim();
    }

    /** Whether the player switched translation on. */
    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * True when translation should run: switched on, notice accepted and a key to use, the player's own or (where a
     * server offers one) the server's.
     */
    public boolean isActive() {
        return enabled && privacyAccepted && hasKeySource();
    }

    /** Whether translation can work somewhere: an own key, or servers' keys allowed. */
    public boolean hasKeySource() {
        return hasApiKey() || useServerKey;
    }

    /** Whether to use a server's key where one is offered. On by default. */
    public boolean isUseServerKey() {
        return useServerKey;
    }

    public void setUseServerKey(boolean useServerKey) {
        this.useServerKey = useServerKey;
    }

    public boolean isPrivacyAccepted() {
        return privacyAccepted;
    }

    public void setPrivacyAccepted(boolean privacyAccepted) {
        this.privacyAccepted = privacyAccepted;
    }

    public boolean isSetupCompleted() {
        return setupCompleted;
    }

    public void setSetupCompleted(boolean setupCompleted) {
        this.setupCompleted = setupCompleted;
    }

    public boolean isSetupSkipped() {
        return setupSkipped;
    }

    public void setSetupSkipped(boolean setupSkipped) {
        this.setupSkipped = setupSkipped;
    }

    /** Whether the first-run screen should open on the title screen. */
    public boolean shouldShowFirstRun() {
        return !setupCompleted && !setupSkipped;
    }

    public int getMaxWebSockets() {
        return maxWebSockets;
    }

    public void setMaxWebSockets(int maxWebSockets) {
        this.maxWebSockets = Math.max(1, Math.min(maxWebSockets, MAX_WEB_SOCKETS_CAP));
    }

    public float getOriginalAudioVolume() {
        return originalAudioVolume;
    }

    public void setOriginalAudioVolume(float volume) {
        this.originalAudioVolume = Float.isNaN(volume) ? DEFAULT_ORIGINAL_VOLUME : Math.max(0, Math.min(1, volume));
    }

    /** Whether speech already in the target language is repeated by the translation voice. */
    public boolean isRepeatSameLanguage() {
        return repeatSameLanguage;
    }

    public void setRepeatSameLanguage(boolean repeatSameLanguage) {
        this.repeatSameLanguage = repeatSameLanguage;
    }

    /** The Minecraft account playing now (set by the client), or null. My voice is stored per account. */
    public static volatile java.util.function.Supplier<java.util.UUID> account = () -> null;

    /**
     * Whether the player switched on "My voice" (other players with the mod may translate their own voice) for the
     * current notice, with the account that is playing now. Off by default; a switch given for an older notice, by
     * another account sharing this game folder, or saved before switches were tied to an account doesn't count.
     */
    public boolean isSharingMyVoice() {
        java.util.UUID now = account.get();
        return shareMyVoice && shareMyVoiceNotice == ConsentNotice.VERSION
            && now != null && now.toString().equals(shareMyVoiceAccount);
    }

    /** Only the player's own "My voice" switch calls this. On binds it to the current account (stays off without one). */
    public void setSharingMyVoice(boolean on) {
        java.util.UUID now = on ? account.get() : null;
        this.shareMyVoice = now != null;
        this.shareMyVoiceNotice = now != null ? ConsentNotice.VERSION : 0;
        this.shareMyVoiceAccount = now != null ? now.toString() : "";
    }

    /** Gemini keys only use these characters; anything else is a paste error and is never sent. */
    public static boolean isPlausibleKey(String key) {
        // Classic keys look like "AIza…" (39 chars); newer AI Studio keys look like "AQ.…" (with a dot).
        return key != null && key.matches("[A-Za-z0-9_.\\-]{20,200}");
    }

    /** Masks a key for display: only the last four characters stay visible. */
    public static String mask(String key) {
        if (key == null || key.isEmpty()) return "";
        if (key.length() <= 4) return "••••";
        return "••••••••" + key.substring(key.length() - 4);
    }
}
