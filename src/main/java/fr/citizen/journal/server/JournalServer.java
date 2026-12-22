package fr.citizen.journal.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.citizen.journal.Article;
import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.JournalConfig;
import fr.citizen.journal.Limits;
import fr.citizen.journal.net.Payloads;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Cote serveur du journal. Toutes les donnees sont manipulees sur un seul fil (worker) ; Discord a son propre fil.
 */
public final class JournalServer {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static volatile MinecraftServer server;
    private static ArticleStore store;
    private static ImageStore images;
    private static ExecutorService worker;
    private static ScheduledExecutorService discord;
    private static final Map<UUID, ArrayDequeLite> RATE = new ConcurrentHashMap<>();

    private JournalServer() { }

    // ================================================================== cycle de vie

    public static synchronized void start(MinecraftServer s) {
        server = s;
        Path dir = s.getWorldPath(LevelResource.ROOT).resolve("citizenjournal");
        worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "CitizenJournal-travail"); t.setDaemon(true); return t; });
        discord = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "CitizenJournal-discord"); t.setDaemon(true); return t; });
        worker.execute(() -> {
            store = new ArticleStore(dir);
            images = new ImageStore(dir);
            cleanOrphanImages(dir.resolve("images"));
            CitizenJournal.LOGGER.info("[CitizenJournal] {} article(s) publié(s). Citizen Economy : {}. Discord : {}",
                    store.published().size(), EconomyBridge.available() ? "oui" : "absent",
                    DiscordPublisher.checkReady() == null ? "prêt" : DiscordPublisher.checkReady());
        });
        scheduleReactions();
    }

    public static synchronized void stop() {
        if (worker != null) {
            worker.execute(() -> { if (store != null) store.save(); });
            worker.shutdown();
            try { worker.awaitTermination(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        if (discord != null) discord.shutdownNow();
        worker = null;
        discord = null;
        store = null;
        images = null;
        server = null;
    }

    public static void forget(UUID player) {
        RATE.remove(player);
        ExecutorService w = worker;
        if (w != null) w.execute(() -> { if (images != null) images.forget(player); });
    }

    private static void scheduleReactions() {
        int every = JournalConfig.get().intervalleVerificationSecondes;
        discord.scheduleWithFixedDelay(() -> {
            try { ReactionWatcher.tick(); } catch (Throwable t) { CitizenJournal.LOGGER.warn("[CitizenJournal] réactions : {}", t.toString()); }
        }, 30, every, TimeUnit.SECONDS);
    }

    static void onWorker(Runnable r) {
        ExecutorService w = worker;
        if (w != null) w.execute(() -> {
            try { r.run(); } catch (Throwable t) { CitizenJournal.LOGGER.error("[CitizenJournal] erreur", t); }
        });
    }

    static ArticleStore store() { return store; }
    static ImageStore images() { return images; }
    static MinecraftServer server() { return server; }

    /** Images importees jamais utilisees dans un article (plus vieilles d'un jour). */
    private static void cleanOrphanImages(Path dir) {
        try (var files = Files.list(dir)) {
            long limit = System.currentTimeMillis() - 24L * 3600_000L;
            for (Path f : (Iterable<Path>) files::iterator) {
                String n = f.getFileName().toString();
                if (!n.endsWith(".png")) continue;
                String id = n.substring(0, n.length() - 4);
                if (Limits.isImageId(id) && !store.imageUsed(id) && Files.getLastModifiedTime(f).toMillis() < limit) Files.deleteIfExists(f);
            }
        } catch (Exception ignored) { }
    }

    // ================================================================== entrees reseau

    /** Le joueur a-t-il le mod (ecrans du journal) ? */
    public static boolean hasMod(ServerPlayer p) {
        try { return p.connection.hasChannel(Payloads.Screen.TYPE); } catch (Throwable t) { return true; }
    }

    private static void send(ServerPlayer p, CustomPacketPayload payload) {
        if (hasMod(p)) PacketDistributor.sendToPlayer(p, payload);
    }

    public static void onAction(ServerPlayer p, String action, String json) {
        if (!allow(p.getUUID())) return;
        onWorker(() -> {
            if (store == null) return;
            JsonObject in;
            try { in = json == null || json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject(); }
            catch (RuntimeException e) { return; }
            JsonObject out;
            try { out = handle(p, action, in); }
            catch (Refus r) { out = r.back == null ? kiosque(p) : r.back; out.addProperty("msg", r.getMessage()); out.addProperty("kind", "err"); }
            catch (RuntimeException e) {
                CitizenJournal.LOGGER.error("[CitizenJournal] action {} de {}", action, p.getGameProfile().getName(), e);
                out = kiosque(p);
                out.addProperty("msg", "Erreur : " + (e.getMessage() == null ? e.toString() : e.getMessage()));
                out.addProperty("kind", "err");
            }
            send(p, new Payloads.Screen(out.toString()));
        });
    }

    public static void onUploadChunk(ServerPlayer p, Payloads.UploadChunk c) {
        onWorker(() -> {
            if (images == null) return;
            try {
                if (c.index() == 0 && !isAdmin(p) && journals(p).isEmpty())
                    throw new IllegalArgumentException("Seuls les membres d'un journal peuvent importer des images.");
                String id = images.chunk(p.getUUID(), c.uploadId(), c.index(), c.total(), c.data());
                if (id != null) send(p, new Payloads.UploadDone(c.uploadId(), id, ""));
            } catch (IllegalArgumentException e) {
                send(p, new Payloads.UploadDone(c.uploadId(), "", e.getMessage()));
            } catch (Exception e) {
                CitizenJournal.LOGGER.warn("[CitizenJournal] import d'image de {} : {}", p.getGameProfile().getName(), e.toString());
                send(p, new Payloads.UploadDone(c.uploadId(), "", "Image refusée par le serveur."));
            }
        });
    }

    public static void onImageRequest(ServerPlayer p, String imageId) {
        if (!Limits.isImageId(imageId)) return;
        onWorker(() -> {
            if (images == null) return;
            byte[] data;
            try { data = images.exists(imageId) ? images.read(imageId) : null; } catch (Exception e) { data = null; }
            if (data == null) { send(p, new Payloads.ImageData(imageId, 0, 0, new byte[0])); return; }
            int total = (data.length + Limits.DOWNLOAD_CHUNK - 1) / Limits.DOWNLOAD_CHUNK;
            for (int i = 0; i < total; i++) {
                int from = i * Limits.DOWNLOAD_CHUNK;
                byte[] part = java.util.Arrays.copyOfRange(data, from, Math.min(data.length, from + Limits.DOWNLOAD_CHUNK));
                send(p, new Payloads.ImageData(imageId, i, total, part));
            }
        });
    }

    /** Ouverture depuis Citizen Economy ou une commande. companyId &lt; 0 = kiosque. */
    public static String open(ServerPlayer p, long companyId) {
        if (!hasMod(p)) return "Le journal se lit avec le mod Citizen Journal (ou sur Discord).";
        if (worker == null) return "Le journal n'est pas démarré.";
        onWorker(() -> {
            if (store == null) return;
            JsonObject out;
            try { out = companyId < 0 ? kiosque(p) : redaction(p, companyId, null); }
            catch (Refus r) { out = kiosque(p); out.addProperty("msg", r.getMessage()); out.addProperty("kind", "err"); }
            send(p, new Payloads.Screen(out.toString()));
        });
        return null;
    }

    /** Ouvre directement un article publie. */
    public static String openArticle(ServerPlayer p, long id) {
        if (!hasMod(p)) return "Le journal se lit avec le mod Citizen Journal (ou sur Discord).";
        if (worker == null) return "Le journal n'est pas démarré.";
        onWorker(() -> {
            JsonObject in = new JsonObject();
            in.addProperty("id", id);
            JsonObject out;
            try { out = handle(p, "lire", in); }
            catch (Refus r) { out = kiosque(p); out.addProperty("msg", r.getMessage()); out.addProperty("kind", "err"); }
            send(p, new Payloads.Screen(out.toString()));
        });
        return null;
    }

    // ================================================================== actions

    /** Refus lisible par le joueur, avec l'ecran a reafficher. */
    static final class Refus extends RuntimeException {
        final JsonObject back;
        Refus(String msg, JsonObject back) { super(msg); this.back = back; }
        Refus(String msg) { this(msg, null); }
    }

    private static JsonObject handle(ServerPlayer p, String action, JsonObject in) {
        switch (action) {
            case "kiosque" -> { return kiosque(p); }
            case "lire" -> {
                Article a = store.get(num(in, "id"));
                if (a == null) throw new Refus("Article introuvable.");
                boolean canSee = Article.PUBLIE.equals(a.status) || member(p, a.companyId) != null;
                if (!canSee) throw new Refus("Cet article n'est pas publié.");
                rewardRead(p, a);
                JsonObject o = screen("article");
                o.add("article", full(a));
                o.addProperty("back", in.has("back") ? str(in, "back") : "kiosque");
                o.addProperty("company", a.companyId);
                return o;
            }
            case "redaction" -> { return redaction(p, num(in, "company"), null); }
            case "nouveau" -> {
                long cid = num(in, "company");
                EconomyBridge.Journal j = needMember(p, cid);
                Article a = store.create();
                a.companyId = cid;
                a.companyName = j.name();
                a.authorId = p.getUUID().toString();
                a.authorName = p.getGameProfile().getName();
                a.blocks.add(new Article.Block(Limits.TEXTE));
                store.save();
                return editor(p, a, j, "Nouvel article créé.");
            }
            case "editer" -> {
                Article a = editable(p, num(in, "id"));
                return editor(p, a, member(p, a.companyId), null);
            }
            case "sauver" -> {
                Article a = editable(p, num(in, "id"));
                apply(a, in.getAsJsonObject("article"), p);
                store.save();
                return editor(p, a, member(p, a.companyId), "Article enregistré.");
            }
            case "proposer" -> {
                Article a = editable(p, num(in, "id"));
                if (in.has("article")) apply(a, in.getAsJsonObject("article"), p);
                checkComplete(a, p);
                a.status = Article.PROPOSE;
                a.updatedAt = System.currentTimeMillis();
                store.save();
                return redaction(p, a.companyId, "Article proposé : le patron ou le gérant du journal peut maintenant le publier.");
            }
            case "publier" -> {
                Article a = editable(p, num(in, "id"));
                EconomyBridge.Journal j = member(p, a.companyId);
                if (!canPublish(p, j)) throw new Refus("Seuls le patron et le gérant du journal publient (proposez l'article).", editor(p, a, j, null));
                if (in.has("article")) apply(a, in.getAsJsonObject("article"), p);
                checkComplete(a, p);
                publish(p.getGameProfile().getName(), p.getUUID(), a);
                return redaction(p, a.companyId, "Article publié" + (DiscordPublisher.checkReady() == null ? " ; envoi sur Discord en cours…" : " en jeu (Discord : " + DiscordPublisher.checkReady() + ")."));
            }
            case "retour_brouillon" -> {
                Article a = editable(p, num(in, "id"));
                a.status = Article.BROUILLON;
                a.updatedAt = System.currentTimeMillis();
                store.save();
                return redaction(p, a.companyId, "L'article est revenu en brouillon.");
            }
            case "supprimer" -> {
                Article a = store.get(num(in, "id"));
                if (a == null) throw new Refus("Article introuvable.");
                EconomyBridge.Journal j = needMember(p, a.companyId);
                boolean mine = a.authorId.equals(p.getUUID().toString());
                if (Article.PUBLIE.equals(a.status) ? !(isAdmin(p) || j.manager()) : !(mine || isAdmin(p) || j.manager()))
                    throw new Refus("Vous ne pouvez pas supprimer cet article.", redaction(p, a.companyId, null));
                delete(a);
                return redaction(p, a.companyId, "Article supprimé" + (a.discordMessageId.isBlank() ? "." : " (et retiré de Discord)."));
            }
            default -> throw new Refus("Action inconnue.");
        }
    }

    private static void publish(String publisherName, UUID publisher, Article a) {
        long now = System.currentTimeMillis();
        a.status = Article.PUBLIE;
        a.publishedAt = now;
        a.updatedAt = now;
        a.publishedBy = publisherName;
        a.discordError = "";
        store.save();
        if (JournalConfig.get().annonceEnJeu) announce(a);
        if (DiscordPublisher.checkReady() != null) { a.discordError = DiscordPublisher.checkReady(); store.save(); return; }
        long id = a.id;
        Article snapshot = GSON.fromJson(GSON.toJson(a), Article.class);
        discord.execute(() -> {
            String[] res = null;
            String err = null;
            try { res = DiscordPublisher.publish(snapshot, img -> images.read(img)); }
            catch (Exception e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); CitizenJournal.LOGGER.warn("[CitizenJournal] publication Discord : {}", err); }
            String[] fres = res;
            String ferr = err;
            onWorker(() -> {
                Article cur = store.get(id);
                if (cur == null) { // supprime pendant l'envoi : on retire aussi de Discord
                    if (fres != null) discord.execute(() -> { try { DiscordPublisher.delete(fres[0], fres[1]); } catch (Exception ignored) { } });
                    return;
                }
                if (fres != null) { cur.discordChannelId = fres[0]; cur.discordMessageId = fres[1]; cur.discordError = ""; }
                else cur.discordError = ferr;
                store.save();
                tell(publisher, fres != null
                        ? Component.literal("⚜ « " + cur.title + " » est publié sur Discord. Chaque réaction rapporte " + JournalConfig.get().ecusParReaction + " écus au journal.").withStyle(ChatFormatting.GOLD)
                        : Component.literal("⚜ Discord a refusé « " + cur.title + " » : " + ferr).withStyle(ChatFormatting.RED));
            });
        });
    }

    /** Lecture en jeu d'un article publie : ecusParLecture pour le journal, une fois par joueur (hors membres du journal). */
    private static void rewardRead(ServerPlayer p, Article a) {
        long amount = JournalConfig.get().ecusParLecture;
        String uid = p.getUUID().toString();
        if (amount <= 0 || !Article.PUBLIE.equals(a.status) || a.readers.contains(uid) || !EconomyBridge.available()) return;
        if (uid.equals(a.authorId) || member(p, a.companyId) != null) return; // pas de gain sur ses propres articles
        try {
            boolean fresh = EconomyBridge.credit(a.companyId, amount, "lecture:" + a.id + ":" + uid,
                    "Journal : lecture en jeu de « " + a.title + " »");
            a.readers.add(uid);
            if (fresh) a.readEarned += amount;
            store.save();
        } catch (RuntimeException e) {
            CitizenJournal.LOGGER.warn("[CitizenJournal] versement de lecture impossible pour l'article {} : {}", a.id, e.getMessage());
        }
    }

    private static void delete(Article a) {
        store.delete(a.id);
        for (String img : a.images()) if (!store.imageUsed(img)) images.delete(img);
        store.save();
        if (!a.discordMessageId.isBlank()) {
            String c = a.discordChannelId, m = a.discordMessageId;
            discord.execute(() -> { try { DiscordPublisher.delete(c, m); } catch (Exception e) { CitizenJournal.LOGGER.warn("[CitizenJournal] suppression Discord : {}", e.toString()); } });
        }
    }

    private static void announce(Article a) {
        MinecraftServer s = server;
        if (s == null) return;
        MutableComponent link = Component.literal("[Lire]").withStyle(st -> st.withColor(ChatFormatting.YELLOW).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/journal lire " + a.id))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Ouvrir l'article"))));
        Component msg = Component.literal("⚜ ").append(Component.literal(a.companyName).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal(" publie : « " + a.title + " » ").withStyle(ChatFormatting.WHITE)).append(link);
        s.execute(() -> s.getPlayerList().broadcastSystemMessage(msg, false));
    }

    static void tell(UUID player, Component msg) {
        MinecraftServer s = server;
        if (s == null || player == null) return;
        s.execute(() -> {
            ServerPlayer sp = s.getPlayerList().getPlayer(player);
            if (sp != null) sp.sendSystemMessage(msg);
        });
    }

    // ================================================================== panneau web de Citizen Economy

    private static <T> T sync(Supplier<T> job) {
        ExecutorService w = worker;
        if (w == null) throw new IllegalStateException("Le journal n'est pas démarré.");
        try {
            return w.submit(() -> {
                if (store == null) throw new IllegalStateException("Le journal n'est pas démarré.");
                return job.get();
            }).get(10, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            throw c instanceof RuntimeException r ? r : new IllegalStateException(c.toString(), c);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Journal interrompu.");
        } catch (TimeoutException e) {
            throw new IllegalStateException("Le journal ne répond pas.");
        }
    }

    /** Articles d'un journal : id, titre, rubrique, statut, auteur, modifié, publié, réactions, écus gagnés, erreur Discord. */
    public static List<String[]> webArticles(long companyId) {
        return sync(() -> {
            List<String[]> out = new ArrayList<>();
            for (Article a : store.ofCompany(companyId))
                out.add(new String[]{Long.toString(a.id), a.title, a.category, a.status, a.authorName, Long.toString(a.updatedAt),
                        Long.toString(a.publishedAt), Integer.toString(a.reactions), Long.toString(a.earned), a.discordError});
            return out;
        });
    }

    /**
     * Contenu d'un article du journal. Première ligne : titre, sous-titre, rubrique, auteur, statut ;
     * puis un bloc par ligne : type, texte (ou légende / question), personne interviewée, réponse, image.
     */
    public static List<String[]> webArticle(long companyId, long articleId) {
        return sync(() -> {
            Article a = store.get(articleId);
            if (a == null || a.companyId != companyId) throw new IllegalStateException("Article introuvable.");
            List<String[]> out = new ArrayList<>();
            out.add(new String[]{a.title, a.subtitle, a.category, a.authorName, a.status});
            for (Article.Block b : a.blocks) out.add(new String[]{b.type, b.text, b.who, b.answer, b.image});
            return out;
        });
    }

    /** Nouvel article (brouillon) écrit depuis le panneau web. @return son identifiant */
    public static long webCreate(long companyId, String companyName, String authorName, UUID author) {
        return sync(() -> {
            Article a = store.create();
            a.companyId = companyId;
            a.companyName = companyName == null ? "" : companyName;
            a.authorId = author == null ? "" : author.toString();
            a.authorName = authorName == null ? "" : authorName;
            a.blocks.add(new Article.Block(Limits.TEXTE));
            store.save();
            return a.id;
        });
    }

    private static Article webEditable(long companyId, long articleId) {
        Article a = store.get(articleId);
        if (a == null || a.companyId != companyId) throw new IllegalStateException("Article introuvable.");
        if (Article.PUBLIE.equals(a.status)) throw new IllegalStateException("Un article publié ne se modifie plus (supprimez-le puis republiez).");
        return a;
    }

    private static int webIndex(Article a, String raw) {
        int i;
        try { i = Integer.parseInt(raw == null ? "" : raw.trim()); } catch (NumberFormatException e) { throw new IllegalStateException("Bloc introuvable."); }
        if (i < 0 || i >= a.blocks.size()) throw new IllegalStateException("Bloc introuvable.");
        return i;
    }

    private static int totalChars(Article a) {
        int n = a.title.length() + a.subtitle.length();
        for (Article.Block b : a.blocks) n += b.text.length() + b.answer.length() + b.who.length();
        return n;
    }

    private static String limited(String raw, int max, String what) {
        String v = raw == null ? "" : raw.replace("\r", "").replace("§", "").strip();
        if (v.length() > max) throw new IllegalStateException(what + " : " + max + " caractères au maximum.");
        return v;
    }

    /**
     * Modification d'un article depuis le panneau web. op : meta (titre, sous_titre, rubrique), ajouter (type),
     * bloc (index, texte, qui, reponse), monter / descendre / retirer (index), proposer.
     * @return le message à afficher
     */
    public static String webEdit(long companyId, long articleId, String op, Map<String, String> in) {
        return sync(() -> {
            Article a = webEditable(companyId, articleId);
            String msg;
            switch (op) {
                case "meta" -> {
                    String cat = in.getOrDefault("rubrique", "").strip();
                    if (!cat.isEmpty() && !Limits.CATEGORIES.contains(cat))
                        throw new IllegalStateException("Rubrique inconnue. Au choix : " + String.join(", ", Limits.CATEGORIES) + ".");
                    String oldTitle = a.title, oldSub = a.subtitle;
                    a.title = limited(in.get("titre"), Limits.TITLE, "Titre");
                    a.subtitle = limited(in.get("sous_titre"), Limits.SUBTITLE, "Sous-titre");
                    if (totalChars(a) > Limits.TOTAL_CHARS) { a.title = oldTitle; a.subtitle = oldSub; throw new IllegalStateException("Article trop long."); }
                    if (!cat.isEmpty()) a.category = cat;
                    msg = "Titre et rubrique enregistrés.";
                }
                case "ajouter" -> {
                    String type = in.getOrDefault("type", Limits.TEXTE);
                    if (!type.equals(Limits.TEXTE) && !type.equals(Limits.IMAGE) && !type.equals(Limits.INTERVIEW)) throw new IllegalStateException("Type de bloc inconnu.");
                    if (a.blocks.size() >= Limits.MAX_BLOCKS) throw new IllegalStateException(Limits.MAX_BLOCKS + " blocs au maximum par article.");
                    a.blocks.add(new Article.Block(type));
                    msg = "Bloc ajouté.";
                }
                case "bloc" -> {
                    Article.Block b = a.blocks.get(webIndex(a, in.get("index")));
                    String oldText = b.text, oldWho = b.who, oldAnswer = b.answer;
                    switch (b.type) {
                        case Limits.IMAGE -> b.text = limited(in.get("texte"), Limits.CAPTION, "Légende");
                        case Limits.INTERVIEW -> {
                            b.text = limited(in.get("texte"), Limits.QUESTION, "Question");
                            b.who = limited(in.get("qui"), Limits.WHO, "Personne interviewée");
                            b.answer = limited(in.get("reponse"), Limits.PARAGRAPH, "Réponse");
                        }
                        default -> b.text = limited(in.get("texte"), Limits.PARAGRAPH, "Paragraphe");
                    }
                    if (totalChars(a) > Limits.TOTAL_CHARS) {
                        b.text = oldText; b.who = oldWho; b.answer = oldAnswer;
                        throw new IllegalStateException("Article trop long (" + Limits.TOTAL_CHARS + " caractères au total).");
                    }
                    msg = "Bloc enregistré.";
                }
                case "monter", "descendre" -> {
                    int i = webIndex(a, in.get("index"));
                    int j = op.equals("monter") ? i - 1 : i + 1;
                    if (j < 0 || j >= a.blocks.size()) return "Le bloc est déjà au bout.";
                    a.blocks.add(j, a.blocks.remove(i));
                    msg = "Bloc déplacé.";
                }
                case "retirer" -> {
                    Article.Block b = a.blocks.remove(webIndex(a, in.get("index")));
                    if (Limits.isImageId(b.image) && !store.imageUsed(b.image)) images.delete(b.image);
                    msg = "Bloc supprimé.";
                }
                case "proposer" -> {
                    boolean content = false;
                    for (Article.Block b : a.blocks) if (!b.text.isBlank() || !b.answer.isBlank() || !b.image.isBlank()) content = true;
                    if (a.title.isBlank()) throw new IllegalStateException("Donnez un titre à l'article.");
                    if (!content) throw new IllegalStateException("L'article est vide.");
                    a.status = Article.PROPOSE;
                    msg = "Article proposé : le patron ou le gérant du journal peut maintenant le publier.";
                }
                default -> throw new IllegalStateException("Action inconnue.");
            }
            a.updatedAt = System.currentTimeMillis();
            store.save();
            return msg;
        });
    }

    /** Image envoyée depuis le panneau web pour un bloc image (PNG ou JPG, réécrite en PNG). @return le message à afficher */
    public static String webImage(long companyId, long articleId, int index, byte[] raw) {
        if (raw == null || raw.length == 0) throw new IllegalStateException("Aucune image reçue.");
        if (raw.length > 10 * 1024 * 1024) throw new IllegalStateException("Image trop lourde (10 Mo au maximum).");
        return sync(() -> {
            Article a = webEditable(companyId, articleId);
            Article.Block b = a.blocks.get(webIndex(a, Integer.toString(index)));
            if (!Limits.IMAGE.equals(b.type)) throw new IllegalStateException("Ce bloc n'est pas une image.");
            String id;
            try { id = images.store(raw); }
            catch (IllegalArgumentException e) { throw new IllegalStateException(e.getMessage()); }
            catch (java.io.IOException e) { throw new IllegalStateException("Impossible d'enregistrer l'image."); }
            String old = b.image;
            b.image = id;
            a.updatedAt = System.currentTimeMillis();
            store.save();
            if (Limits.isImageId(old) && !store.imageUsed(old)) images.delete(old);
            return "Image enregistrée.";
        });
    }

    /** Image (PNG) d'un article du journal, ou null si elle n'appartient pas à ce journal. */
    public static byte[] webImageData(long companyId, String imageId) {
        if (!Limits.isImageId(imageId)) return null;
        return sync(() -> {
            boolean ours = false;
            for (Article a : store.ofCompany(companyId)) if (a.images().contains(imageId)) { ours = true; break; }
            if (!ours || !images.exists(imageId)) return null;
            try { return images.read(imageId); } catch (java.io.IOException e) { return null; }
        });
    }

    /**
     * Publier, remettre en brouillon ou supprimer un article depuis le panneau web.
     * L'appartenance au journal est vérifiée par Citizen Economy ; manager = patron, gérant ou Conseil.
     * @return le message à afficher
     */
    public static String webAction(long companyId, long articleId, String action, String byName, UUID by, boolean manager) {
        return sync(() -> {
            Article a = store.get(articleId);
            if (a == null || a.companyId != companyId) throw new IllegalStateException("Article introuvable.");
            boolean published = Article.PUBLIE.equals(a.status);
            switch (action) {
                case "publier" -> {
                    if (published) throw new IllegalStateException("Cet article est déjà publié.");
                    if (!manager && !JournalConfig.get().publicationParEmployes)
                        throw new IllegalStateException("Seuls le patron et le gérant du journal publient.");
                    boolean content = false;
                    for (Article.Block b : a.blocks) if (!b.text.isBlank() || !b.answer.isBlank() || !b.image.isBlank()) content = true;
                    if (a.title.isBlank() || !content) throw new IllegalStateException("L'article n'est pas terminé (titre ou contenu manquant).");
                    publish(byName, by, a);
                    return "« " + a.title + " » est publié" + (DiscordPublisher.checkReady() == null ? " ; envoi sur Discord en cours." : " en jeu (Discord : " + DiscordPublisher.checkReady() + ").");
                }
                case "brouillon" -> {
                    if (published) throw new IllegalStateException("Un article publié ne revient pas en brouillon (supprimez-le).");
                    a.status = Article.BROUILLON;
                    a.updatedAt = System.currentTimeMillis();
                    store.save();
                    return "« " + a.title + " » est revenu en brouillon.";
                }
                case "supprimer" -> {
                    boolean mine = by != null && a.authorId.equals(by.toString());
                    if (published ? !manager : !(manager || mine)) throw new IllegalStateException("Vous ne pouvez pas supprimer cet article.");
                    delete(a);
                    return "Article supprimé" + (a.discordMessageId.isBlank() ? "." : " (et retiré de Discord).");
                }
                default -> throw new IllegalStateException("Action inconnue.");
            }
        });
    }

    // ================================================================== droits

    public static boolean isAdmin(ServerPlayer p) { return p.hasPermissions(2); }

    private static List<EconomyBridge.Journal> journals(ServerPlayer p) {
        if (!EconomyBridge.available()) return List.of();
        try { return isAdmin(p) ? EconomyBridge.allJournals() : EconomyBridge.journalsOf(p.getUUID()); }
        catch (RuntimeException e) {
            CitizenJournal.LOGGER.warn("[CitizenJournal] Citizen Economy : {}", e.getMessage());
            return List.of();
        }
    }

    private static EconomyBridge.Journal member(ServerPlayer p, long companyId) {
        for (EconomyBridge.Journal j : journals(p)) if (j.id() == companyId) return j;
        return null;
    }

    private static EconomyBridge.Journal needMember(ServerPlayer p, long companyId) {
        if (!EconomyBridge.available()) throw new Refus("Citizen Economy (0.2.5 ou plus) est nécessaire pour la rédaction.");
        EconomyBridge.Journal j = member(p, companyId);
        if (j == null) throw new Refus("Vous n'êtes pas membre de ce journal (entreprise active d'emblème JOU).");
        return j;
    }

    private static boolean canPublish(ServerPlayer p, EconomyBridge.Journal j) {
        return isAdmin(p) || (j != null && (j.manager() || JournalConfig.get().publicationParEmployes));
    }

    private static Article editable(ServerPlayer p, long id) {
        Article a = store.get(id);
        if (a == null) throw new Refus("Article introuvable.");
        needMember(p, a.companyId);
        if (Article.PUBLIE.equals(a.status)) throw new Refus("Un article publié ne se modifie plus (supprimez-le puis republiez).", redaction(p, a.companyId, null));
        return a;
    }

    // ================================================================== validation

    /** Recopie les champs envoyes par le client apres verification. */
    private static void apply(Article a, JsonObject in, ServerPlayer p) {
        if (in == null) return;
        Article src;
        try { src = GSON.fromJson(in, Article.class); } catch (RuntimeException e) { throw new Refus("Article illisible."); }
        int maxImages = JournalConfig.get().maxImagesParArticle;
        String title = cut(src.title, Limits.TITLE), subtitle = cut(src.subtitle, Limits.SUBTITLE);
        String category = Limits.CATEGORIES.contains(src.category) ? src.category : Limits.CATEGORIES.get(0);
        List<Article.Block> blocks = new ArrayList<>();
        int chars = title.length() + subtitle.length(), imgs = 0;
        if (src.blocks != null) for (Article.Block b : src.blocks) {
            if (b == null || blocks.size() >= Limits.MAX_BLOCKS) continue;
            Article.Block nb = new Article.Block(b.type);
            switch (String.valueOf(b.type)) {
                case Limits.TEXTE -> nb.text = cut(b.text, Limits.PARAGRAPH);
                case Limits.IMAGE -> {
                    if (!Limits.isImageId(b.image) || !images.exists(b.image)) continue;
                    if (++imgs > maxImages) throw new Refus("Maximum " + maxImages + " images par article.", editor(p, a, member(p, a.companyId), null));
                    nb.image = b.image;
                    nb.text = cut(b.text, Limits.CAPTION);
                }
                case Limits.INTERVIEW -> {
                    nb.text = cut(b.text, Limits.QUESTION);
                    nb.answer = cut(b.answer, Limits.PARAGRAPH);
                    nb.who = cut(b.who, Limits.WHO);
                }
                default -> { continue; }
            }
            chars += nb.text.length() + nb.answer.length() + nb.who.length();
            blocks.add(nb);
        }
        if (chars > Limits.TOTAL_CHARS) throw new Refus("Article trop long (" + chars + " caractères, " + Limits.TOTAL_CHARS + " maximum).", editor(p, a, member(p, a.companyId), null));
        List<String> before = a.images();
        a.title = title;
        a.subtitle = subtitle;
        a.category = category;
        a.blocks = blocks;
        a.updatedAt = System.currentTimeMillis();
        for (String img : before) if (!store.imageUsed(img)) images.delete(img); // images retirees de l'article
    }

    private static void checkComplete(Article a, ServerPlayer p) {
        boolean content = false;
        for (Article.Block b : a.blocks) if (!b.text.isBlank() || !b.answer.isBlank() || !b.image.isBlank()) content = true;
        if (a.title.isBlank()) throw new Refus("Donnez un titre à l'article.", editor(p, a, member(p, a.companyId), null));
        if (!content) throw new Refus("L'article est vide.", editor(p, a, member(p, a.companyId), null));
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        s = s.replace("\r", "").replace("§", "").strip();
        return s.length() <= max ? s : s.substring(0, max);
    }

    // ================================================================== ecrans (JSON envoye au client)

    private static JsonObject screen(String name) {
        JsonObject o = new JsonObject();
        o.addProperty("screen", name);
        o.addProperty("journal", JournalConfig.get().nomDuJournal);
        return o;
    }

    private static JsonObject kiosque(ServerPlayer p) {
        JsonObject o = screen("kiosque");
        JsonArray arr = new JsonArray();
        int n = 0;
        for (Article a : store.published()) {
            if (n++ >= 60) break;
            arr.add(summary(a));
        }
        o.add("articles", arr);
        o.add("journals", journalsJson(journals(p)));
        o.addProperty("admin", isAdmin(p));
        return o;
    }

    private static JsonObject redaction(ServerPlayer p, long companyId, String msg) {
        EconomyBridge.Journal j = needMember(p, companyId);
        JsonObject o = screen("redaction");
        o.addProperty("company", j.id());
        o.addProperty("companyName", j.name());
        o.addProperty("canPublish", canPublish(p, j));
        o.addProperty("manager", isAdmin(p) || j.manager());
        o.addProperty("me", p.getUUID().toString());
        JsonArray arr = new JsonArray();
        for (Article a : store.ofCompany(companyId)) {
            JsonObject s = summary(a);
            s.addProperty("status", a.status);
            s.addProperty("authorId", a.authorId);
            s.addProperty("updated", a.updatedAt);
            s.addProperty("earned", a.earned);
            s.addProperty("reactions", a.reactions);
            s.addProperty("reads", a.readers.size());
            s.addProperty("readEarned", a.readEarned);
            s.addProperty("discord", !a.discordMessageId.isBlank());
            s.addProperty("discordError", a.discordError);
            arr.add(s);
        }
        o.add("articles", arr);
        o.add("journals", journalsJson(journals(p)));
        o.addProperty("ecus", JournalConfig.get().ecusParReaction);
        o.addProperty("ecusLecture", JournalConfig.get().ecusParLecture);
        if (msg != null) { o.addProperty("msg", msg); o.addProperty("kind", "ok"); }
        return o;
    }

    private static JsonObject editor(ServerPlayer p, Article a, EconomyBridge.Journal j, String msg) {
        JsonObject o = screen("editeur");
        o.add("article", full(a));
        o.addProperty("canPublish", canPublish(p, j));
        o.addProperty("maxImages", JournalConfig.get().maxImagesParArticle);
        JsonArray cats = new JsonArray();
        for (String c : Limits.CATEGORIES) cats.add(c);
        o.add("categories", cats);
        if (msg != null) { o.addProperty("msg", msg); o.addProperty("kind", "ok"); }
        return o;
    }

    private static JsonArray journalsJson(List<EconomyBridge.Journal> list) {
        JsonArray arr = new JsonArray();
        for (EconomyBridge.Journal j : list) {
            JsonObject o = new JsonObject();
            o.addProperty("id", j.id());
            o.addProperty("name", j.name());
            arr.add(o);
        }
        return arr;
    }

    private static JsonObject summary(Article a) {
        JsonObject o = new JsonObject();
        o.addProperty("id", a.id);
        o.addProperty("title", a.title);
        o.addProperty("subtitle", a.subtitle);
        o.addProperty("category", a.category);
        o.addProperty("company", a.companyName);
        o.addProperty("author", a.authorName);
        o.addProperty("date", a.publishedAt);
        List<String> imgs = a.images();
        o.addProperty("image", imgs.isEmpty() ? "" : imgs.get(0));
        return o;
    }

    private static JsonObject full(Article a) {
        JsonObject o = GSON.toJsonTree(a).getAsJsonObject();
        o.remove("rewardedUsers");
        o.remove("readers");
        return o;
    }

    private static long num(JsonObject o, String k) {
        try { return o.get(k).getAsLong(); } catch (RuntimeException e) { throw new Refus("Requête invalide."); }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    // ================================================================== anti-spam

    private static final class ArrayDequeLite {
        final long[] times = new long[10];
        int pos;
    }

    /** 10 actions par seconde au plus. */
    private static boolean allow(UUID id) {
        ArrayDequeLite q = RATE.computeIfAbsent(id, k -> new ArrayDequeLite());
        long now = System.currentTimeMillis();
        synchronized (q) {
            if (now - q.times[q.pos] < 1000) return false;
            q.times[q.pos] = now;
            q.pos = (q.pos + 1) % q.times.length;
            return true;
        }
    }
}
