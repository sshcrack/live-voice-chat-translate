package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.TranslationManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.function.Consumer;

/**
 * Hooks into the Simple Voice Chat experience: a globe next to the name of players whose voice is translated for you
 * (bright while a translation is running), and a globe button in Simple Voice Chat's own screen (V) that opens this
 * mod's settings, so everything voice related is in one place. Simple Voice Chat's screen is recognised by class
 * name and positioned through its public getters; if that ever changes, the button is simply not added.
 */
public final class VoiceChatUi {

    //? if >=1.21 {
    private static final ResourceLocation FONT = ResourceLocation.fromNamespaceAndPath(LiveVoiceTranslate.MOD_ID, "icons");
    //?} else {
    /*private static final ResourceLocation FONT = new ResourceLocation(LiveVoiceTranslate.MOD_ID, "icons");
    *///?}
    static final String GLOBE_CHAR = "";
    private static final String SVC_SCREEN = "de.maxhenkel.voicechat.gui.VoiceChatScreen";

    private VoiceChatUi() {
    }

    /** The globe icon as text, e.g. for buttons and name tags. */
    public static Component globe(ChatFormatting color) {
        return Component.literal(GLOBE_CHAR).withStyle(Style.EMPTY.withFont(FONT).withColor(color));
    }

    /** Name tag content with a globe appended if this player's voice is translated for you. */
    public static Component decorateNameTag(Entity entity, Component content) {
        if (!(entity instanceof Player) || entity == Minecraft.getInstance().player) return content;
        TranslationManager tm = TranslationManager.get();
        if (!tm.wouldTranslate(entity.getUUID())) return content;
        ChatFormatting color = tm.isTranslating(entity.getUUID()) ? ChatFormatting.AQUA : ChatFormatting.GRAY;
        return content.copy().append(Component.literal(" ")).append(globe(color));
    }

    /** Called after any screen is set up; adds the globe button to Simple Voice Chat's main screen. */
    public static void onScreenInit(Screen screen, Consumer<Button> add) {
        if (!screen.getClass().getName().equals(SVC_SCREEN)) return;
        try {
            Class<?> base = screen.getClass().getSuperclass();
            int left = (Integer) base.getMethod("getGuiLeft").invoke(screen);
            int top = (Integer) base.getMethod("getGuiTop").invoke(screen);
            java.lang.reflect.Field xs = base.getDeclaredField("xSize");
            java.lang.reflect.Field ys = base.getDeclaredField("ySize");
            xs.setAccessible(true);
            ys.setAccessible(true);
            int xSize = xs.getInt(screen), ySize = ys.getInt(screen);
            // Bottom row, left of Simple Voice Chat's two right-hand buttons (record, hide icons).
            Button button = Button.builder(globe(ChatFormatting.AQUA), b -> Minecraft.getInstance().setScreen(Screens.configScreen(screen)))
                .bounds(left + xSize - 6 - 20 - 2 - 20 - 2 - 20, top + ySize - 6 - 20, 20, 20)
                .tooltip(Tooltip.create(Component.literal("Live Voice Chat Translate: translation settings")))
                .build();
            add.accept(button);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LiveVoiceTranslate.LOGGER.debug("Couldn't add the translation button to Simple Voice Chat's screen: {}", e.toString());
        }
    }
}
//?}
