package fr.citizen.journal.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.citizen.journal.Article;
import fr.citizen.journal.JournalConfig;
import fr.citizen.journal.Limits;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Publication des articles sur Discord (API REST du bot) et lecture des reactions. Appels bloquants. */
public final class DiscordPublisher {
    private static final String API = "https://discord.com/api/v10";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    /** Le message n'existe plus (supprime sur Discord). */
    public static final class Gone extends Exception {
        public Gone() { super("message supprimé sur Discord"); }
    }

    public interface ImageReader { byte[] read(String imageId) throws IOException; }

    private DiscordPublisher() { }

    public static String checkReady() {
        if (DiscordBridge.token().isEmpty()) return "aucun token de bot (Citizen Discord absent ou tokenBot vide)";
        if (JournalConfig.get().idSalonJournal.isBlank()) return "idSalonJournal n'est pas renseigné dans config/citizenjournal.json";
        return null;
    }

    /** Publie l'article. @return { idSalon, idMessage } */
    public static String[] publish(Article a, ImageReader images) throws Exception {
        String notReady = checkReady();
        if (notReady != null) throw new IllegalStateException(notReady);
        JournalConfig cfg = JournalConfig.get();
        String channel = cfg.idSalonJournal.trim();

        List<String> imgs = a.images();
        if (imgs.size() > cfg.maxImagesParArticle) imgs = imgs.subList(0, cfg.maxImagesParArticle);
        imgs = imgs.subList(0, Math.min(imgs.size(), 10));

        JsonObject main = new JsonObject();
        main.addProperty("title", cut((a.category.isBlank() ? "" : "【" + a.category + "】 ") + a.title, 256));
        main.addProperty("description", cut(body(a), 3900));
        main.addProperty("color", cfg.embedColor());
        main.addProperty("timestamp", Instant.ofEpochMilli(a.publishedAt).toString());
        JsonObject author = new JsonObject();
        author.addProperty("name", cut("📰 " + a.companyName, 256));
        main.add("author", author);
        JsonObject footer = new JsonObject();
        footer.addProperty("text", cut("Par " + a.authorName + " · réagissez pour soutenir le journal · /journal en jeu", 2048));
        main.add("footer", footer);
        JsonArray embeds = new JsonArray();
        embeds.add(main);
        for (int i = 0; i < imgs.size(); i++) {
            JsonObject img = new JsonObject();
            img.addProperty("url", "attachment://image" + i + ".png");
            if (i == 0) main.add("image", img);
            else {
                JsonObject e = new JsonObject();
                e.add("image", img);
                e.addProperty("color", cfg.embedColor());
                embeds.add(e);
            }
        }

        JsonObject payload = new JsonObject();
        payload.add("embeds", embeds);
        JsonObject allowed = new JsonObject();
        JsonArray roles = new JsonArray();
        String role = cfg.idRoleMention.trim();
        if (role.matches("\\d{5,25}")) {
            payload.addProperty("content", "<@&" + role + ">");
            roles.add(role);
        }
        allowed.add("parse", new JsonArray());
        allowed.add("roles", roles);
        payload.add("allowed_mentions", allowed);
        JsonArray attachments = new JsonArray();
        for (int i = 0; i < imgs.size(); i++) {
            JsonObject at = new JsonObject();
            at.addProperty("id", i);
            at.addProperty("filename", "image" + i + ".png");
            attachments.add(at);
        }
        payload.add("attachments", attachments);

        String boundary = "----CitizenJournal" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        part(out, boundary, "payload_json", null, "application/json", payload.toString().getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < imgs.size(); i++)
            part(out, boundary, "files[" + i + "]", "image" + i + ".png", "image/png", images.read(imgs.get(i)));
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpRequest.Builder req = base("/channels/" + channel + "/messages")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
        JsonObject msg = send(req, 60).getAsJsonObject();
        String messageId = msg.get("id").getAsString();

        String emoji = cfg.emojiAuto.trim();
        if (!emoji.isEmpty()) {
            try { send(base("/channels/" + channel + "/messages/" + messageId + "/reactions/" + enc(emoji) + "/@me").PUT(HttpRequest.BodyPublishers.noBody()), 20); }
            catch (Exception ignored) { } // emoji invalide ou droit « Ajouter des réactions » manquant : l'article reste publie
        }
        return new String[]{channel, messageId};
    }

    public static void delete(String channel, String messageId) throws Exception {
        if (channel.isBlank() || messageId.isBlank() || DiscordBridge.token().isEmpty()) return;
        try { send(base("/channels/" + channel + "/messages/" + messageId).DELETE(), 20); }
        catch (Gone ignored) { }
    }

