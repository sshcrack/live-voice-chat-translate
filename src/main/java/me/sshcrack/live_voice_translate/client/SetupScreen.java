package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.GeminiKeyCheck;
import me.sshcrack.live_voice_translate.Languages;
import me.sshcrack.live_voice_translate.ModConfig;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.MyVoice;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Optional;

/**
 * First-run setup: what the mod does, the optional "My voice" switch (speaker side, needs no key and no listener
 * notice), the privacy notice for translating others, the API key (with a test), the language, then an explicit
 * choice to switch translation on. Every page can be skipped; the next visit resumes where it stopped.
 * Nothing is sent to Google before the player presses "Test key" (after accepting the notice) or switches
 * translation on.
 */
public class SetupScreen extends LayoutScreen {

    static final String KEY_URL = "https://aistudio.google.com/apikey";

    enum Page { WELCOME, MY_VOICE, PRIVACY, KEY, LANGUAGE, FINISH }

    /** Result of the last key test in this game session; the key it was for, so edits invalidate it. */
    static String testedKey;
    static GeminiKeyCheck.Result testResult;

    private final Page page;
    private final ModConfig config = ModConfig.get();

    private EditBox keyBox;
    private boolean showKey;
    private boolean testing;
    private String keyDraft;
    private boolean privacyChecked;
    private Button nextButton;
    private int statusY;

    SetupScreen(Screen parent, Page page) {
        this(parent, page, null);
    }

    private SetupScreen(Screen parent, Page page, String keyDraft) {
        super(Component.literal("Live Voice Chat Translate: setup (" + (page.ordinal() + 1) + "/" + Page.values().length + ")"), parent);
        this.page = page;
        this.keyDraft = keyDraft;
        this.privacyChecked = config.isPrivacyAccepted();
    }

    /** Opens setup at the first step that isn't done yet. */
    static SetupScreen resume(Screen parent) {
        Page page = Page.WELCOME;
        if (config().isPrivacyAccepted()) page = config().hasApiKey() ? Page.LANGUAGE : Page.KEY;
        return new SetupScreen(parent, page);
    }

    private static ModConfig config() {
        return ModConfig.get();
    }

    @Override
    protected boolean onboardingStyle() {
        return true;
    }

    private SetupScreen go(Page target) {
        return new SetupScreen(parent, target, target == Page.KEY ? keyDraft : null);
    }

    @Override
    protected void init() {
        super.init();
        switch (page) {
            case WELCOME: initWelcome(); break;
            case PRIVACY: initPrivacy(); break;
            case MY_VOICE: initMyVoice(); break;
            case KEY: initKey(); break;
            case LANGUAGE: initLanguage(); break;
            case FINISH: initFinish(); break;
        }
    }

    private void initWelcome() {
        text("Hear other players in your language.", AQUA);
        gap(2);
        text("When a player who agreed to be translated talks in voice chat, their voice is translated by Google "
            + "Gemini and you hear the translation about 2 seconds later, from where they stand.", WHITE);
        gap(2);
        text("Players who haven't agreed themselves are never translated: you hear them normally and nothing of "
            + "theirs is sent anywhere. Only you hear the translation.", WHITE);
        gap(2);
        text("Optional: allow other players with this mod to translate your own voice (off unless you switch it on).", WHITE);
        gap(6);
        text("You need:", GOLD);
        requirement("Simple Voice Chat", "voicechat");
        requirement("Gemini Live Library", "gemini_live_lib");
        text("  • Simple Voice Chat set up in game (press V once), or it plays no voices", WHITE);
        text("  • a server running this mod too; speakers need the mod and \"My voice\" switched on", WHITE);
        text("  • your own Gemini API key from Google AI Studio (setup shows how)", WHITE);
        bottomButtons(
            Component.literal("Skip for now"), (Button.OnPress) b -> skip(),
            Component.literal("Next"), (Button.OnPress) b -> minecraft.setScreen(go(Page.MY_VOICE)));
    }

