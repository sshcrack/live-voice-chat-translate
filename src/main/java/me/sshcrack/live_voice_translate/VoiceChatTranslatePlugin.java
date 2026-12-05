package me.sshcrack.live_voice_translate;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;

//? if neoforge || forge {
/*import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
*///?}

//? if neoforge || forge {
/*@ForgeVoicechatPlugin
*///?}
public class VoiceChatTranslatePlugin implements VoicechatPlugin {

    @Override
    public String getPluginId() {
        return LiveVoiceTranslate.MOD_ID;
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        // Proximity voice arrives as EntitySound, groups as StaticSound, plugin audio as LocationalSound.
        registration.registerEvent(ClientReceiveSoundEvent.EntitySound.class, this::handleIncomingSound);
        registration.registerEvent(ClientReceiveSoundEvent.LocationalSound.class, this::handleIncomingSound);
        registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class, this::handleIncomingSound);
        registration.registerEvent(ClientVoicechatConnectionEvent.class, event -> {
            if (event.isConnected()) {
                LiveVoiceTranslate.LOGGER.info("Voice chat connected");
                TranslationManager.get().onVoiceChatConnected(event.getVoicechat());
            } else {
                LiveVoiceTranslate.LOGGER.info("Voice chat disconnected");
                TranslationManager.get().onVoiceChatDisconnected();
            }
        });
        //? if devtools {
        /*if (TestSpeaker.enabled()) {
            LiveVoiceTranslate.LOGGER.warn("[TestSpeaker] enabled: the server will play a test recording to players");
            registration.registerEvent(PlayerConnectedEvent.class,
                event -> TestSpeaker.onPlayerConnected(event.getVoicechat(), event.getConnection()));
        }
        *///?}
    }

    private void handleIncomingSound(ClientReceiveSoundEvent event) {
        try {
            short[] replacement = TranslationManager.get().onIncomingAudio(event);
            if (replacement != null) event.setRawAudio(replacement);
        } catch (RuntimeException e) {
            // Never break voice chat playback because of a translation problem.
            LiveVoiceTranslate.LOGGER.warn("Translation hook failed: {}", GeminiError.scrub(e.toString()));
        }
    }
}
