package me.sshcrack.live_voice_translate.serverkey;

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.ModConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

/**
 * Server settings for server-provided translation, in {@code config/live_voice_translate-server.properties}. The
 * {@code LIVE_VOICE_TRANSLATE_SERVER_API_KEY} environment variable, if set, is used instead of the file's key.
 */
public final class ServerKeyConfig {

    public static final String ENV = "LIVE_VOICE_TRANSLATE_SERVER_API_KEY";
    public static final int DEFAULT_TOKENS_PER_PLAYER_PER_HOUR = 200;

    static final String TEMPLATE = String.join("\n",
        "# Live Voice Chat Translate: server-provided translation.",
        "#",
        "# Put a Gemini API key here (https://aistudio.google.com/apikey) so players with the mod can translate on this",
        "# server without their own key. Players never receive the key: for every translation the server gives the",
        "# player's mod a short-lived, single-use token that only works for translating into their language.",
        "# Usage is billed to this key (paid tier: about $0.04 per minute of translated speech, per listener).",
        "# Players who have their own key can still choose to use it instead (Advanced settings).",
        "# The environment variable " + ENV + " overrides this value. Reload: /voicetranslate serverkey reload",
        "apiKey=",
        "",
        "# Most tokens one player can get per hour. Each time someone starts talking, every listener needs one",
        "# (and another about every 10 minutes while they keep talking).",
        "tokensPerPlayerPerHour=" + DEFAULT_TOKENS_PER_PLAYER_PER_HOUR,
        "");

    public final String apiKey;
    public final int tokensPerPlayerPerHour;
    public final boolean fromEnvironment;

    ServerKeyConfig(String apiKey, int tokensPerPlayerPerHour, boolean fromEnvironment) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.tokensPerPlayerPerHour = Math.max(1, tokensPerPlayerPerHour);
        this.fromEnvironment = fromEnvironment;
    }

    public static ServerKeyConfig none() {
        return new ServerKeyConfig("", DEFAULT_TOKENS_PER_PLAYER_PER_HOUR, false);
    }

    /** Whether a usable key is configured. */
    public boolean hasKey() {
        return ModConfig.isPlausibleKey(apiKey);
    }

    static Path defaultPath() {
        String configDir = System.getProperty("live_voice_translate.config_dir", "config");
        return Paths.get(configDir, LiveVoiceTranslate.MOD_ID + "-server.properties");
    }

    public static ServerKeyConfig load() {
        return load(defaultPath(), System.getenv(ENV));
    }

    /** Reads the file, writing the commented template first if there is none. Never logs the key. */
    static ServerKeyConfig load(Path path, String envKey) {
        Properties props = new Properties();
        try {
            if (!Files.exists(path)) writeTemplate(path);
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            }
        } catch (IOException | IllegalArgumentException e) {
            LiveVoiceTranslate.LOGGER.warn("[ServerKey] Could not read {} ({}); server-provided translation is off",
                path, e.getClass().getSimpleName());
            return none();
        }
        int perHour = DEFAULT_TOKENS_PER_PLAYER_PER_HOUR;
        try {
            perHour = Integer.parseInt(props.getProperty("tokensPerPlayerPerHour", String.valueOf(perHour)).trim());
        } catch (NumberFormatException e) {
            LiveVoiceTranslate.LOGGER.warn("[ServerKey] Invalid tokensPerPlayerPerHour, using {}", perHour);
        }
        boolean env = envKey != null && !envKey.trim().isEmpty();
        ServerKeyConfig config = new ServerKeyConfig(env ? envKey : props.getProperty("apiKey", ""), perHour, env);
        if (!config.apiKey.isEmpty() && !config.hasKey()) {
            LiveVoiceTranslate.LOGGER.warn("[ServerKey] The configured API key doesn't look like a Gemini key (spaces or "
                + "other characters?); server-provided translation is off");
        }
        return config;
    }

    private static void writeTemplate(Path path) throws IOException {
        Path dir = path.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Files.write(path, TEMPLATE.getBytes(StandardCharsets.ISO_8859_1));
        try {
            // It will hold an API key.
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
        }
    }
}