    private void requirement(String name, String modId) {
        Optional<String> version = ClientUi.modVersion(modId);
        if (version.isPresent()) {
            text("  ✔ " + name + " " + version.get() + " is installed", GREEN);
        } else {
            text("  ✖ " + name + " is missing: install it, then restart", RED);
        }
    }

    private void initPrivacy() {
        text(Component.literal("⚠ Privacy: voices are sent to Google, only with the speaker's consent")
            .withStyle(ChatFormatting.BOLD), GOLD);
        gap(4);
        text("While translation is on, the voice chat audio of players who have this mod and switched on \"My voice\" "
            + "themselves is sent to Google's Gemini API with your API key. Google's terms for your key apply; on the "
            + "free tier Google may use the audio to improve its products.", WHITE);
        gap(2);
        text("You can't agree for anyone else, and this checkbox doesn't share your own voice. Players without the "
            + "mod or with My voice off are never sent; on servers without this mod nobody is translated.", WHITE);
        gap(2);
        text("Nothing is sent until you switch translation on at the end of setup. Switch it off any time: "
            + "Mods > Live Voice Chat Translate > Config.", GRAY);
        gap(6);
        Button[] toggle = new Button[1];
        toggle[0] = rowButton(privacyLabel(), b -> {
            privacyChecked = !privacyChecked;
            toggle[0].setMessage(privacyLabel());
            nextButton.active = privacyChecked;
        }, null);
        List<Button> buttons = bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> minecraft.setScreen(go(Page.MY_VOICE)),
            Component.literal("Skip for now"), (Button.OnPress) b -> skip(),
            Component.literal("Next"), (Button.OnPress) b -> {
                config.setPrivacyAccepted(true);
                save();
                minecraft.setScreen(go(Page.KEY));
            });
        nextButton = buttons.get(2);
        nextButton.active = privacyChecked;
    }

    /** The player's own, optional consent for their own voice. Off unless they switch it on here or in settings. */
    private void initMyVoice() {
        text(Component.literal("My voice (optional)").withStyle(ChatFormatting.BOLD), AQUA);
        gap(2);
        for (String line : ConsentNotice.TEXT) {
            text(line, WHITE);
            gap(1);
        }
        gap(3);
        Button[] toggle = new Button[1];
        toggle[0] = rowButton(myVoiceLabel(), b -> {
            config.setSharingMyVoice(!config.isSharingMyVoice());
            // Report (and, when switching off, stop locally) before saving re-applies the config.
            MyVoice.report();
            save();
            toggle[0].setMessage(myVoiceLabel());
        }, null);
        text("Off by default. Not needed to translate others, and doesn't need an API key.", GRAY);
        if (config.isSetupCompleted()) {
            // Opened from the settings screen.
            bottomButtons(Component.literal("Done"), (Button.OnPress) b -> minecraft.setScreen(parent));
            return;
        }
        bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> minecraft.setScreen(go(Page.WELCOME)),
            // Speakers who don't want to translate others can stop here; the switch is already saved.
            Component.literal("Done for now"), (Button.OnPress) b -> skip(),
            Component.literal("Next"), (Button.OnPress) b -> minecraft.setScreen(go(Page.PRIVACY)));
    }

    private Component myVoiceLabel() {
        return Component.literal((config.isSharingMyVoice() ? "[✔] " : "[  ] ") + "Let other players with this mod translate my voice");
    }

    private Component privacyLabel() {
        return Component.literal((privacyChecked ? "[✔] " : "[  ] ") + "I understand (this is about my own use)");
    }

    private void initKey() {
        text("Translation uses your own Gemini API key, so usage counts against your Google account: "
            + "about $0.04 per minute of translated speech on the paid tier; the free tier has limits.", WHITE);
        gap(2);
        text("1. Open Google AI Studio and sign in.", WHITE);
        text("2. Create an API key and copy it.", WHITE);
        text("3. Paste it below (Ctrl+V) and press Test key.", WHITE);
        gap(4);
        rowButton(Component.literal("Open " + KEY_URL.replace("https://", "") + " in your browser"),
            b -> Util.getPlatform().openUri(KEY_URL), "Opens your web browser");
        if (config.isApiKeyFromEnvironment()) {
            text("Using the key from the GEMINI_API_KEY environment variable: " + ModConfig.mask(config.getApiKey()), GREEN);
            gap(4);
        } else {
            keyBox = new EditBox(font, left(), cursorY, columnWidth() - 64, 20, Component.literal("API key"));
            keyBox.setMaxLength(256);
            keyBox.setHint(Component.literal("Paste your API key here").withStyle(ChatFormatting.DARK_GRAY));
            keyBox.setValue(keyDraft != null ? keyDraft : config.getStoredApiKey());
            keyBox.setFormatter(this::formatKey);
            keyBox.setResponder(value -> {
                keyDraft = value;
                if (nextButton != null) nextButton.active = !value.trim().isEmpty();
            });
            addRenderableWidget(keyBox);
            addRenderableWidget(Button.builder(Component.literal(showKey ? "Hide" : "Show"), b -> {
                showKey = !showKey;
                b.setMessage(Component.literal(showKey ? "Hide" : "Show"));
            }).bounds(left() + columnWidth() - 60, cursorY, 60, 20).build());
            cursorY += 24;
            text("Stored only on this computer (config/live_voice_translate.properties), never written to logs.", GRAY);
            gap(4);
        }
        rowButton(Component.literal("Test key"), b -> runTest(),
            "Connects to Gemini once to check the key. Sends no audio.");
        statusY = cursorY;
        List<Button> buttons = bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> { storeKey(); minecraft.setScreen(go(Page.PRIVACY)); },
            Component.literal("Skip for now"), (Button.OnPress) b -> { storeKey(); skip(); },
            Component.literal("Next"), (Button.OnPress) b -> { storeKey(); minecraft.setScreen(go(Page.LANGUAGE)); });
        nextButton = buttons.get(2);
        nextButton.active = !currentKey().isEmpty();
    }

    private FormattedCharSequence formatKey(String text, Integer offset) {
        String shown = showKey ? text : repeat('•', text.length());
        return FormattedCharSequence.forward(shown, Style.EMPTY);
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private String currentKey() {
        if (keyBox == null) return config.getApiKey();
        return keyBox.getValue().trim();
    }

    private void storeKey() {
        if (keyBox == null) return;
        String key = keyBox.getValue().trim();
        if (!key.equals(config.getStoredApiKey())) {
            config.setApiKey(key);
            save();
        }
    }

    private void runTest() {
        String key = currentKey();
        if (key.isEmpty() || testing) return;
        storeKey();
        testing = true;
        testResult = null;
        String language = config.getTargetLanguage(ClientUi.gameLanguage());
        GeminiKeyCheck.check(key, config.getModel(), language).thenAccept(result -> minecraft.execute(() -> {
            testing = false;
            testedKey = key;
            testResult = result;
        }));
    }

    @Override
    protected void renderExtra(GuiGraphics graphics, int mouseX, int mouseY) {
        if (page != Page.KEY) return;
        if (testing) {
            drawLine(graphics, Component.literal("Testing... (one short connection to Gemini, no audio)"), statusY, GRAY);
        } else if (testResult != null && currentKey().equals(testedKey)) {
            if (testResult.ok()) {
                drawLine(graphics, Component.literal("✔ Key works (" + testResult.millis + " ms)."), statusY, GREEN);
            } else {
                drawLine(graphics, Component.literal("✖ " + testResult.error.message()
                    + (testResult.error.detail.isEmpty() ? "" : " [" + testResult.error.detail + "]")), statusY, RED);
            }
        }
    }

    private void initLanguage() {
        String game = ClientUi.gameLanguage();
        text("Translate other players into:", WHITE);
        gap(2);
        String configured = config.getConfiguredTargetLanguage();
        String effective = config.getTargetLanguage(game);
        text(Component.literal("  " + Languages.label(effective)).withStyle(ChatFormatting.BOLD), AQUA);
        text(configured.isEmpty() ? "  (follows your game language)" : "  (chosen by you)", GRAY);
        gap(6);
        rowButton(Component.literal("Choose another language..."),
            b -> minecraft.setScreen(new LanguageScreen(this, code -> {
                config.setTargetLanguage(code);
                save();
            })), null);
        if (!configured.isEmpty()) {
            rowButton(Component.literal("Use my game language (" + Languages.label(Languages.fromMinecraft(game)) + ")"), b -> {
                config.setTargetLanguage("");
                save();
                minecraft.setScreen(go(Page.LANGUAGE));
            }, null);
        }
        gap(2);
        text("Speech is translated from any of the 70+ supported languages; you don't need to set the speakers' language.", GRAY);
        bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> minecraft.setScreen(go(Page.KEY)),
            Component.literal("Skip for now"), (Button.OnPress) b -> skip(),
            Component.literal("Next"), (Button.OnPress) b -> minecraft.setScreen(go(Page.FINISH)));
    }

    private void initFinish() {
        String game = ClientUi.gameLanguage();
        boolean keyOk = testResult != null && testResult.ok() && config.getApiKey().equals(testedKey);
        text("Summary", GOLD);
        text("  Language: " + Languages.label(config.getTargetLanguage(game)), WHITE);
        text("  My voice: " + (config.isSharingMyVoice() ? "others with the mod may translate it" : "not translated"), WHITE);
        if (!config.hasApiKey()) {
            text("  API key: missing. Go back and add one.", RED);
        } else if (keyOk) {
            text("  API key: " + ModConfig.mask(config.getApiKey()) + "  ✔ tested", GREEN);
        } else {
            text("  API key: " + ModConfig.mask(config.getApiKey()) + "  (not tested; go back and press Test key)", GOLD);
        }
        gap(4);
        text("When translation is on:", GOLD);
        text("  • A player who opted in talks: you hear them quieter, then the translation ~2 s later.", WHITE);
        text("  • Up to " + config.getMaxWebSockets() + " players are translated at once; others sound normal until a slot frees up.", WHITE);
        text("  • Players who didn't opt in sound normal and are never sent to Google.", WHITE);
        gap(4);
        text("Change this later: press V and click the globe, or Mods > Live Voice Chat Translate > Config.", GRAY);
        cursorY = buttonsY() - 24;
        boolean wasOn = config.isEnabled();
        Button on = rowButton(Component.literal(wasOn ? "Finish, keep translation on" : "Switch translation on")
            .withStyle(ChatFormatting.GREEN), b -> finish(true), null);
        on.active = config.hasApiKey() && config.isPrivacyAccepted();
        bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> minecraft.setScreen(go(Page.LANGUAGE)),
            Component.literal("Advanced..."), (Button.OnPress) b -> minecraft.setScreen(new AdvancedScreen(this)),
            Component.literal(wasOn ? "Finish, switch it off" : "Finish, leave it off"), (Button.OnPress) b -> finish(false));
    }

    private void finish(boolean enable) {
        config.setSetupCompleted(true);
        config.setSetupSkipped(false);
        config.setEnabled(enable && config.isPrivacyAccepted() && config.hasApiKey());
        save();
        minecraft.setScreen(new SettingsScreen(parent));
    }

    /** "Skip for now": don't open automatically again; the Config button resumes. */
    private void skip() {
        config.setSetupSkipped(true);
        save();
        minecraft.setScreen(parent);
    }

    private void save() {
        String error = ClientUi.saveAndApply(config);
        if (error != null) ClientUi.chat(error);
    }

    @Override
    public void onClose() {
        // Escape behaves like "Skip for now", keeping what was entered.
        storeKey();
        skip();
    }
}
//?}
