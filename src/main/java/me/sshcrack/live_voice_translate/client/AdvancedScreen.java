package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.gemini_live_lib.GeminiLiveModels;
import me.sshcrack.live_voice_translate.ModConfig;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings most players never need to change. */
class AdvancedScreen extends LayoutScreen {

    private final ModConfig config = ModConfig.get();

    AdvancedScreen(Screen parent) {
        super(Component.literal("Live Voice Chat Translate: advanced"), parent);
    }

    @Override
    protected void init() {
        super.init();
        rowButton(modelLabel(), b -> {
            config.setModel(GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE.equals(config.getModel())
                ? GeminiLiveModels.GEMINI_3_5_LIVE_TRANSLATE_PREVIEW : GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE);
            b.setMessage(modelLabel());
            save();
        }, "Gemini 4 Live Translate starts translating in under 2 s. Gemini 3.5 is the older, slower preview.");

        AbstractSliderButton volume = new AbstractSliderButton(left(), cursorY, columnWidth(), 20,
            Component.empty(), config.getOriginalAudioVolume()) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.literal("Original voice while translating: " + Math.round(value * 100) + "%"));
            }

            @Override
            protected void applyValue() {
                config.setOriginalAudioVolume((float) value);
            }

            @Override
            public void onRelease(double mouseX, double mouseY) {
                super.onRelease(mouseX, mouseY);
                save();
            }
        };
        volume.setTooltip(Tooltip.create(Component.literal(
            "How loud you still hear the speaker's own voice while their translation runs. 0% = only the translation.")));
        addRenderableWidget(volume);
        cursorY += 24;

        rowButton(maxLabel(), b -> {
            int n = config.getMaxWebSockets() % ModConfig.MAX_WEB_SOCKETS_CAP + 1;
            config.setMaxWebSockets(n);
            b.setMessage(maxLabel());
            save();
        }, "Each translated speaker is one Gemini session and costs money while they talk.");

        rowButton(serverKeyLabel(), b -> {
            config.setUseServerKey(!config.isUseServerKey());
            b.setMessage(serverKeyLabel());
            save();
        }, "Some servers provide translation, so you don't need your own key there (the server pays). The server only "
            + "hands out short-lived tokens. Off: always use your own key.");

        rowButton(repeatLabel(), b -> {
            config.setRepeatSameLanguage(!config.isRepeatSameLanguage());
            b.setMessage(repeatLabel());
            save();
        }, "On: speech already in your language is also spoken by the translation voice. Off: it is left alone.");

        gap(4);
        text("Changes apply immediately and restart running translations.", GRAY);
        bottomButtons(
            Component.literal("Reset to defaults"), (Button.OnPress) b -> {
                config.setModel(ModConfig.DEFAULT_MODEL);
                config.setOriginalAudioVolume(ModConfig.DEFAULT_ORIGINAL_VOLUME);
                config.setMaxWebSockets(ModConfig.MAX_WEB_SOCKETS_CAP);
                config.setRepeatSameLanguage(true);
                config.setUseServerKey(true);
                save();
                minecraft.setScreen(new AdvancedScreen(parent));
            },
            Component.literal("Done"), (Button.OnPress) b -> onClose());
    }

    private Component modelLabel() {
        boolean four = GeminiLiveModels.GEMINI_4_LIVE_TRANSLATE.equals(config.getModel());
        return Component.literal("Model: " + (four ? "Gemini 4 Live Translate (recommended)" : "Gemini 3.5 Live Translate (older)"));
    }

    private Component maxLabel() {
        return Component.literal("Translate at most " + config.getMaxWebSockets() + " player"
            + (config.getMaxWebSockets() == 1 ? "" : "s") + " at once");
    }

    private Component serverKeyLabel() {
        return Component.literal("Use the server's key when it provides one: " + (config.isUseServerKey() ? "On" : "Off"));
    }

    private Component repeatLabel() {
        return Component.literal("Repeat speech already in my language: " + (config.isRepeatSameLanguage() ? "On" : "Off"));
    }

    private void save() {
        String error = ClientUi.saveAndApply(config);
        if (error != null) ClientUi.chat(error);
    }
}
//?}
