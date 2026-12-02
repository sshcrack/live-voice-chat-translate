package me.sshcrack.live_voice_translate.platform.neoforge;

//? if neoforge && <=1.21.1 {

/*import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.ConsentServer;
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

// NeoForge wiring for speaker consent: the server-to-client consent list (optional, so vanilla clients and
// servers without the mod still connect), the /voicetranslate command and server lifecycle events.
public final class NeoforgeConsent {

    static final class ListPayload implements CustomPacketPayload {
        static final Type<ListPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(LiveVoiceTranslate.MOD_ID, "consent_list"));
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

    private NeoforgeConsent() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar(String.valueOf(ConsentNotice.PROTOCOL))
            .optional()
            .playToClient(ListPayload.TYPE, ListPayload.CODEC, (payload, context) -> SpeakerConsent.get()
                .onServerList(payload.protocol, payload.noticeVersion, payload.identitiesVerified, payload.ids)));
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> ConsentServer.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, event -> ConsentServer.onServerStarting(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> ConsentServer.onServerStopped());
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) ConsentServer.onPlayerJoined(player);
        });
        ConsentServer.sender = (player, protocol, noticeVersion, verified, ids) -> {
            if (player.connection.hasChannel(ListPayload.TYPE)) {
                PacketDistributor.sendToPlayer(player, new ListPayload(protocol, noticeVersion, verified, ids));
            }
        };
    }

    // Client only: a new connection starts with nobody allowed until that server sends its list.
    public static void initClient() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> SpeakerConsent.get().reset("joined a server"));
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> SpeakerConsent.get().reset("left the server"));
    }
}
*///?}
