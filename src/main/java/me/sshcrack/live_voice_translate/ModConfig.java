package me.sshcrack.live_voice_translate;

import me.sshcrack.gemini_live_lib.GeminiLiveModels;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Properties;

/**
 * Settings from {@code config/live_voice_translate.properties}. The API key can also come from the
 * {@code GEMINI_API_KEY} environment variable, which wins over the file.
 *
 * <pre>
 * apiKey=...
 * # gemini-4-live-translate (default) or gemini-3.5-live-translate-preview; "4" and "3.5" also work
 * model=gemini-4-live-translate
 * targetLanguage=en
 * enabled=true
 * maxWebSockets=3
 * originalAudioVolume=0.15
 * </pre>
 */
public class ModConfig {

    public static final String DEFAULT_MODEL = GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE;
    public static final int MAX_WEB_SOCKETS_CAP = 3;

    private static ModConfig INSTANCE;

    private final String apiKey;
    private final String model;
    private final String targetLanguage;
    private final boolean enabled;
    private final int maxWebSockets;
    private final float originalAudioVolume;

    ModConfig(String apiKey, String model, String targetLanguage, boolean enabled, int maxWebSockets, float originalAudioVolume) {
        this.apiKey = apiKey;
        this.model = model;
        this.targetLanguage = targetLanguage;
        this.enabled = enabled && !apiKey.isEmpty();
        this.maxWebSockets = Math.max(1, Math.min(maxWebSockets, MAX_WEB_SOCKETS_CAP));
        this.originalAudioVolume = Math.max(0, Math.min(1, originalAudioVolume));
    }

    /**
     * Maps a configured model name to a {@code models/...} resource name. Short aliases {@code 4} and
     * {@code 3.5} pick the two translate models; any other id is passed through, so a newer model can be
     * tried without a mod update. Blank means the default.
     */
    public static String resolveModel(String configured) {
        if (configured == null || configured.isBlank()) return DEFAULT_MODEL;
        String value = configured.trim();
        switch (value.toLowerCase(Locale.ROOT)) {
            case "4":
            case "gemini-4":
                return GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE;
            case "3.5":
            case "gemini-3.5":
                return GeminiLiveModels.GEMINI_3_5_LIVE_TRANSLATE_PREVIEW;
            default:
                return GeminiLiveModels.resourceName(value);
        }
    }

    /** Builds a config from parsed properties; {@code envApiKey} (may be null) overrides {@code apiKey}. */
    static ModConfig fromProperties(Properties props, String envApiKey) {
        String apiKey = envApiKey != null && !envApiKey.isEmpty() ? envApiKey : props.getProperty("apiKey", "").trim();
        String model = resolveModel(props.getProperty("model"));
        String targetLanguage = props.getProperty("targetLanguage", "en").trim();
        boolean enabled = Boolean.parseBoolean(props.getProperty("enabled", "true").trim());
        int maxWebSockets = MAX_WEB_SOCKETS_CAP;
        try {
            maxWebSockets = Integer.parseInt(props.getProperty("maxWebSockets", String.valueOf(MAX_WEB_SOCKETS_CAP)).trim());
        } catch (NumberFormatException e) {
            LiveVoiceTranslate.LOGGER.warn("Invalid maxWebSockets value in config, using default of {}", MAX_WEB_SOCKETS_CAP);
        }
        float originalAudioVolume = 0.15f;
        try {
            originalAudioVolume = Float.parseFloat(props.getProperty("originalAudioVolume", "0.15").trim());
        } catch (NumberFormatException e) {
            LiveVoiceTranslate.LOGGER.warn("Invalid originalAudioVolume value in config, using default of 0.15");
        }
        return new ModConfig(apiKey, model, targetLanguage, enabled, maxWebSockets, originalAudioVolume);
    }

    public static synchronized ModConfig load() {
        if (INSTANCE != null) {
            return INSTANCE;
        }

        String configDir = System.getProperty("live_voice_translate.config_dir", "config");
        Path configPath = Paths.get(configDir, LiveVoiceTranslate.MOD_ID + ".properties");
        Properties props = new Properties();
        if (Files.exists(configPath)) {
            try (InputStream in = Files.newInputStream(configPath)) {
                props.load(in);
            } catch (IOException e) {
                LiveVoiceTranslate.LOGGER.error("Failed to load config from {}", configPath, e);
            }
        }

        INSTANCE = fromProperties(props, System.getenv("GEMINI_API_KEY"));
        if (INSTANCE.apiKey.isEmpty()) {
            LiveVoiceTranslate.LOGGER.warn(
                "No GEMINI_API_KEY env var and no apiKey in {}. Translation will be disabled.", configPath);
        }
        return INSTANCE;
    }

    public static synchronized ModConfig get() {
        if (INSTANCE == null) {
            return load();
        }
        return INSTANCE;
    }

    public String getApiKey() {
        return apiKey;
    }

    /** The Live API model as a {@code models/...} resource name. */
    public String getModel() {
        return model;
    }

    public String getTargetLanguage() {
        return targetLanguage;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getMaxWebSockets() {
        return maxWebSockets;
    }

    public float getOriginalAudioVolume() {
        return originalAudioVolume;
    }
}
