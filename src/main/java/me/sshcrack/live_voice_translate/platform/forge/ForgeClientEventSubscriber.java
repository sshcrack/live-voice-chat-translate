package me.sshcrack.live_voice_translate.platform.forge;

//? forge {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

// FMLClientSetupEvent is a mod-bus event: without bus = MOD this handler never runs.
@Mod.EventBusSubscriber(modid = LiveVoiceTranslate.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ForgeClientEventSubscriber {

	@SubscribeEvent
	public static void onClientSetup(final FMLClientSetupEvent event) {
		LiveVoiceTranslate.onInitializeClient();
		//? if >=1.20.1 {
		ForgeConsent.initClient();
		ForgeServerKey.initClient();
		// Globe next to translated players' names, globe button in Simple Voice Chat's screen.
		net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.client.event.RenderNameTagEvent e) ->
			e.setContent(me.sshcrack.live_voice_translate.client.VoiceChatUi.decorateNameTag(e.getEntity(), e.getContent())));
		net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.client.event.ScreenEvent.Init.Post e) ->
			me.sshcrack.live_voice_translate.client.VoiceChatUi.onScreenInit(e.getScreen(), e::addListener));
		// "Config" button in the mod list opens setup / settings.
		net.minecraftforge.fml.ModList.get().getModContainerById(LiveVoiceTranslate.MOD_ID).ifPresent(container ->
			container.registerExtensionPoint(net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory.class,
				() -> new net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory(
					(mc, parent) -> me.sshcrack.live_voice_translate.client.Screens.configScreen(parent))));
		//?}
	}
}
 *///?}
