package me.sshcrack.live_voice_translate.platform.neoforge;

//? if neoforge && <=1.21.1 {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.ConsentServer;
import me.sshcrack.live_voice_translate.consent.MyVoice;
import me.sshcrack.live_voice_translate.consent.SpeakerConsent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// NeoForge wiring for speaker consent. Payloads are optional, so vanilla clients and servers without the mod still
// connect; a client without the mod has no channel and so can never report consent.
//   consent_list  (server -> client): players whose voice may be translated now
//   consent_state (client -> server): the player's own My voice switch, for this connection
//   consent_revoked (server -> client): withdrawn by command, switch it off on the client too
public final class NeoforgeConsent {

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(LiveVoiceTranslate.MOD_ID, path);
    }

    static final class ListPayload implements CustomPacketPayload {
        static final Type<ListPayload> TYPE = new Type<>(id("consent_list"));
        static final StreamCodec<FriendlyByteBuf, ListPayload> CODEC = StreamCodec.ofMember(ListPayload::write, ListPayload::read);

        final int protocol;
        final int noticeVersion;
        final boolean identitiesVerified;
        final List<UUID> ids;

        ListPayload(int protocol, int noticeVersion, boolean identitiesVerified, List<UUID> ids) {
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

        static ListPayload read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ConsentNotice.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new ListPayload(protocol, 0, false, new ArrayList<>());
            }
            int notice = buf.readVarInt();
            boolean verified = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > ConsentNotice.MAX_IDS) throw new IllegalArgumentException("consent list too long: " + count);
            List<UUID> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) ids.add(buf.readUUID());
            return new ListPayload(protocol, notice, verified, ids);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static final class StatePayload implements CustomPacketPayload {
        static final Type<StatePayload> TYPE = new Type<>(id("consent_state"));
        static final StreamCodec<FriendlyByteBuf, StatePayload> CODEC = StreamCodec.ofMember(StatePayload::write, StatePayload::read);

        final int protocol;
        final int noticeVersion;
        final boolean on;

        StatePayload(int protocol, int noticeVersion, boolean on) {
            this.protocol = protocol;
            this.noticeVersion = noticeVersion;
            this.on = on;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeVarInt(noticeVersion);
            buf.writeBoolean(on);
        }

        static StatePayload read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ConsentNotice.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new StatePayload(protocol, 0, false);
            }
            return new StatePayload(protocol, buf.readVarInt(), buf.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static final class RevokedPayload implements CustomPacketPayload {
        static final RevokedPayload INSTANCE = new RevokedPayload();
        static final Type<RevokedPayload> TYPE = new Type<>(id("consent_revoked"));
        static final StreamCodec<FriendlyByteBuf, RevokedPayload> CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private NeoforgeConsent() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("1")
            .optional()
            .playToClient(ListPayload.TYPE, ListPayload.CODEC, (payload, context) -> {
                SpeakerConsent.get().onServerList(payload.protocol, payload.noticeVersion, payload.identitiesVerified, payload.ids);
                MyVoice.onServerList();
            })
            .playToServer(StatePayload.TYPE, StatePayload.CODEC, (payload, context) -> {
                if (context.player() instanceof ServerPlayer player) {
                    ConsentServer.onClientState(player, payload.protocol, payload.noticeVersion, payload.on);
                }
            })
            .playToClient(RevokedPayload.TYPE, RevokedPayload.CODEC, (payload, context) -> MyVoice.onServerRevoked()));
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> ConsentServer.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, event -> ConsentServer.onServerStarting(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> ConsentServer.onServerStopped());
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerJoined(player);
        });
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerLeft(player);
        });
        ConsentServer.sender = (player, protocol, noticeVersion, verified, ids) -> {
            if (player.connection.hasChannel(ListPayload.TYPE)) {
                PacketDistributor.sendToPlayer(player, new ListPayload(protocol, noticeVersion, verified, ids));
            }
        };
        ConsentServer.revoker = player -> {
            if (player.connection.hasChannel(RevokedPayload.TYPE)) PacketDistributor.sendToPlayer(player, RevokedPayload.INSTANCE);
        };
    }

    // Client only: a new connection starts with nobody allowed and My voice unreported until that server sends its list.
    public static void initClient() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> {
            SpeakerConsent.get().reset("joined a server");
            MyVoice.onConnectionReset();
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
            SpeakerConsent.get().reset("left the server");
            MyVoice.onConnectionReset();
        });
        MyVoice.sender = (protocol, noticeVersion, on) -> {
            net.minecraft.client.multiplayer.ClientPacketListener connection = net.minecraft.client.Minecraft.getInstance().getConnection();
            if (connection == null || !connection.hasChannel(StatePayload.TYPE)) return false;
            PacketDistributor.sendToServer(new StatePayload(protocol, noticeVersion, on));
            return true;
        };
    }
}
*///?}
