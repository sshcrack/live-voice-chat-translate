package me.sshcrack.live_voice_translate.platform.neoforge;

//? neoforge {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = LiveVoiceTranslate.MOD_ID, value = Dist.CLIENT)
public class NeoforgeClientEventSubscriber {
	@SubscribeEvent
	public static void onClientSetup(final FMLClientSetupEvent event) {
		LiveVoiceTranslate.onInitializeClient();
		//? if <=1.21.1 {
		NeoforgeConsent.initClient();
		NeoforgeServerKey.initClient();
		// Globe next to translated players' names, globe button in Simple Voice Chat's screen.
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderNameTagEvent.class,
			e -> e.setContent(me.sshcrack.live_voice_translate.client.VoiceChatUi.decorateNameTag(e.getEntity(), e.getContent())));
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post.class,
			e -> me.sshcrack.live_voice_translate.client.VoiceChatUi.onScreenInit(e.getScreen(), e::addListener));
		// "Config" button in the mod list opens setup / settings.
		net.neoforged.fml.ModList.get().getModContainerById(LiveVoiceTranslate.MOD_ID).ifPresent(container ->
			container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
				(net.neoforged.neoforge.client.gui.IConfigScreenFactory) (mod, parent) ->
					me.sshcrack.live_voice_translate.client.Screens.configScreen(parent)));
		//?}
	}
}
 *///?}
