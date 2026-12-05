package me.sshcrack.live_voice_translate.platform.forge;

//? if forge && >=1.20.1 {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.ConsentServer;
import me.sshcrack.live_voice_translate.consent.MyVoice;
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

// Forge wiring for speaker consent. The channel is optional on both sides (any version, checked per message), so
// vanilla clients and servers without the mod still connect; a client without the mod has no channel and so can
// never report consent.
//   0 list    (server -> client): players whose voice may be translated now
//   1 state   (client -> server): the player's own My voice switch, for this connection
//   2 revoked (server -> client): withdrawn by command, switch it off on the client too
public final class ForgeConsent {

    private static final String CHANNEL_VERSION = "1";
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
            if (protocol != ConsentNotice.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new ListMessage(protocol, 0, false, new ArrayList<>());
            }
            int notice = buf.readVarInt();
            boolean verified = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > ConsentNotice.MAX_IDS) throw new IllegalArgumentException("consent list too long: " + count);
            List<UUID> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) ids.add(buf.readUUID());
            return new ListMessage(protocol, notice, verified, ids);
        }
    }

    static final class StateMessage {
        final int protocol;
        final int noticeVersion;
        final boolean on;

        StateMessage(int protocol, int noticeVersion, boolean on) {
            this.protocol = protocol;
            this.noticeVersion = noticeVersion;
            this.on = on;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeVarInt(noticeVersion);
            buf.writeBoolean(on);
        }

        static StateMessage read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ConsentNotice.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new StateMessage(protocol, 0, false);
            }
            return new StateMessage(protocol, buf.readVarInt(), buf.readBoolean());
        }
    }

    static final class RevokedMessage {
        void write(FriendlyByteBuf buf) {
        }

        static RevokedMessage read(FriendlyByteBuf buf) {
            return new RevokedMessage();
        }
    }

    private ForgeConsent() {
    }

    public static void init() {
        channel = NetworkRegistry.ChannelBuilder.named(new ResourceLocation(LiveVoiceTranslate.MOD_ID, "consent"))
            .networkProtocolVersion(() -> CHANNEL_VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(version -> true))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(version -> true))
            .simpleChannel();
        channel.messageBuilder(ListMessage.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(ListMessage::write)
            .decoder(ListMessage::read)
            .consumerMainThread((message, context) -> {
                SpeakerConsent.get().onServerList(message.protocol, message.noticeVersion, message.identitiesVerified, message.ids);
                MyVoice.onServerList();
            })
            .add();
        channel.messageBuilder(StateMessage.class, 1, NetworkDirection.PLAY_TO_SERVER)
            .encoder(StateMessage::write)
            .decoder(StateMessage::read)
            .consumerMainThread((message, context) -> {
                ServerPlayer player = context.get().getSender();
                // Only from a client that negotiated this mod's channel on this connection.
                if (player != null && channel.isRemotePresent(player.connection.connection)) {
                    ConsentServer.onClientState(player, message.protocol, message.noticeVersion, message.on);
                }
            })
            .add();
        channel.messageBuilder(RevokedMessage.class, 2, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(RevokedMessage::write)
            .decoder(RevokedMessage::read)
            .consumerMainThread((message, context) -> MyVoice.onServerRevoked())
            .add();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ConsentServer.register(event.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent event) -> ConsentServer.onServerStarting(event.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> ConsentServer.onServerStopped());
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerJoined(player);
        });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerLeft(player);
        });
        ConsentServer.sender = (player, protocol, noticeVersion, verified, ids) -> {
            if (channel.isRemotePresent(player.connection.connection)) {
                channel.send(PacketDistributor.PLAYER.with(() -> player), new ListMessage(protocol, noticeVersion, verified, ids));
            }
        };
        ConsentServer.revoker = player -> {
            if (channel.isRemotePresent(player.connection.connection)) {
                channel.send(PacketDistributor.PLAYER.with(() -> player), new RevokedMessage());
            }
        };
    }

    // Client only: a new connection starts with nobody allowed and My voice unreported until that server sends its list.
    public static void initClient() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> {
            SpeakerConsent.get().reset("joined a server");
            MyVoice.onConnectionReset();
        });
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            SpeakerConsent.get().reset("left the server");
            MyVoice.onConnectionReset();
        });
        MyVoice.sender = (protocol, noticeVersion, on) -> {
            net.minecraft.client.multiplayer.ClientPacketListener connection = net.minecraft.client.Minecraft.getInstance().getConnection();
            if (connection == null || !channel.isRemotePresent(connection.getConnection())) return false;
            channel.sendToServer(new StateMessage(protocol, noticeVersion, on));
            return true;
        };
    }
}
*///?}
