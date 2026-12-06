package me.sshcrack.live_voice_translate.consent;

//? if (forge || neoforge) && >=1.20.1 && <=1.21.1 {
/*import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

// Server side of speaker consent. A player's voice is listed for translation only while they are connected with a
// compatible mod client whose own "My voice" switch is on: the client reports it over the mod's channel on that
// connection (ConsentSessions). Nothing is stored on disk; logging out ends it. Commands explain and revoke but
// can't grant. The list of currently consenting players is sent to every client with the mod; listeners translate
// nobody else. On offline-mode servers identities aren't verified, so nobody is listed.
public final class ConsentServer {

    // Sends the consent list to one player if their client has the mod's channel (set by the loader glue).
    public interface Sender {
        void send(ServerPlayer player, int protocol, int noticeVersion, boolean identitiesVerified, List<UUID> ids);
    }

    // Tells a player's mod client that their consent was withdrawn on the server (switches it off there).
    public interface Revoker {
        void revoke(ServerPlayer player);
    }

    public static volatile Sender sender = (player, protocol, noticeVersion, verified, ids) -> { };
    public static volatile Revoker revoker = player -> { };
    private static final ConsentSessions SESSIONS = new ConsentSessions();
    // Always false outside devtools test builds (compile-time constant): offline-mode identities are never trusted.
    private static final boolean TEST_TRUST_OFFLINE = me.sshcrack.live_voice_translate.devtools.DevFlags.TRUST_OFFLINE_IDENTITIES;
    private static volatile MinecraftServer server;

    private ConsentServer() {
    }

    public static void onServerStarting(MinecraftServer s) {
        server = s;
        SESSIONS.clear();
        if (TEST_TRUST_OFFLINE) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] TEST BUILD: offline-mode identities are treated as verified. "
                + "Never use a devtools build on a real server.");
        }
        if (s.usesAuthentication() || TEST_TRUST_OFFLINE) {
            LiveVoiceTranslate.LOGGER.info("[Consent] Speaker consent ready (protocol {}, notice v{}): only players connected "
                + "with the mod and My voice switched on are translated", ConsentNotice.PROTOCOL, ConsentNotice.VERSION);
        } else {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Offline-mode server: player identities aren't verified, so nobody's "
                + "voice can be translated here");
        }
    }

    public static void onServerStopped() {
        server = null;
        SESSIONS.clear();
    }

    private static boolean identitiesVerified() {
        MinecraftServer s = server;
        return s != null && (s.usesAuthentication() || TEST_TRUST_OFFLINE);
    }

    // Whether this player's identity is verified. Per player too: an authenticating server can still let in an
    // unverified LAN guest with an offline profile.
    public static boolean isVerified(ServerPlayer player) {
        return identitiesVerified() && (TEST_TRUST_OFFLINE
            || !ConsentSessions.isOfflineProfile(player.getUUID(), player.getGameProfile().getName()));
    }

    private static List<UUID> currentList() {
        return identitiesVerified() ? SESSIONS.list() : Collections.emptyList();
    }

    public static void onPlayerJoined(ServerPlayer player) {
        // A previous connection's consent never carries over.
        if (SESSIONS.remove(player.getUUID())) broadcast();
        send(player, currentList());
    }

    public static void onPlayerLeft(ServerPlayer player) {
        if (SESSIONS.remove(player.getUUID())) {
            LiveVoiceTranslate.LOGGER.info("[Consent] {} left; their consent ended with the connection", player.getUUID());
            broadcast();
        }
    }

    // A state report from the player's own mod client, received on the mod channel of their current connection.
    public static void onClientState(ServerPlayer player, int protocol, int noticeVersion, boolean on) {
        boolean was = SESSIONS.contains(player.getUUID());
        boolean verified = isVerified(player);
        ConsentSessions.Result result = SESSIONS.onClientState(player.getUUID(), protocol, noticeVersion, on, verified);
        switch (result) {
            case ON:
                if (!was) LiveVoiceTranslate.LOGGER.info("[Consent] {} switched My voice on (mod client, notice v{})", player.getUUID(), noticeVersion);
                break;
            case OFF:
                if (was) LiveVoiceTranslate.LOGGER.info("[Consent] {} switched My voice off", player.getUUID());
                break;
            case REJECTED_VERSION:
                LiveVoiceTranslate.LOGGER.warn("[Consent] Ignored My voice from {}: protocol {} / notice v{} (server: {} / v{})",
                    player.getUUID(), protocol, noticeVersion, ConsentNotice.PROTOCOL, ConsentNotice.VERSION);
                if (on) message(player, "Your Live Voice Chat Translate version doesn't match the server's, so your voice "
                    + "is not translated here.", ChatFormatting.YELLOW);
                break;
            case REJECTED_UNVERIFIED:
                if (on) message(player, "This server can't verify your account (offline mode or an unverified login), so "
                    + "your voice is not translated here.", ChatFormatting.YELLOW);
                break;
        }
        if (was != SESSIONS.contains(player.getUUID())) broadcast();
    }

    private static void send(ServerPlayer player, List<UUID> ids) {
        try {
            sender.send(player, ConsentNotice.PROTOCOL, ConsentNotice.VERSION, identitiesVerified(), ids);
        } catch (RuntimeException e) {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Could not send the consent list to {}: {}", player.getUUID(), e.toString());
        }
    }

    // Sends the new list to everyone right away, so a withdrawal takes effect immediately.
    private static void broadcast() {
        MinecraftServer s = server;
        if (s == null) return;
        List<UUID> ids = currentList();
        for (ServerPlayer player : s.getPlayerList().getPlayers()) send(player, ids);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(ConsentNotice.COMMAND)
            .then(Commands.literal("consent")
                .executes(ctx -> explain(ctx.getSource().getPlayerOrException()))
                // Kept only to explain: a command can never grant consent.
                .then(Commands.literal("accept")
                    .executes(ctx -> refuseAccept(ctx.getSource().getPlayerOrException()))
                    .then(Commands.argument("noticeVersion", IntegerArgumentType.integer())
                        .executes(ctx -> refuseAccept(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("withdraw").executes(ctx -> withdraw(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource().getPlayerOrException())))));
    }

    private static int explain(ServerPlayer player) {
        message(player, "Players who use Live Voice Chat Translate may translate the voices of other players who have "
            + "the mod and switched on \"My voice\" in its setup or settings. Without the mod, or with it off, your voice "
            + "is never translated. Commands can't switch it on.", ChatFormatting.WHITE);
        return status(player);
    }

    private static int refuseAccept(ServerPlayer player) {
        LiveVoiceTranslate.LOGGER.info("[Consent] Refused command opt-in from {} (only the mod's own My voice switch counts)", player.getUUID());
        message(player, "Consent can't be given by command. Install Live Voice Chat Translate and switch on \"My voice\" in "
            + "its setup or settings while connected; it applies only to that connection.", ChatFormatting.YELLOW);
        return 0;
    }

    private static int withdraw(ServerPlayer player) {
        boolean was = SESSIONS.remove(player.getUUID());
        revoker.revoke(player);
        if (was) {
            LiveVoiceTranslate.LOGGER.info("[Consent] {} withdrew by command", player.getUUID());
            broadcast();
        }
        message(player, was ? "Withdrawn. Your voice is no longer translated."
            : "Your voice is not translated here.", ChatFormatting.WHITE);
        return 1;
    }

    private static int status(ServerPlayer player) {
        String line;
        if (!identitiesVerified()) line = "Unavailable on this offline-mode server; your voice is not translated.";
        else if (SESSIONS.contains(player.getUUID())) line = "On for this connection: players with the mod may translate your voice. "
            + "Withdraw: " + ConsentNotice.withdrawCommand();
        else line = "Your voice is not translated.";
        message(player, line, ChatFormatting.WHITE);
        return 1;
    }

    private static void message(ServerPlayer player, String text, ChatFormatting color) {
        player.sendSystemMessage(prefix().append(Component.literal(text).withStyle(color)));
    }

    private static MutableComponent prefix() {
        return Component.literal("[Voice Translate] ").withStyle(ChatFormatting.AQUA);
    }
}
*///?}