    /** Membres (hors bots) qui ont mis au moins une reaction sous le message. */
    public static Set<String> reactors(String channel, String messageId) throws Exception {
        JsonObject msg = send(base("/channels/" + channel + "/messages/" + messageId).GET(), 20).getAsJsonObject();
        Set<String> users = new LinkedHashSet<>();
        if (!msg.has("reactions")) return users;
        for (JsonElement re : msg.getAsJsonArray("reactions")) {
            JsonObject emoji = re.getAsJsonObject().getAsJsonObject("emoji");
            String key = !emoji.has("id") || emoji.get("id").isJsonNull()
                    ? emoji.get("name").getAsString()
                    : emoji.get("name").getAsString() + ":" + emoji.get("id").getAsString();
            String after = null;
            for (int page = 0; page < 50; page++) {
                String path = "/channels/" + channel + "/messages/" + messageId + "/reactions/" + enc(key) + "?limit=100" + (after == null ? "" : "&after=" + after);
                JsonArray list = send(base(path).GET(), 20).getAsJsonArray();
                for (JsonElement u : list) {
                    JsonObject user = u.getAsJsonObject();
                    after = user.get("id").getAsString();
                    if (user.has("bot") && user.get("bot").getAsBoolean()) continue;
                    users.add(after);
                }
                if (list.size() < 100) break;
            }
        }
        return users;
    }

    // ------------------------------------------------------------------ mise en forme

    /** Texte de l'article pour Discord (markdown). */
    static String body(Article a) {
        StringBuilder sb = new StringBuilder();
        if (!a.subtitle.isBlank()) sb.append("**").append(clean(a.subtitle)).append("**\n\n");
        for (Article.Block b : a.blocks) {
            switch (b.type) {
                case Limits.TEXTE -> { if (!b.text.isBlank()) sb.append(clean(b.text)).append("\n\n"); }
                case Limits.IMAGE -> { if (!b.text.isBlank()) sb.append("*🖼️ ").append(clean(b.text)).append("*\n\n"); }
                case Limits.INTERVIEW -> {
                    if (!b.text.isBlank()) sb.append("**❓ ").append(clean(b.text)).append("**\n");
                    if (!b.answer.isBlank()) {
                        String who = b.who.isBlank() ? "" : "**" + clean(b.who) + " :** ";
                        for (String line : (who + clean(b.answer)).split("\n")) sb.append("> ").append(line).append('\n');
                    }
                    sb.append('\n');
                }
                default -> { }
            }
        }
        String s = sb.toString().trim();
        if (s.length() > 3800) s = s.substring(0, 3750).trim() + "…\n\n*La suite est à lire en jeu : /journal*";
        return s.isEmpty() ? "*(article sans texte)*" : s;
    }

    /** Evite que le texte d'un joueur ne mentionne @everyone ou un role. */
    private static String clean(String s) {
        return s.replace("@everyone", "@\u200Beveryone").replace("@here", "@\u200Bhere").replace("<@", "<\u200B@");
    }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    // ------------------------------------------------------------------ HTTP

    private static void part(ByteArrayOutputStream out, String boundary, String name, String filename, String type, byte[] data) throws IOException {
        StringBuilder h = new StringBuilder("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"").append(name).append('"');
        if (filename != null) h.append("; filename=\"").append(filename).append('"');
        h.append("\r\nContent-Type: ").append(type).append("\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static HttpRequest.Builder base(String path) {
        return HttpRequest.newBuilder(URI.create(API + path))
                .header("Authorization", "Bot " + DiscordBridge.token())
                .header("User-Agent", "DiscordBot (https://github.com/yann62155-collab, 1.0) CitizenJournal");
    }

    private static JsonElement send(HttpRequest.Builder b, int timeoutSeconds) throws Exception {
        HttpRequest req = b.timeout(Duration.ofSeconds(timeoutSeconds)).build();
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            int code = res.statusCode();
            if (code == 429) {
                double wait = 1;
                try { wait = JsonParser.parseString(res.body()).getAsJsonObject().get("retry_after").getAsDouble(); } catch (Exception ignored) { }
                Thread.sleep((long) (Math.min(wait, 30) * 1000) + 150);
                continue;
            }
            if (code == 404) throw new Gone();
            if (code == 401) throw new IllegalStateException("token du bot refusé par Discord (401)");
            if (code == 403) throw new IllegalStateException("le bot n'a pas les droits dans le salon (voir, envoyer, intégrer des liens, joindre des fichiers, ajouter des réactions, lire l'historique)");
            if (code >= 400) throw new IllegalStateException("Discord a répondu " + code + " : " + cut(res.body() == null ? "" : res.body(), 300));
            String body = res.body();
            return body == null || body.isBlank() ? new JsonObject() : JsonParser.parseString(body);
        }
        throw new IllegalStateException("Discord limite les envois (trop de requêtes), réessayez plus tard");
    }
}
