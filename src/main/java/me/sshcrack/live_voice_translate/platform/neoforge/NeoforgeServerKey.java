package me.sshcrack.live_voice_translate.platform.neoforge;

//? if neoforge && <=1.21.1 {

/*import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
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

// NeoForge wiring for server-provided translation. Optional payloads, so clients and servers without them (or older
// versions of the mod) never receive these messages.
//   server_key_offer    (server -> client): whether the server offers its key
//   server_key_request  (client -> server): a token for one translation session
//   server_key_response (server -> client): the token, or why not
public final class NeoforgeServerKey {

    static final class OfferPayload implements CustomPacketPayload {
        static final Type<OfferPayload> TYPE = new Type<>(NeoforgeConsent.id("server_key_offer"));
        static final StreamCodec<FriendlyByteBuf, OfferPayload> CODEC = StreamCodec.ofMember(OfferPayload::write, OfferPayload::read);

        final int protocol;
        final boolean available;

        OfferPayload(int protocol, boolean available) {
            this.protocol = protocol;
            this.available = available;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeBoolean(available);
        }

        static OfferPayload read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new OfferPayload(protocol, false);
            }
            return new OfferPayload(protocol, buf.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static final class RequestPayload implements CustomPacketPayload {
        static final Type<RequestPayload> TYPE = new Type<>(NeoforgeConsent.id("server_key_request"));
        static final StreamCodec<FriendlyByteBuf, RequestPayload> CODEC = StreamCodec.ofMember(RequestPayload::write, RequestPayload::read);

        final int protocol, requestId;
        final String model, language;
        final boolean echo;

        RequestPayload(int protocol, int requestId, String model, String language, boolean echo) {
            this.protocol = protocol;
            this.requestId = requestId;
            this.model = model;
            this.language = language;
            this.echo = echo;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeVarInt(requestId);
            buf.writeUtf(model, ServerKeyProtocol.MAX_MODEL_LENGTH);
            buf.writeUtf(language, ServerKeyProtocol.MAX_LANGUAGE_LENGTH);
            buf.writeBoolean(echo);
        }

        static RequestPayload read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new RequestPayload(protocol, 0, "", "", false);
            }
            return new RequestPayload(protocol, buf.readVarInt(), buf.readUtf(ServerKeyProtocol.MAX_MODEL_LENGTH),
                buf.readUtf(ServerKeyProtocol.MAX_LANGUAGE_LENGTH), buf.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static final class ResponsePayload implements CustomPacketPayload {
        static final Type<ResponsePayload> TYPE = new Type<>(NeoforgeConsent.id("server_key_response"));
        static final StreamCodec<FriendlyByteBuf, ResponsePayload> CODEC = StreamCodec.ofMember(ResponsePayload::write, ResponsePayload::read);

        final int protocol, requestId, status, retryAfter;
        final String token;

        ResponsePayload(int protocol, int requestId, int status, String token, int retryAfter) {
            this.protocol = protocol;
            this.requestId = requestId;
            this.status = status;
            this.token = token;
            this.retryAfter = retryAfter;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeVarInt(requestId);
            buf.writeVarInt(status);
            buf.writeUtf(token, ServerKeyProtocol.MAX_TOKEN_LENGTH);
            buf.writeVarInt(retryAfter);
        }

        static ResponsePayload read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new ResponsePayload(protocol, -1, ServerKeyProtocol.Status.FAILED.ordinal(), "", 0);
            }
            return new ResponsePayload(protocol, buf.readVarInt(), buf.readVarInt(), buf.readUtf(ServerKeyProtocol.MAX_TOKEN_LENGTH),
                buf.readVarInt());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private NeoforgeServerKey() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("1")
            .optional()
            .playToClient(OfferPayload.TYPE, OfferPayload.CODEC,
                (payload, context) -> ServerKeyClient.get().onOffer(payload.protocol, payload.available))
            .playToServer(RequestPayload.TYPE, RequestPayload.CODEC, (payload, context) -> {
                if (context.player() instanceof ServerPlayer player) {
                    ServerKeyServer.onRequest(player, payload.protocol, payload.requestId, payload.model, payload.language, payload.echo);
                }
            })
            .playToClient(ResponsePayload.TYPE, ResponsePayload.CODEC, (payload, context) -> ServerKeyClient.get().onResponse(
                payload.protocol, payload.requestId, payload.status, payload.token, payload.retryAfter)));
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> ServerKeyServer.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, event -> ServerKeyServer.onServerStarting(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> ServerKeyServer.onServerStopped());
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) ServerKeyServer.onPlayerJoined(player);
        });
        ServerKeyServer.offerer = (player, protocol, available) -> {
            if (player.connection.hasChannel(OfferPayload.TYPE)) {
                PacketDistributor.sendToPlayer(player, new OfferPayload(protocol, available));
            }
        };
        ServerKeyServer.responder = (player, protocol, id, status, token, retry) -> {
            if (player.connection.hasChannel(ResponsePayload.TYPE)) {
                PacketDistributor.sendToPlayer(player, new ResponsePayload(protocol, id, status, token, retry));
            }
        };
    }

    // Client only: each connection starts without an offer.
    public static void initClient() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> ServerKeyClient.get().reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> ServerKeyClient.get().reset());
        ServerKeyClient.sender = (protocol, id, model, language, echo) -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.client.multiplayer.ClientPacketListener connection = mc.getConnection();
            if (connection == null || !connection.hasChannel(RequestPayload.TYPE)) return false;
            mc.execute(() -> PacketDistributor.sendToServer(new RequestPayload(protocol, id, model, language, echo)));
            return true;
        };
    }
}
*///?}
