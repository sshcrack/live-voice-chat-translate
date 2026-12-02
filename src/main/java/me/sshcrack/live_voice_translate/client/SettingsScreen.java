package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.Languages;
import me.sshcrack.live_voice_translate.ModConfig;
import me.sshcrack.live_voice_translate.TranslationManager;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.SpeakerConsent;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings after setup: on/off, live status and errors, language, key, advanced. */
public class SettingsScreen extends LayoutScreen {

    private final ModConfig config = ModConfig.get();
    private int statusY;
    private String saveError;

    public SettingsScreen(Screen parent) {
        super(Component.literal("Live Voice Chat Translate"), parent);
    }

    @Override
    protected void init() {
        super.init();
        rowButton(toggleLabel(), b -> toggle(), "Translate other players' voice chat into your language.");
        statusY = cursorY;
        cursorY += 34;
        String game = ClientUi.gameLanguage();
        rowButton(Component.literal("Language: " + Languages.label(config.getTargetLanguage(game))),
            b -> minecraft.setScreen(new LanguageScreen(this, code -> {
                config.setTargetLanguage(code);
                save();
            })), "The language you want to hear.");
        String keyText = config.hasApiKey() ? ModConfig.mask(config.getApiKey()) : "not set";
        rowButton(Component.literal("API key: " + keyText + "  (change / test)"),
            b -> minecraft.setScreen(new SetupScreen(this, SetupScreen.Page.KEY)), null);
        myVoiceButton();
        rowButton(Component.literal("Advanced settings..."), b -> minecraft.setScreen(new AdvancedScreen(this)), null);
        rowButton(Component.literal("Run setup again"), b -> minecraft.setScreen(new SetupScreen(this, SetupScreen.Page.WELCOME)),
            "Shows the explanation and privacy notice again.");
        bottomButtons(Component.literal("Done"), (Button.OnPress) b -> onClose());
    }

    /** The player's own consent for their own voice; decided on the server with /voicetranslate consent. */
    private void myVoiceButton() {
        SpeakerConsent.Snapshot snapshot = SpeakerConsent.get().snapshot();
        if (minecraft.player == null || snapshot.support != SpeakerConsent.Support.SUPPORTED) {
            Button b = rowButton(Component.literal("My voice: decide on a server with this mod"), x -> { },
                "Whether other players may translate your voice. You decide on each server with "
                    + ConsentNotice.noticeCommand() + ".");
            b.active = false;
            return;
        }
        if (SpeakerConsent.get().allows(minecraft.player.getUUID())) {
            rowButton(Component.literal("My voice: others may translate it (withdraw)"), b -> {
                minecraft.player.connection.sendCommand(ConsentNotice.withdrawCommand().substring(1));
                onClose();
            }, "Stops translation of your voice on this server right away.");
        } else {
            rowButton(Component.literal("My voice: not translated (read notice / opt in)"), b -> {
                minecraft.player.connection.sendCommand(ConsentNotice.noticeCommand().substring(1));
                onClose();
            }, "Shows the server's notice in chat, where you can agree for your own voice.");
        }
    }

    private Component toggleLabel() {
        return config.isEnabled()
            ? Component.literal("Translation: ON").withStyle(ChatFormatting.GREEN)
            : Component.literal("Translation: OFF (click to switch on)").withStyle(ChatFormatting.YELLOW);
    }

    private void toggle() {
        if (!config.isEnabled() && (!config.isPrivacyAccepted() || !config.hasApiKey())) {
            // Can't switch on without the notice and a key: finish setup first.
            minecraft.setScreen(SetupScreen.resume(this));
            return;
        }
        config.setEnabled(!config.isEnabled());
        save();
        rebuildWidgets();
    }

    private void save() {
        saveError = ClientUi.saveAndApply(config);
    }

    @Override
    protected void renderExtra(GuiGraphics graphics, int mouseX, int mouseY) {
        TranslationManager.Status status = TranslationManager.get().status();
        int color;
        String line;
        switch (status.state) {
            case OFF:
                color = GRAY;
                line = config.isActive() ? "Off." : config.isEnabled() ? "Off: finish setup (privacy notice and API key) first."
                    : "Off. Nothing is sent to Google.";
                break;
            case NO_VOICE_CHAT:
                color = GOLD;
                line = "On, waiting for voice chat: join a world or server where Simple Voice Chat is connected.";
                break;
            case NO_CONSENT_SUPPORT:
                color = GOLD;
                line = status.consentSupport == SpeakerConsent.Support.UNVERIFIED_IDENTITIES
                    ? "On, but this offline-mode server can't verify speakers: nobody is translated."
                    : status.consentSupport == SpeakerConsent.Support.INCOMPATIBLE
                    ? "On, but the server's mod version differs: nobody is translated."
                    : "On, but this server doesn't run the mod, so nobody can opt in: nobody is translated.";
                break;
            case READY:
                color = status.consentingSpeakers == 0 ? GOLD : GREEN;
                line = status.consentingSpeakers == 0
                    ? "On, but nobody on this server has opted in to translation yet."
                    : "On and ready: " + status.consentingSpeakers + " player" + (status.consentingSpeakers == 1 ? "" : "s")
                    + " on this server opted in to translation.";
                break;
            case TRANSLATING:
                color = GREEN;
                line = "On: translating " + status.activeSessions + " player" + (status.activeSessions == 1 ? "" : "s")
                    + (status.waitingSpeakers > 0 ? " (" + status.waitingSpeakers + " waiting)" : "") + ".";
                break;
            default:
                color = RED;
                line = "Problem: " + (status.error != null ? status.error.message() : "unknown error");
        }
        drawLine(graphics, Component.literal("Status: " + line), statusY, color);
        if (saveError != null) {
            drawLine(graphics, Component.literal(saveError), statusY + 20, RED);
        } else if (status.error != null && status.state != TranslationManager.State.ERROR) {
            drawLine(graphics, Component.literal("Last problem: " + status.error.message()), statusY + 20, GRAY);
        }
    }
}
//?}
