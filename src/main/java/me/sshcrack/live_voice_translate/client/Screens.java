package me.sshcrack.live_voice_translate.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Entry points to the setup and settings screens; does nothing on versions without them. */
public final class Screens {

    private Screens() {
    }

    /** The screen behind the "Config" button in the mod list: setup if unfinished, otherwise settings. */
    public static Screen configScreen(Screen parent) {
        //? if >=1.20.1 && <=1.21.1 {
        me.sshcrack.live_voice_translate.ModConfig config = me.sshcrack.live_voice_translate.ModConfig.get();
        if (!config.isSetupCompleted()) return SetupScreen.resume(parent);
        return new SettingsScreen(parent);
        //?} else {
        /*return null;
        *///?}
    }

    public static void openSetup(Screen parent) {
        //? if >=1.20.1 && <=1.21.1 {
        Minecraft.getInstance().setScreen(SetupScreen.resume(parent));
        //?}
    }
}
