package fr.citizen.journal.server;

import fr.citizen.journal.Article;
import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.JournalConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Reactions Discord -&gt; ecus. Chaque membre qui reagit a un article rapporte JournalConfig.ecusParReaction
 * au compte pro du journal, une seule fois par membre et par article (meme s'il retire puis remet sa reaction).
 * Tourne sur le fil Discord ; les donnees sont lues et modifiees sur le fil de travail.
 */
final class ReactionWatcher {
    private record Target(long id, String channel, String message, String author) { }

    private ReactionWatcher() { }

    static void tick() throws Exception {
        if (DiscordPublisher.checkReady() != null || !EconomyBridge.available()) return;
        JournalConfig cfg = JournalConfig.get();
        if (cfg.ecusParReaction <= 0) return;

        CompletableFuture<List<Target>> f = new CompletableFuture<>();
        JournalServer.onWorker(() -> {
            List<Target> out = new ArrayList<>();
            ArticleStore st = JournalServer.store();
            if (st != null) {
                long since = cfg.joursSuiviReactions <= 0 ? 0 : System.currentTimeMillis() - cfg.joursSuiviReactions * 86_400_000L;
                for (Article a : st.published()) {
                    if (a.publishedAt < since) break; // tries du plus recent au plus ancien
                    if (a.discordMessageId.isBlank()) continue;
                    if (cfg.plafondEcusParArticle > 0 && a.earned >= cfg.plafondEcusParArticle) continue;
                    out.add(new Target(a.id, a.discordChannelId, a.discordMessageId, a.authorName));
                }
            }
            f.complete(out);
        });
        List<Target> targets = f.get(30, TimeUnit.SECONDS);

        for (Target t : targets) {
            Set<String> users;
            try { users = DiscordPublisher.reactors(t.channel(), t.message()); }
            catch (DiscordPublisher.Gone g) {
                JournalServer.onWorker(() -> {
                    Article a = JournalServer.store().get(t.id());
                    if (a != null && t.message().equals(a.discordMessageId)) {
                        a.discordMessageId = "";
                        a.discordError = "message supprimé sur Discord";
                        JournalServer.store().save();
                    }
                });
                continue;
            }
            if (cfg.exclureReactionAuteur) users.removeAll(DiscordBridge.discordIdsOf(t.author()));
            Set<String> fusers = users;
            JournalServer.onWorker(() -> reward(t.id(), fusers));
        }
    }

    /** Sur le fil de travail : paie les nouveaux membres. */
    private static void reward(long articleId, Set<String> users) {
        ArticleStore st = JournalServer.store();
        Article a = st == null ? null : st.get(articleId);
        if (a == null || !Article.PUBLIE.equals(a.status)) return;
        JournalConfig cfg = JournalConfig.get();
        a.reactions = users.size();
        long paid = 0;
        int count = 0;
        for (String user : users) {
            if (a.rewardedUsers.contains(user)) continue;
            long amount = cfg.ecusParReaction;
            if (cfg.plafondEcusParArticle > 0) amount = Math.min(amount, cfg.plafondEcusParArticle - a.earned);
            if (amount <= 0) break;
            boolean fresh;
            try {
                fresh = EconomyBridge.credit(a.companyId, amount, "journal:" + a.discordMessageId + ":" + user,
                        "Journal : réaction Discord sur « " + a.title + " »");
            } catch (RuntimeException e) {
                CitizenJournal.LOGGER.warn("[CitizenJournal] versement impossible pour l'article {} : {}", a.id, e.getMessage());
                break; // nouvel essai au prochain passage
            }
            a.rewardedUsers.add(user);
            if (!fresh) continue; // deja paye auparavant (cle connue de Citizen Economy)
            a.earned += amount;
            paid += amount;
            count++;
        }
        st.save();
        if (paid > 0) {
            CitizenJournal.LOGGER.info("[CitizenJournal] « {} » : {} nouvelle(s) réaction(s), {} écus versés à {}", a.title, count, paid, a.companyName);
            if (!a.authorId.isBlank()) {
                try {
                    JournalServer.tell(UUID.fromString(a.authorId), Component.literal("⚜ « " + a.title + " » : " + count + " nouvelle(s) réaction(s) sur Discord, +"
                            + paid + " écus pour " + a.companyName + ".").withStyle(ChatFormatting.GOLD));
                } catch (IllegalArgumentException ignored) { }
            }
        }
    }
}
