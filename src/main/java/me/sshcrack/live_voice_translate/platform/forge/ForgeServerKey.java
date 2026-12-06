package me.sshcrack.live_voice_translate.platform.forge;

//? if forge && >=1.20.1 {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyClient;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyProtocol;
import me.sshcrack.live_voice_translate.serverkey.ServerKeyServer;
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

// Forge wiring for server-provided translation, on its own optional channel so clients and servers without it (or
// older versions of the mod) never receive these messages.
//   0 offer    (server -> client): whether the server offers its key
//   1 request  (client -> server): a token for one translation session
//   2 response (server -> client): the token, or why not
public final class ForgeServerKey {

    private static final String CHANNEL_VERSION = "1";
    private static SimpleChannel channel;

    static final class Offer {
        final int protocol;
        final boolean available;

        Offer(int protocol, boolean available) {
            this.protocol = protocol;
            this.available = available;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(protocol);
            buf.writeBoolean(available);
        }

        static Offer read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new Offer(protocol, false);
            }
            return new Offer(protocol, buf.readBoolean());
        }
    }

    static final class Request {
        final int protocol, requestId;
        final String model, language;
        final boolean echo;

        Request(int protocol, int requestId, String model, String language, boolean echo) {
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

        static Request read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new Request(protocol, 0, "", "", false);
            }
            return new Request(protocol, buf.readVarInt(), buf.readUtf(ServerKeyProtocol.MAX_MODEL_LENGTH),
                buf.readUtf(ServerKeyProtocol.MAX_LANGUAGE_LENGTH), buf.readBoolean());
        }
    }

    static final class Response {
        final int protocol, requestId, status, retryAfter;
        final String token;

        Response(int protocol, int requestId, int status, String token, int retryAfter) {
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

        static Response read(FriendlyByteBuf buf) {
            int protocol = buf.readVarInt();
            if (protocol != ServerKeyProtocol.PROTOCOL) {
                buf.skipBytes(buf.readableBytes());
                return new Response(protocol, -1, ServerKeyProtocol.Status.FAILED.ordinal(), "", 0);
            }
            return new Response(protocol, buf.readVarInt(), buf.readVarInt(), buf.readUtf(ServerKeyProtocol.MAX_TOKEN_LENGTH),
                buf.readVarInt());
        }
    }

    private ForgeServerKey() {
    }

    public static void init() {
        channel = NetworkRegistry.ChannelBuilder.named(new ResourceLocation(LiveVoiceTranslate.MOD_ID, "server_key"))
            .networkProtocolVersion(() -> CHANNEL_VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(version -> true))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(version -> true))
            .simpleChannel();
        channel.messageBuilder(Offer.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(Offer::write)
            .decoder(Offer::read)
            .consumerMainThread((message, context) -> ServerKeyClient.get().onOffer(message.protocol, message.available))
            .add();
        channel.messageBuilder(Request.class, 1, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Request::write)
            .decoder(Request::read)
            .consumerMainThread((message, context) -> {
                ServerPlayer player = context.get().getSender();
                if (player != null && channel.isRemotePresent(player.connection.connection)) {
                    ServerKeyServer.onRequest(player, message.protocol, message.requestId, message.model, message.language, message.echo);
                }
            })
            .add();
        channel.messageBuilder(Response.class, 2, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(Response::write)
            .decoder(Response::read)
            .consumerMainThread((message, context) -> ServerKeyClient.get().onResponse(message.protocol, message.requestId,
                message.status, message.token, message.retryAfter))
            .add();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ServerKeyServer.register(event.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent event) -> ServerKeyServer.onServerStarting(event.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> ServerKeyServer.onServerStopped());
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) ServerKeyServer.onPlayerJoined(player);
        });
        ServerKeyServer.offerer = (player, protocol, available) -> {
            if (channel.isRemotePresent(player.connection.connection)) {
                channel.send(PacketDistributor.PLAYER.with(() -> player), new Offer(protocol, available));
            }
        };
        ServerKeyServer.responder = (player, protocol, id, status, token, retry) -> {
            if (channel.isRemotePresent(player.connection.connection)) {
                channel.send(PacketDistributor.PLAYER.with(() -> player), new Response(protocol, id, status, token, retry));
            }
        };
    }

    // Client only: each connection starts without an offer.
    public static void initClient() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> ServerKeyClient.get().reset());
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ServerKeyClient.get().reset());
        ServerKeyClient.sender = (protocol, id, model, language, echo) -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.client.multiplayer.ClientPacketListener connection = mc.getConnection();
            if (connection == null || !channel.isRemotePresent(connection.getConnection())) return false;
            mc.execute(() -> channel.sendToServer(new Request(protocol, id, model, language, echo)));
            return true;
        };
    }
}
*///?}
