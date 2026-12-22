package fr.citizen.journal.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import fr.citizen.journal.Article;
import fr.citizen.journal.CitizenJournal;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Articles du journal : &lt;monde&gt;/citizenjournal/articles.json.
 * Utilise uniquement depuis le fil de travail du journal (JournalServer.worker) : pas de verrou necessaire.
 */
public final class ArticleStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final class Data {
        long nextId = 1;
        List<Article> articles = new ArrayList<>();
    }

    private final Path file;
    private final Map<Long, Article> byId = new LinkedHashMap<>();
    private long nextId = 1;

    public ArticleStore(Path dir) {
        this.file = dir.resolve("articles.json");
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Data d = GSON.fromJson(r, new TypeToken<Data>() { }.getType());
            if (d == null) return;
            for (Article a : d.articles) {
                if (a == null) continue;
                if (a.blocks == null) a.blocks = new ArrayList<>();
                if (a.rewardedUsers == null) a.rewardedUsers = new java.util.LinkedHashSet<>();
                if (a.readers == null) a.readers = new java.util.LinkedHashSet<>();
                byId.put(a.id, a);
                nextId = Math.max(nextId, a.id + 1);
            }
            nextId = Math.max(nextId, d.nextId);
        } catch (Exception e) {
            CitizenJournal.LOGGER.error("[CitizenJournal] articles.json illisible : {}", e.toString());
            try { Files.copy(file, file.resolveSibling("articles.json.illisible"), StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) { }
        }
    }

    public void save() {
        Data d = new Data();
        d.nextId = nextId;
        d.articles = new ArrayList<>(byId.values());
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("articles.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) { GSON.toJson(d, w); }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            CitizenJournal.LOGGER.error("[CitizenJournal] impossible d'enregistrer les articles : {}", e.toString());
        }
    }

    public Article create() {
        Article a = new Article();
        a.id = nextId++;
        a.createdAt = a.updatedAt = System.currentTimeMillis();
        byId.put(a.id, a);
        return a;
    }

    public Article get(long id) { return byId.get(id); }

    public void delete(long id) { byId.remove(id); }

    /** Articles publies, du plus recent au plus ancien. */
    public List<Article> published() {
        List<Article> out = new ArrayList<>();
        for (Article a : byId.values()) if (Article.PUBLIE.equals(a.status)) out.add(a);
        out.sort(Comparator.comparingLong((Article a) -> a.publishedAt).reversed());
        return out;
    }

    /** Tous les articles d'un journal, les plus recemment modifies d'abord. */
    public List<Article> ofCompany(long companyId) {
        List<Article> out = new ArrayList<>();
        for (Article a : byId.values()) if (a.companyId == companyId) out.add(a);
        out.sort(Comparator.comparingLong((Article a) -> a.updatedAt).reversed());
        return out;
    }

    /** Une image est-elle encore utilisee par un article ? */
    public boolean imageUsed(String imageId) {
        for (Article a : byId.values()) if (a.images().contains(imageId)) return true;
        return false;
    }
}
