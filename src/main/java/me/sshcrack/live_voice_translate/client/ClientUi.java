package me.sshcrack.live_voice_translate.client;

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.ModConfig;
import me.sshcrack.live_voice_translate.TranslationManager;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.util.Optional;

/** Client-side wiring: applies the config, shows notices in chat and opens the first-run setup. */
public final class ClientUi {

    /** Whether this Minecraft version has the setup and settings screens. */
    public static final boolean HAS_SCREENS = hasScreens();

    private static volatile boolean firstRunShown;

    private ClientUi() {
    }

    private static boolean hasScreens() {
        //? if >=1.20.1 && <=1.21.1 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    public static void init() {
        ModConfig config = ModConfig.load();
        applyConfig(config);
        TranslationManager.notifier = ClientUi::chat;
        TranslationManager.voiceChatNotice = ClientUi::onVoiceChatConnected;
        me.sshcrack.live_voice_translate.consent.MyVoice.notifier = ClientUi::chat;
        me.sshcrack.live_voice_translate.consent.MyVoice.self = () -> {
            net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
            return player == null ? null : player.getUUID();
        };
        // My voice belongs to the account that switched it on, not to the game folder.
        ModConfig.account = () -> net.minecraft.client.Minecraft.getInstance().getUser().getProfileId();
        if (HAS_SCREENS) startFirstRunWatcher();
    }

    /** The game's language setting, e.g. {@code de_de}. */
    public static String gameLanguage() {
        try {
            //? if >=1.19.4 {
            return Minecraft.getInstance().getLanguageManager().getSelected();
            //?} else {
            /*return Minecraft.getInstance().getLanguageManager().getSelected().getCode();
            *///?}
        } catch (RuntimeException e) {
            return "en_us";
        }
    }

    /** Restarts translation with the current settings. */
    public static void applyConfig(ModConfig config) {
        TranslationManager.get().reload(config, gameLanguage());
    }

    /** Saves and applies. Returns an error message, or null on success. */
    public static String saveAndApply(ModConfig config) {
        String error = null;
        try {
            config.save();
        } catch (IOException e) {
            LiveVoiceTranslate.LOGGER.error("Could not save settings: {}", e.toString());
            error = "Could not save settings: " + e.getClass().getSimpleName();
        }
        applyConfig(config);
        return error;
    }

    public static Optional<String> modVersion(String modId) {
        try {
            //? if fabric {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(modId)
                .map(c -> c.getMetadata().getVersion().getFriendlyString());
            //?} else if neoforge {
            /*return net.neoforged.fml.ModList.get().getModContainerById(modId)
                .map(c -> c.getModInfo().getVersion().toString());
            *///?} else {
            /*return net.minecraftforge.fml.ModList.get().getModContainerById(modId)
                .map(c -> c.getModInfo().getVersion().toString());
            *///?}
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Shows a line in chat, prefixed with the mod name. Safe to call from any thread. */
    public static void chat(String message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            //? if >=26 {
            /*LiveVoiceTranslate.LOGGER.info("[notice] {}", message);
            *///?} else if >=1.19 {
            mc.gui.getChat().addMessage(net.minecraft.network.chat.Component.literal("[Live Translate] ")
                .withStyle(net.minecraft.ChatFormatting.AQUA)
                .append(net.minecraft.network.chat.Component.literal(message).withStyle(net.minecraft.ChatFormatting.WHITE)));
            //?} else {
            /*mc.gui.getChat().addMessage(new net.minecraft.network.chat.TextComponent("[Live Translate] " + message));
            *///?}
        });
    }

    private static void onVoiceChatConnected() {
        ModConfig config = ModConfig.get();
        if (config.isActive()) {
            chat("Translating voice chat into " + me.sshcrack.live_voice_translate.Languages.label(config.getTargetLanguage(gameLanguage()))
                + ", only for players who opted in themselves (their voices are sent to Google Gemini). Others are never sent.");
        }
    }

    /**
     * Opens the setup the first time the player is in game with no screen open, after Simple Voice Chat's own
     * onboarding (which runs when joining) has finished, so the two setups follow each other.
     */
    private static void startFirstRunWatcher() {
        Thread thread = new Thread(() -> {
            try {
                while (!firstRunShown) {
                    Thread.sleep(500);
                    if (!ModConfig.get().shouldShowFirstRun()) return;
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null || mc.screen != null || voiceChatOnboarding()) continue;
                    mc.execute(() -> {
                        if (firstRunShown || mc.player == null || mc.screen != null || voiceChatOnboarding()) return;
                        firstRunShown = true;
                        LiveVoiceTranslate.LOGGER.info("Opening first-run setup");
                        Screens.openSetup(null);
                    });
                }
            } catch (InterruptedException ignored) {
            }
        }, "LiveVoiceTranslate-FirstRun");
        thread.setDaemon(true);
        thread.start();
    }

    /** Whether Simple Voice Chat's onboarding is still due; false if that can't be read. */
    private static boolean voiceChatOnboarding() {
        try {
            Object due = Class.forName("de.maxhenkel.voicechat.gui.onboarding.OnboardingManager").getMethod("isOnboarding").invoke(null);
            return Boolean.TRUE.equals(due);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }
}
