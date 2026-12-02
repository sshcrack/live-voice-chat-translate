package me.sshcrack.live_voice_translate.consent;

//? if (forge || neoforge) && >=1.20.1 && <=1.21.1 {
/*import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import me.sshcrack.live_voice_translate.LiveVoiceTranslate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

// Server side of speaker consent. Each player decides for their own voice only, with /voicetranslate consent
// (works from vanilla clients too). The server knows players' authenticated identities, keeps their decisions
// (ConsentStore) and sends the list of players who opted in to every client running the mod. Listeners'
// clients translate nobody else. On offline-mode servers identities aren't verified, so nobody is listed.
public final class ConsentServer {

    // Sends the consent list to one player if their client has the mod's channel (set by the loader glue).
    public interface Sender {
        void send(ServerPlayer player, int protocol, int noticeVersion, boolean identitiesVerified, List<UUID> ids);
    }

    public static volatile Sender sender = (player, protocol, noticeVersion, verified, ids) -> { };
    private static volatile ConsentStore store = ConsentStore.inMemory();
    private static volatile MinecraftServer server;

    private ConsentServer() {
    }

    public static void onServerStarting(MinecraftServer s) {
        server = s;
        store = ConsentStore.load(s.getWorldPath(LevelResource.ROOT).resolve(ConsentStore.FILE_NAME));
        if (s.usesAuthentication()) {
            LiveVoiceTranslate.LOGGER.info("[Consent] Speaker consent ready (notice v{}): {} player(s) opted in",
                ConsentNotice.VERSION, store.consenting().size());
        } else {
            LiveVoiceTranslate.LOGGER.warn("[Consent] Offline-mode server: player identities aren't verified, so nobody's "
                + "voice can be translated here");
        }
    }

    public static void onServerStopped() {
        server = null;
        store = ConsentStore.inMemory();
    }

    private static boolean identitiesVerified() {
        MinecraftServer s = server;
        return s != null && s.usesAuthentication();
    }

    private static List<UUID> currentList() {
        return identitiesVerified() ? new ArrayList<>(store.consenting()) : Collections.emptyList();
    }

    public static void onPlayerJoined(ServerPlayer player) {
        send(player, currentList());
        if (identitiesVerified() && !store.hasDecided(player.getUUID())) {
            player.sendSystemMessage(prefix()
                .append(Component.literal("Players here may use voice translation (Google Gemini). Your voice is only "
                    + "translated if you agree yourself. ").withStyle(ChatFormatting.WHITE))
                .append(button("[Read more]", ConsentNotice.noticeCommand(), "Show the notice", ChatFormatting.AQUA)));
        }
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
                .executes(ctx -> showNotice(ctx.getSource().getPlayerOrException()))
                .then(Commands.literal("accept")
                    .executes(ctx -> showNotice(ctx.getSource().getPlayerOrException()))
                    .then(Commands.argument("noticeVersion", IntegerArgumentType.integer())
                        .executes(ctx -> accept(ctx.getSource().getPlayerOrException(),
                            IntegerArgumentType.getInteger(ctx, "noticeVersion")))))
                .then(Commands.literal("decline").executes(ctx -> decline(ctx.getSource().getPlayerOrException(), false)))
                .then(Commands.literal("withdraw").executes(ctx -> decline(ctx.getSource().getPlayerOrException(), true)))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource().getPlayerOrException())))));
    }

    private static int showNotice(ServerPlayer player) {
        List<String> text = ConsentNotice.TEXT;
        for (int i = 0; i < text.size(); i++) {
            player.sendSystemMessage(Component.literal(text.get(i)).withStyle(i == 0 ? ChatFormatting.GOLD : ChatFormatting.WHITE));
        }
        if (!identitiesVerified()) {
            player.sendSystemMessage(prefix().append(Component.literal("This server runs in offline mode, so it can't verify "
                + "who is speaking. Voice translation consent is unavailable here.").withStyle(ChatFormatting.YELLOW)));
            return 0;
        }
        if (store.consents(player.getUUID())) {
            player.sendSystemMessage(prefix().append(Component.literal("You agreed. ").withStyle(ChatFormatting.GREEN))
                .append(button("[Withdraw]", ConsentNotice.withdrawCommand(), "Stop translation of your voice", ChatFormatting.RED)));
        } else {
            player.sendSystemMessage(prefix()
                .append(button("[I agree: translate my voice]", ConsentNotice.acceptCommand(),
                    "Only for your own voice, on this server, until you withdraw", ChatFormatting.GREEN))
                .append(Component.literal("  "))
                .append(button("[No thanks]", ConsentNotice.declineCommand(), "Your voice stays untranslated", ChatFormatting.GRAY)));
        }
        return 1;
    }

    private static int accept(ServerPlayer player, int noticeVersion) {
        if (!identitiesVerified()) return showNotice(player);
        if (noticeVersion != ConsentNotice.VERSION) {
            player.sendSystemMessage(prefix().append(Component.literal("That notice is out of date. Read the current one first: ")
                .withStyle(ChatFormatting.YELLOW)).append(button(ConsentNotice.noticeCommand(), ConsentNotice.noticeCommand(), null, ChatFormatting.AQUA)));
            return 0;
        }
        try {
            store.accept(player.getUUID(), noticeVersion, System.currentTimeMillis());
        } catch (IOException e) {
            LiveVoiceTranslate.LOGGER.error("[Consent] Could not save consent: {}", e.toString());
            player.sendSystemMessage(prefix().append(Component.literal("Could not save your choice on the server, so your voice "
                + "stays untranslated. Ask an admin to check the server log.").withStyle(ChatFormatting.RED)));
            return 0;
        }
        LiveVoiceTranslate.LOGGER.info("[Consent] {} opted in to voice translation (notice v{})", player.getUUID(), noticeVersion);
        broadcast();
        player.sendSystemMessage(prefix().append(Component.literal("Players using Live Voice Chat Translate here may now "
            + "translate your voice. ").withStyle(ChatFormatting.GREEN))
            .append(button("[Withdraw]", ConsentNotice.withdrawCommand(), "Stop translation of your voice", ChatFormatting.RED)));
        return 1;
    }

    private static int decline(ServerPlayer player, boolean withdraw) {
        boolean wasConsenting = store.consents(player.getUUID());
        try {
            store.decline(player.getUUID(), System.currentTimeMillis());
        } catch (IOException e) {
            // Already in effect in memory; only the file failed.
            LiveVoiceTranslate.LOGGER.error("[Consent] Could not save a withdrawal (in effect until restart): {}", e.toString());
        }
        if (wasConsenting) {
            LiveVoiceTranslate.LOGGER.info("[Consent] {} withdrew voice translation consent", player.getUUID());
        }
        broadcast();
        player.sendSystemMessage(prefix().append(Component.literal(wasConsenting
            ? "Withdrawn. Your voice is no longer sent for translation."
            : "OK, your voice is not translated. You can change this with " + ConsentNotice.noticeCommand() + ".")
            .withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    private static int status(ServerPlayer player) {
        String line;
        if (!identitiesVerified()) line = "Unavailable on this offline-mode server; your voice is not translated.";
        else if (store.consents(player.getUUID())) line = "You agreed (notice v" + ConsentNotice.VERSION + "): your voice may be translated.";
        else line = "Your voice is not translated.";
        player.sendSystemMessage(prefix().append(Component.literal(line).withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    private static MutableComponent prefix() {
        return Component.literal("[Voice Translate] ").withStyle(ChatFormatting.AQUA);
    }

    private static MutableComponent button(String label, String command, String hover, ChatFormatting color) {
        return Component.literal(label).withStyle(style -> {
            style = style.withColor(color).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
            return hover == null ? style : style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover)));
        });
    }
}
*///?}
