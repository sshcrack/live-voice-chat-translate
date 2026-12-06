package me.sshcrack.live_voice_translate.platform.forge;

//? forge {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.minecraftforge.fml.common.Mod;

@Mod(LiveVoiceTranslate.MOD_ID)
public class ForgeEntrypoint {

	public ForgeEntrypoint() {
		LiveVoiceTranslate.onInitialize();
		//? if >=1.20.1 {
		// Speaker consent (server list, command). Without it no speaker is ever translated.
		ForgeConsent.init();
		// Server-provided translation: tokens from the server's key (off unless the server configures a key).
		ForgeServerKey.init();
		//?}
	}
}
 *///?}
