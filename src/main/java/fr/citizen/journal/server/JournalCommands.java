package fr.citizen.journal.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import fr.citizen.journal.JournalConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /journal (kiosque, lire) et /cjournal (administration). */
public final class JournalCommands {
    private JournalCommands() { }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("journal")
                .executes(c -> open(c, -1))
                .then(Commands.literal("lire").then(Commands.argument("numero", IntegerArgumentType.integer(1))
                        .executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            String err = JournalServer.openArticle(p, IntegerArgumentType.getInteger(c, "numero"));
                            if (err != null) c.getSource().sendFailure(Component.literal(err));
                            return 1;
                        }))));

        d.register(Commands.literal("cjournal").requires(s -> s.hasPermission(2))
                .then(Commands.literal("reload").executes(c -> {
                    JournalConfig.load();
                    String st = DiscordPublisher.checkReady();
                    c.getSource().sendSuccess(() -> Component.literal("Citizen Journal : configuration relue. Discord : "
                            + (st == null ? "prêt" : st)).withStyle(st == null ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
                    return 1;
                }))
                .then(Commands.literal("statut").executes(c -> {
                    String st = DiscordPublisher.checkReady();
                    JournalConfig cfg = JournalConfig.get();
                    c.getSource().sendSuccess(() -> Component.literal("Citizen Journal — Discord : " + (st == null ? "prêt" : st)
                            + " · Citizen Economy : " + (EconomyBridge.available() ? "oui" : "absent")
                            + " · " + cfg.ecusParReaction + " écus par réaction"
                            + (cfg.plafondEcusParArticle > 0 ? " (plafond " + cfg.plafondEcusParArticle + " par article)" : "")
                            + " · suivi " + (cfg.joursSuiviReactions == 0 ? "illimité" : cfg.joursSuiviReactions + " jours")), false);
                    return 1;
                })));
    }

    private static int open(CommandContext<CommandSourceStack> c, long company) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String err = JournalServer.open(p, company);
        if (err != null) c.getSource().sendFailure(Component.literal(err));
        return 1;
    }
}
