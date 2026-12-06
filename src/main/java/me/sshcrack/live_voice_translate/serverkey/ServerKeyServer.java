package me.sshcrack.live_voice_translate.serverkey;

//? if (forge || neoforge) && >=1.20.1 && <=1.21.1 {
/*import com.mojang.brigadier.CommandDispatcher;
import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import me.sshcrack.live_voice_translate.consent.ConsentNotice;
import me.sshcrack.live_voice_translate.consent.ConsentServer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

// Server side of server-provided translation (see ServerKeyProtocol). Mod clients of verified players are told whether
// the server offers its key and may ask for a token per translation session. The key never leaves the server.
public final class ServerKeyServer {

    // Tells one player's mod client whether the key is offered (set by the loader glue; only if it has the channel).
    public interface Offerer {
        void offer(ServerPlayer player, int protocol, boolean available);
    }

    // Answers one token request.
    public interface Responder {
        void respond(ServerPlayer player, int protocol, int requestId, int status, String token, int retryAfterSeconds);
    }

    public static volatile Offerer offerer = (player, protocol, available) -> { };
    public static volatile Responder responder = (player, protocol, id, status, token, retry) -> { };
    private static volatile MinecraftServer server;

    private ServerKeyServer() {
    }

    public static void onServerStarting(MinecraftServer s) {
        server = s;
        reload();
    }

    public static void onServerStopped() {
        server = null;
        ServerKeyService.get().configure(ServerKeyConfig.none());
    }

    // Re-reads the config file and tells every player whether the key is offered now.
    public static void reload() {
        ServerKeyConfig config = ServerKeyConfig.load();
        ServerKeyService.get().configure(config);
        if (config.hasKey()) {
            LiveVoiceTranslate.LOGGER.info("[ServerKey] Server-provided translation is on (key from {}, at most {} tokens "
                + "per player per hour); players get short-lived tokens, never the key",
                config.fromEnvironment ? ServerKeyConfig.ENV : "the config file", config.tokensPerPlayerPerHour);
        }
        MinecraftServer s = server;
        if (s != null) for (ServerPlayer player : s.getPlayerList().getPlayers()) offer(player);
    }

    public static void onPlayerJoined(ServerPlayer player) {
        offer(player);
    }

    private static void offer(ServerPlayer player) {
        try {
            offerer.offer(player, ServerKeyProtocol.PROTOCOL, ServerKeyService.get().available() && ConsentServer.isVerified(player));
        } catch (RuntimeException e) {
            LiveVoiceTranslate.LOGGER.warn("[ServerKey] Could not tell {} about the server key: {}", player.getUUID(), e.toString());
        }
    }

    // A token request from the player's mod client, received on the mod channel of their current connection.
    public static void onRequest(ServerPlayer player, int protocol, int requestId, String model, String language, boolean echo) {
        if (protocol != ServerKeyProtocol.PROTOCOL) return;
        ServerKeyService.get().request(player.getUUID(), ConsentServer.isVerified(player), model, language, echo, response -> {
            MinecraftServer s = server;
            if (s == null) return;
            s.execute(() -> {
                // Only to the same connection that asked.
                if (s.getPlayerList().getPlayer(player.getUUID()) != player) return;
                LiveVoiceTranslate.LOGGER.debug("[ServerKey] Token request from {} ({} -> {}): {}", player.getUUID(), model, language, response);
                try {
                    responder.respond(player, ServerKeyProtocol.PROTOCOL, requestId, response.status.ordinal(), response.token,
                        response.retryAfterSeconds);
                } catch (RuntimeException e) {
                    LiveVoiceTranslate.LOGGER.warn("[ServerKey] Could not answer {}: {}", player.getUUID(), e.toString());
                }
            });
        });
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(ConsentNotice.COMMAND)
            .then(Commands.literal("serverkey")
                .requires(source -> source.hasPermission(3))
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("reload").executes(ctx -> {
                    reload();
                    return status(ctx.getSource());
                }))));
    }

    private static int status(CommandSourceStack source) {
        ServerKeyService service = ServerKeyService.get();
        ServerKeyConfig config = service.config();
        String line = config.hasKey()
            ? "Server-provided translation: on. At most " + config.tokensPerPlayerPerHour + " tokens per player per hour; "
                + service.tokensIssued() + " handed out since the server started."
            : "Server-provided translation: off. Put a Gemini API key in config/" + LiveVoiceTranslate.MOD_ID
                + "-server.properties, then run /" + ConsentNotice.COMMAND + " serverkey reload.";
        source.sendSuccess(() -> Component.literal("[Voice Translate] ").withStyle(ChatFormatting.AQUA)
            .append(Component.literal(line).withStyle(ChatFormatting.WHITE)), false);
        return 1;
    }
}
*///?}
