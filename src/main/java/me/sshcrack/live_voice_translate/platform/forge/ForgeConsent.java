package me.sshcrack.live_voice_translate.platform.forge;

//? if forge && >=1.20.1 {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.ConsentServer;
import me.sshcrack.live_voice_translate.consent.SpeakerConsent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Forge wiring for speaker consent: the server-to-client consent list (optional on both sides, so vanilla
// clients and servers without the mod still connect), the /voicetranslate command and server lifecycle events.
public final class ForgeConsent {

    private static final String CHANNEL_VERSION = String.valueOf(ConsentNotice.PROTOCOL);
    private static SimpleChannel channel;

    static final class ListMessage {
        final int protocol;
        final int noticeVersion;
        final boolean identitiesVerified;
        final List<UUID> ids;

        ListMessage(int protocol, int noticeVersion, boolean identitiesVerified, List<UUID> ids) {
            this.protocol = protocol;
            this.noticeVersion = noticeVersion;
            this.identitiesVerified = identitiesVerified;
            this.ids = ids;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeVarInt(noticeVersion);
            buf.writeBoolean(identitiesVerified);
            buf.writeVarInt(ids.size());
            for (UUID id : ids) buf.writeUUID(id);
        }

        static ListMessage read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            int notice = buf.readVarInt();
            boolean verified = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > ConsentNotice.MAX_IDS) throw new IllegalArgumentException("consent list too long: " + count);
            List<UUID> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) ids.add(buf.readUUID());
            return new ListMessage(protocol, notice, verified, ids);
        }
    }

    private ForgeConsent() {
    }

    public static void init() {
        channel = NetworkRegistry.ChannelBuilder.named(new ResourceLocation(LiveVoiceTranslate.MOD_ID, "consent"))
            .networkProtocolVersion(() -> CHANNEL_VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(CHANNEL_VERSION))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(CHANNEL_VERSION))
            .simpleChannel();
        channel.messageBuilder(ListMessage.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(ListMessage::write)
            .decoder(ListMessage::read)
            .consumerMainThread((message, context) -> SpeakerConsent.get()
                .onServerList(message.protocol, message.noticeVersion, message.identitiesVerified, message.ids))
            .add();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ConsentServer.register(event.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent event) -> ConsentServer.onServerStarting(event.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> ConsentServer.onServerStopped());
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerJoined(player);
        });
        ConsentServer.sender = (player, protocol, noticeVersion, verified, ids) -> {
            if (channel.isRemotePresent(player.connection.connection)) {
                channel.send(PacketDistributor.PLAYER.with(() -> player), new ListMessage(protocol, noticeVersion, verified, ids));
            }
        };
    }

    // Client only: a new connection starts with nobody allowed until that server sends its list.
    public static void initClient() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> SpeakerConsent.get().reset("joined a server"));
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> SpeakerConsent.get().reset("left the server"));
    }
}
*///?}
