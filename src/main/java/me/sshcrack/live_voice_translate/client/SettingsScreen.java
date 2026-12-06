package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.Languages;
import me.sshcrack.live_voice_translate.ModConfig;
import me.sshcrack.live_voice_translate.TranslationManager;
import me.sshcrack.live_voice_translate.consent.MyVoice;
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
        if (TranslationManager.get().isUsingServerKey()) keyText += ", using the server's";
        rowButton(Component.literal("API key: " + keyText + "  (change / test)"),
            b -> minecraft.setScreen(new SetupScreen(this, SetupScreen.Page.KEY)), null);
        myVoiceButton();
        rowButton(Component.literal("Advanced settings..."), b -> minecraft.setScreen(new AdvancedScreen(this)), null);
        rowButton(Component.literal("Run setup again"), b -> minecraft.setScreen(new SetupScreen(this, SetupScreen.Page.WELCOME)),
            "Shows the explanation and privacy notice again.");
        bottomButtons(Component.literal("Done"), (Button.OnPress) b -> onClose());
    }

    /** The player's own switch for their own voice. Turning it on shows the notice first; off is immediate. */
    private void myVoiceButton() {
        if (!config.isSharingMyVoice()) {
            rowButton(Component.literal("My voice: not translated (switch on...)"),
                b -> minecraft.setScreen(new SetupScreen(this, SetupScreen.Page.MY_VOICE)),
                "Shows what it means first. Only your own voice; off by default.");
            return;
        }
        String where;
        SpeakerConsent.Snapshot snapshot = SpeakerConsent.get().snapshot();
        if (minecraft.player == null) where = "applies on servers with the mod";
        else if (SpeakerConsent.get().allows(minecraft.player.getUUID())) where = "active on this server";
        else if (snapshot.support == SpeakerConsent.Support.SUPPORTED) where = "not confirmed by this server";
        else where = "not available on this server";
        rowButton(Component.literal("My voice: shared, " + where + " (switch off)"), b -> {
            config.setSharingMyVoice(false);
            // Stop first: saving re-applies the config and restarts sessions, which must not reopen this voice.
            MyVoice.report();
            save();
            rebuildWidgets();
        }, "Stops translation of your voice right away.");
    }

    private Component toggleLabel() {
        return config.isEnabled()
            ? Component.literal("Translation: ON").withStyle(ChatFormatting.GREEN)
            : Component.literal("Translation: OFF (click to switch on)").withStyle(ChatFormatting.YELLOW);
    }

    private void toggle() {
        if (!config.isEnabled() && (!config.isPrivacyAccepted() || !config.hasKeySource())) {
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
            case NO_KEY:
                color = GOLD;
                line = "On, but you have no API key and this server doesn't provide one: add a key to translate here.";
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
