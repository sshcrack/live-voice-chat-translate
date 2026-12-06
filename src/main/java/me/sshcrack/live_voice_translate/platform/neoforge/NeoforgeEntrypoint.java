package me.sshcrack.live_voice_translate.platform.neoforge;

//? neoforge {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(LiveVoiceTranslate.MOD_ID)
public class NeoforgeEntrypoint {

	public NeoforgeEntrypoint(IEventBus modBus) {
		LiveVoiceTranslate.onInitialize();
		//? if <=1.21.1 {
		// Speaker consent (server list, command). Without it no speaker is ever translated.
		NeoforgeConsent.init(modBus);
		// Server-provided translation: tokens from the server's key (off unless the server configures a key).
		NeoforgeServerKey.init(modBus);
		//?}
	}
}
 *///?}
