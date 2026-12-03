//? if devtools {
/*package me.sshcrack.live_voice_translate;

import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.ServerPlayer;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.AudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.AudioPlayer;
import de.maxhenkel.voicechat.api.audiochannel.EntityAudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;

import java.nio.file.Paths;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// Diagnostic only, present only in devtools test builds ({@code -Plive_voice_translate.devtools=true}); there it is
// off unless the JVM is started with {@code -Dlive_voice_translate.testSpeaker=<wav file>}
// (or the {@code LIVE_VOICE_TRANSLATE_TEST_SPEAKER} environment variable is set to one).
// The (integrated) server then plays that recording to each player shortly after their voice chat connects, as
// if another player were speaking. Used to test translation end to end without a second person.
//
// {@code -Dlive_voice_translate.testSpeaker.mode=entity|locational} (default locational) picks the voice chat
// packet type; {@code .delayMs} the delay (default 5000).
//
// Consent: the recording is sent under its own channel id, which never appears in a server's consent list, so it is
// not translated. With {@code -Dlive_voice_translate.testSpeaker.as=self} it is sent under the receiving player's own
// id instead, so it is translated only while that player's own mod client has "My voice" switched on.
// Use only synthetic recordings or recordings of people who agreed.
public final class TestSpeaker {

    private static final String WAV = System.getProperty("live_voice_translate.testSpeaker",
        System.getenv("LIVE_VOICE_TRANSLATE_TEST_SPEAKER"));
    private static final String MODE = System.getProperty("live_voice_translate.testSpeaker.mode", "locational");
    private static final boolean AS_SELF = "self".equals(System.getProperty("live_voice_translate.testSpeaker.as", ""));
    private static final long DELAY_MS = Long.getLong("live_voice_translate.testSpeaker.delayMs", 5000L);
    private static ScheduledExecutorService scheduler;

    private TestSpeaker() {
    }

    public static boolean enabled() {
        return WAV != null && !WAV.isEmpty();
    }

    public static synchronized void onPlayerConnected(VoicechatServerApi api, VoicechatConnection connection) {
        if (!enabled() || connection == null) return;
        if (scheduler == null) {
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "LiveVoiceTranslate-TestSpeaker");
                t.setDaemon(true);
                return t;
            });
        }
        scheduler.schedule(() -> play(api, connection), DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private static void play(VoicechatServerApi api, VoicechatConnection connection) {
        try {
            short[] audio = WavReader.read48kMono(Paths.get(WAV));
            ServerPlayer player = connection.getPlayer();
            UUID channelId = AS_SELF ? player.getUuid()
                : UUID.nameUUIDFromBytes(("live_voice_translate:test_speaker:" + MODE).getBytes());
            AudioChannel channel;
            if ("entity".equals(MODE)) {
                EntityAudioChannel entityChannel = api.createEntityAudioChannel(channelId, player);
                channel = entityChannel;
            } else {
                Position p = player.getPosition();
                LocationalAudioChannel locational = api.createLocationalAudioChannel(channelId, player.getServerLevel(),
                    api.createPosition(p.getX() + 3, p.getY() + 1.5, p.getZ()));
                channel = locational;
            }
            if (channel == null) {
                LiveVoiceTranslate.LOGGER.warn("[TestSpeaker] could not create a {} channel", MODE);
                return;
            }
            channel.setFilter(p -> p.getUuid().equals(player.getUuid()));
            AudioPlayer audioPlayer = api.createAudioPlayer(channel, api.createEncoder(), audio);
            LiveVoiceTranslate.LOGGER.info("[TestSpeaker] playing {} s ({} channel {}) to {}",
                String.format(java.util.Locale.ROOT, "%.1f", audio.length / 48000.0), MODE, channelId, player.getUuid());
            audioPlayer.setOnStopped(() -> LiveVoiceTranslate.LOGGER.info("[TestSpeaker] finished"));
            audioPlayer.startPlaying();
        } catch (Exception e) {
            LiveVoiceTranslate.LOGGER.warn("[TestSpeaker] failed: {}", e.toString());
        }
    }
}
*///?}
