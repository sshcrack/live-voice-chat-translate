package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.GeminiKeyCheck;
import me.sshcrack.live_voice_translate.Languages;
import me.sshcrack.live_voice_translate.ModConfig;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.MyVoice;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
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
    /** One-minute screen recording of getting a key (account details blurred). */
    static final String KEY_VIDEO_URL = "https://sshcrack.me/demo/live-voice-translate/api-key-tutorial.mp4";

    enum Page { WELCOME, MY_VOICE, PRIVACY, KEY, FINISH }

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
        if (config().isPrivacyAccepted()) page = config().hasApiKey() || serverProvides() ? Page.FINISH : Page.KEY;
        return new SetupScreen(parent, page);
    }

    private static ModConfig config() {
        return ModConfig.get();
    }

    /** Whether the server we're on offers its key and the player lets the mod use it. */
    private static boolean serverProvides() {
        return config().isUseServerKey() && ServerKeyClient.get().isAvailable();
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
            case FINISH: initFinish(); break;
        }
    }

    private void initWelcome() {
        text(Component.literal("Hear other players in your language").withStyle(ChatFormatting.BOLD), AQUA);
        gap(4);
        text("Players who opted in are translated by Google Gemini. You hear the translation about 2 seconds later, "
            + "from where they stand. Everyone else sounds normal.", WHITE);
        gap(6);
        text(serverProvides() ? "Takes about a minute. This server provides translation, so you don't need an API key here."
            : "Takes about a minute. You'll need a free Gemini API key (unless a server provides one).", GRAY);
        requirement("Simple Voice Chat", "voicechat");
        requirement("Gemini Live Library", "gemini_live_lib");
        bottomButtons(
            Component.literal("Skip for now"), (Button.OnPress) b -> skip(),
            Component.literal("Next"), (Button.OnPress) b -> minecraft.setScreen(go(Page.MY_VOICE)));
    }

    private void requirement(String name, String modId) {
        Optional<String> version = ClientUi.modVersion(modId);
        // Only problems are shown; a complete install needs no extra lines.
        if (!version.isPresent()) text("✖ " + name + " is missing: install it, then restart", RED);
    }

    private void initPrivacy() {
        text(Component.literal("Privacy").withStyle(ChatFormatting.BOLD), GOLD);
        gap(4);
        text("While translation is on, the voices of players who opted in themselves are sent to Google Gemini with "
            + "your key, or the server's if it provides one. Google's terms apply (the free tier may use them to "
            + "improve Google's products).", WHITE);
        gap(2);
        text("Nobody else is ever sent. Nothing is sent until you switch translation on.", WHITE);
        gap(6);
        Button[] toggle = new Button[1];
        toggle[0] = rowButton(privacyLabel(), b -> {
            privacyChecked = !privacyChecked;
            toggle[0].setMessage(privacyLabel());
            nextButton.active = privacyChecked;
        }, "This is about your own use. It doesn't share your voice; that's the My voice switch.");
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
        text(Component.literal("Let others translate your voice? (optional)").withStyle(ChatFormatting.BOLD), AQUA);
        gap(4);
        for (String line : ConsentNotice.TEXT) {
            text(line, WHITE);
            gap(2);
        }
        gap(4);
        Button[] toggle = new Button[1];
        toggle[0] = rowButton(myVoiceLabel(), b -> {
            config.setSharingMyVoice(!config.isSharingMyVoice());
            // Report (and, when switching off, stop locally) before saving re-applies the config.
            MyVoice.report();
            save();
            toggle[0].setMessage(myVoiceLabel());
        }, "Off by default. Not needed to translate others; needs no API key. Also off: "
            + ConsentNotice.withdrawCommand());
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
        text(Component.literal("Your Gemini API key").withStyle(ChatFormatting.BOLD), AQUA);
        gap(4);
        if (serverProvides()) {
            text("✔ This server provides translation: no key needed here. Add your own for other servers.", GREEN);
            gap(2);
        }
        text("1. Open Google AI Studio and sign in   2. Create API key   3. Paste it here", WHITE);
        gap(4);
        int videoW = 96;
        addRenderableWidget(Button.builder(Component.literal("Open " + KEY_URL.replace("https://", "")),
                b -> Util.getPlatform().openUri(KEY_URL))
            .bounds(left(), cursorY, columnWidth() - videoW - 4, 20)
            .tooltip(Tooltip.create(Component.literal("Opens your web browser"))).build());
        addRenderableWidget(Button.builder(Component.literal("▶ How (1 min)"),
                b -> Util.getPlatform().openUri(KEY_VIDEO_URL))
            .bounds(left() + columnWidth() - videoW, cursorY, videoW, 20)
            .tooltip(Tooltip.create(Component.literal("A one-minute video showing these steps. Opens your web browser"))).build());
        cursorY += 24;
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
                if (nextButton != null) nextButton.active = !value.trim().isEmpty() || config.isUseServerKey();
            });
            addRenderableWidget(keyBox);
            addRenderableWidget(Button.builder(Component.literal(showKey ? "Hide" : "Show"), b -> {
                showKey = !showKey;
                b.setMessage(Component.literal(showKey ? "Hide" : "Show"));
            }).bounds(left() + columnWidth() - 60, cursorY, 60, 20).build());
            cursorY += 24;
        }
        rowButton(Component.literal("Test key"), b -> runTest(),
            "Connects to Gemini once to check the key. Sends no audio.");
        statusY = cursorY;
        cursorY += 14;
        text("Free tier available; paid use is about $0.04 per minute of translated speech. The key stays on this computer.", GRAY);
        List<Button> buttons = bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> { storeKey(); minecraft.setScreen(go(Page.PRIVACY)); },
            Component.literal("Skip for now"), (Button.OnPress) b -> { storeKey(); skip(); },
            Component.literal("Next"), (Button.OnPress) b -> { storeKey(); minecraft.setScreen(go(Page.FINISH)); });
        nextButton = buttons.get(2);
        // Without a key translation still works on servers that provide one.
        nextButton.active = !currentKey().isEmpty() || config.isUseServerKey();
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

    private void initFinish() {
        String game = ClientUi.gameLanguage();
        boolean keyOk = testResult != null && testResult.ok() && config.getApiKey().equals(testedKey);
        text(Component.literal("Almost done").withStyle(ChatFormatting.BOLD), AQUA);
        gap(6);
        String configured = config.getConfiguredTargetLanguage();
        rowButton(Component.literal("Translate into: " + Languages.label(config.getTargetLanguage(game))
                + (configured.isEmpty() ? " (game language)" : "") + "  ▸"),
            b -> minecraft.setScreen(new LanguageScreen(this, code -> {
                config.setTargetLanguage(code);
                save();
            })), "Speech in any of the 70+ supported languages is translated into this one.");
        if (!config.hasApiKey()) {
            if (serverProvides()) text("No API key needed: this server provides translation.", GREEN);
            else if (config.isUseServerKey()) text("No API key: translation works only on servers that provide one.", GOLD);
            else text("API key missing: go back and add one.", RED);
        } else if (keyOk) {
            text("API key " + ModConfig.mask(config.getApiKey()) + " ✔ works", GREEN);
        } else {
            text("API key " + ModConfig.mask(config.getApiKey()) + " (not tested)", GOLD);
        }
        text("My voice: " + (config.isSharingMyVoice() ? "others may translate it" : "not translated"), GRAY);
        gap(2);
        text("Later: press V and click the globe.", GRAY);
        cursorY = buttonsY() - 24;
        boolean wasOn = config.isEnabled();
        Button on = rowButton(Component.literal(wasOn ? "Finish, keep translation on" : "Switch translation on")
            .withStyle(ChatFormatting.GREEN), b -> finish(true), null);
        on.active = config.hasKeySource() && config.isPrivacyAccepted();
        bottomButtons(
            Component.literal("Back"), (Button.OnPress) b -> minecraft.setScreen(go(Page.KEY)),
            Component.literal(wasOn ? "Finish, switch it off" : "Finish, leave it off"), (Button.OnPress) b -> finish(false));
    }

    private void finish(boolean enable) {
        config.setSetupCompleted(true);
        config.setSetupSkipped(false);
        config.setEnabled(enable && config.isPrivacyAccepted() && config.hasKeySource());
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
