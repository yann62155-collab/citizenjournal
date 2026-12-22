package fr.citizen.journal.client;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.citizen.journal.Article;
import fr.citizen.journal.Limits;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Editeur d'article : titre, chapeau, rubrique, puis une suite de blocs (paragraphe, image importee, question d'interview).
 */
final class EditorScreen extends BaseScreen {
    private static final Gson GSON = new Gson();

    private final Article article;
    private final boolean canPublish;
    private final int maxImages;
    private final List<String> categories = new ArrayList<>();
    private int selected;
    private boolean dirty;
    private boolean uploading;

    private int left, right, colSplit, listTop, listBottom, panelTop, panelBottom;

    EditorScreen(JsonObject data) {
        super("Éditeur");
        this.article = GSON.fromJson(data.getAsJsonObject("article"), Article.class);
        if (article.blocks == null) article.blocks = new ArrayList<>();
        this.canPublish = data.has("canPublish") && data.get("canPublish").getAsBoolean();
        this.maxImages = data.has("maxImages") ? data.get("maxImages").getAsInt() : 6;
        if (data.has("categories")) for (JsonElement e : data.getAsJsonArray("categories")) categories.add(e.getAsString());
        if (categories.isEmpty()) categories.addAll(Limits.CATEGORIES);
    }

    boolean sameArticle(JsonObject o) {
        return o.has("article") && o.getAsJsonObject("article").has("id") && o.getAsJsonObject("article").get("id").getAsLong() == article.id;
    }

    // ================================================================== widgets

    @Override
    protected void init() {
        left = 14;
        right = width - 14;
        colSplit = left + Math.max(140, Math.min(190, (right - left) / 3));
        listTop = 76;
        listBottom = height - 62;
        panelTop = 68;
        panelBottom = height - 36;
        if (selected >= article.blocks.size()) selected = article.blocks.size() - 1;

        EditBox title = new EditBox(font, left, 18, right - left - 112, 18, Component.literal("Titre"));
        title.setMaxLength(Limits.TITLE);
        title.setHint(Component.literal("Titre de l'article").withStyle(s -> s.withColor(0x8A7A60)));
        title.setValue(article.title);
        title.setResponder(s -> { article.title = s; dirty = true; });
        addRenderableWidget(title);

        addRenderableWidget(Button.builder(Component.literal(Theme.clip(font, article.category, 96)), b -> {
            int i = categories.indexOf(article.category);
            article.category = categories.get((i + 1) % categories.size());
            b.setMessage(Component.literal(Theme.clip(font, article.category, 96)));
            dirty = true;
        }).bounds(right - 106, 17, 106, 20).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Rubrique (cliquer pour changer)"))).build());

        EditBox sub = new EditBox(font, left, 42, right - left, 18, Component.literal("Chapeau"));
        sub.setMaxLength(Limits.SUBTITLE);
        sub.setHint(Component.literal("Chapeau : une phrase qui résume l'article (facultatif)").withStyle(s -> s.withColor(0x8A7A60)));
        sub.setValue(article.subtitle);
        sub.setResponder(s -> { article.subtitle = s; dirty = true; });
        addRenderableWidget(sub);

        int bw = (colSplit - left - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("+ Texte"), b -> addBlock(Limits.TEXTE)).bounds(left, height - 58, bw, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+ Image"), b -> addImage(-1)).bounds(left + bw + 4, height - 58, bw, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+ Interview"), b -> addBlock(Limits.INTERVIEW)).bounds(left + 2 * (bw + 4), height - 58, bw, 18).build());

        initBlockEditor();

        int n = 4, gap = 6, w = Math.min(120, (width - 40 - gap * (n - 1)) / n), x = (width - (n * w + gap * (n - 1))) / 2, y = height - 26;
        addRenderableWidget(Button.builder(Component.literal("Enregistrer"), b -> save()).bounds(x, y, w, 20).build());
        x += w + gap;
        addRenderableWidget(Button.builder(Component.literal("Aperçu"), b -> minecraft.setScreen(new ArticleScreen(article, this))).bounds(x, y, w, 20).build());
        x += w + gap;
        addRenderableWidget(Button.builder(Component.literal(canPublish ? "Publier" : "Proposer"), b -> publishOrPropose()).bounds(x, y, w, 20).build());
        x += w + gap;
        addRenderableWidget(Button.builder(Component.literal("Retour"), b -> onClose()).bounds(x, y, w, 20).build());
    }

    /** Champs du bloc selectionne, a droite. */
    private void initBlockEditor() {
        if (selected < 0 || selected >= article.blocks.size()) return;
        Article.Block b = article.blocks.get(selected);
        int x = colSplit + 8, w = right - x, top = panelTop + 14;
        switch (b.type) {
            case Limits.TEXTE -> {
                MultiLineEditBox box = new MultiLineEditBox(font, x, top, w, panelBottom - top - 14,
                        Component.literal("Écrivez votre paragraphe… (Entrée = nouvelle ligne)"), Component.literal("Paragraphe"));
                box.setCharacterLimit(Limits.PARAGRAPH);
                box.setValue(b.text);
                box.setValueListener(s -> { b.text = s; dirty = true; });
                addRenderableWidget(box);
                setInitialFocus(box);
            }
            case Limits.INTERVIEW -> {
                EditBox who = new EditBox(font, x, top, w, 18, Component.literal("Personne"));
                who.setMaxLength(Limits.WHO);
                who.setHint(Component.literal("Nom de la personne interviewée").withStyle(s -> s.withColor(0x8A7A60)));
                who.setValue(b.who);
                who.setResponder(s -> { b.who = s; dirty = true; });
                addRenderableWidget(who);
                EditBox q = new EditBox(font, x, top + 34, w, 18, Component.literal("Question"));
                q.setMaxLength(Limits.QUESTION);
                q.setHint(Component.literal("Question du journaliste").withStyle(s -> s.withColor(0x8A7A60)));
                q.setValue(b.text);
                q.setResponder(s -> { b.text = s; dirty = true; });
                addRenderableWidget(q);
                MultiLineEditBox ans = new MultiLineEditBox(font, x, top + 68, w, panelBottom - top - 82,
                        Component.literal("Réponse de la personne interviewée…"), Component.literal("Réponse"));
                ans.setCharacterLimit(Limits.PARAGRAPH);
                ans.setValue(b.answer);
                ans.setValueListener(s -> { b.answer = s; dirty = true; });
                addRenderableWidget(ans);
                setInitialFocus(who);
            }
            case Limits.IMAGE -> {
                EditBox cap = new EditBox(font, x, panelBottom - 40, w, 18, Component.literal("Légende"));
                cap.setMaxLength(Limits.CAPTION);
                cap.setHint(Component.literal("Légende de l'image (facultatif)").withStyle(s -> s.withColor(0x8A7A60)));
                cap.setValue(b.text);
                cap.setResponder(s -> { b.text = s; dirty = true; });
                addRenderableWidget(cap);
                int idx = selected;
                addRenderableWidget(Button.builder(Component.literal("Remplacer l'image…"), btn -> addImage(idx)).bounds(x, panelBottom - 18, 130, 18).build());
            }
            default -> { }
        }
    }

    // ================================================================== actions

    private void addBlock(String type) {
        if (article.blocks.size() >= Limits.MAX_BLOCKS) { flash("Maximum " + Limits.MAX_BLOCKS + " blocs par article.", true); return; }
        article.blocks.add(new Article.Block(type));
        selected = article.blocks.size() - 1;
        dirty = true;
        rebuildWidgets();
    }

    /** replace &lt; 0 : nouvelle image ; sinon remplace l'image de ce bloc. */
    private void addImage(int replace) {
        if (uploading) { flash("Une image est déjà en cours d'envoi.", true); return; }
        if (replace < 0) {
            if (article.blocks.size() >= Limits.MAX_BLOCKS) { flash("Maximum " + Limits.MAX_BLOCKS + " blocs par article.", true); return; }
            if (article.images().size() >= maxImages) { flash("Maximum " + maxImages + " images par article.", true); return; }
        }
        ImagePicker.pickAndUpload((id, err) -> {
            uploading = false;
            if (!Limits.isImageId(id)) { flash(err == null || err.isBlank() ? "Image refusée." : err, true); return; }
            if (replace >= 0 && replace < article.blocks.size() && Limits.IMAGE.equals(article.blocks.get(replace).type)) {
                article.blocks.get(replace).image = id;
                selected = replace;
            } else {
                Article.Block b = new Article.Block(Limits.IMAGE);
                b.image = id;
                article.blocks.add(b);
                selected = article.blocks.size() - 1;
            }
            dirty = true;
            flash("Image importée. Pensez à enregistrer.", false);
            if (minecraft.screen == this) rebuildWidgets();
        }, () -> uploading = true);
    }

    private void move(int i, int dir) {
        int j = i + dir;
        if (j < 0 || j >= article.blocks.size()) return;
        Collections.swap(article.blocks, i, j);
        selected = j;
        dirty = true;
        rebuildWidgets();
    }

    private void remove(int i) {
        article.blocks.remove(i);
        if (selected >= article.blocks.size()) selected = article.blocks.size() - 1;
        dirty = true;
        rebuildWidgets();
    }

    private JsonObject payload() {
        JsonObject o = new JsonObject();
        o.addProperty("id", article.id);
        JsonObject a = GSON.toJsonTree(article).getAsJsonObject();
        a.remove("rewardedUsers");
        a.remove("readers");
        o.add("article", a);
        return o;
    }

    private int totalChars() {
        int n = article.title.length() + article.subtitle.length();
        for (Article.Block b : article.blocks) n += b.text.length() + b.answer.length() + b.who.length();
        return n;
    }

    private boolean tooLong() {
        if (totalChars() <= Limits.TOTAL_CHARS) return false;
        flash("Article trop long : " + totalChars() + " caractères sur " + Limits.TOTAL_CHARS + ".", true);
        return true;
    }

    private void save() {
        if (tooLong()) return;
        dirty = false;
        ClientNet.action("sauver", payload());
    }

    private void publishOrPropose() {
        if (tooLong()) return;
        if (article.title.isBlank()) { flash("Donnez un titre à l'article.", true); return; }
        String action = canPublish ? "publier" : "proposer";
        Component t = Component.literal(canPublish ? "Publier « " + article.title + " » ?" : "Proposer « " + article.title + " » ?");
        Component m = Component.literal(canPublish
                ? "L'article sera enregistré, affiché dans le kiosque et publié sur Discord. Il ne pourra plus être modifié."
                : "L'article sera enregistré et envoyé au patron ou au gérant du journal pour publication.");
        minecraft.setScreen(new ConfirmScreen(yes -> {
            minecraft.setScreen(this);
            if (yes) { dirty = false; ClientNet.action(action, payload()); }
        }, t, m));
    }

    @Override
    public void onClose() {
        if (!dirty) { ClientNet.action("redaction", "company", article.companyId); return; }
        minecraft.setScreen(new ConfirmScreen(yes -> {
            if (yes) ClientNet.action("redaction", "company", article.companyId);
            else minecraft.setScreen(this);
        }, Component.literal("Quitter sans enregistrer ?"), Component.literal("Les modifications non enregistrées seront perdues.")));
    }

    // ================================================================== dessin

    @Override
    protected void drawContent(GuiGraphics g, int mx, int my, float pt) {
        Theme.frame(g, 6, 4, width - 6, height - 30);
        g.drawString(font, "Article n°" + article.id + " — " + article.companyName + (Article.PROPOSE.equals(article.status) ? " — proposé" : " — brouillon"), left, 7, Theme.GOLD, false);
        String count = totalChars() + " / " + Limits.TOTAL_CHARS + " car.";
        g.drawString(font, count, right - font.width(count), 7, totalChars() > Limits.TOTAL_CHARS ? Theme.RED_LIGHT : Theme.GOLD_DARK, false);

        // liste des blocs
        g.drawString(font, "Blocs de l'article", left, panelTop, Theme.GOLD_LIGHT, false);
        g.fill(left, listTop - 2, colSplit, listBottom, Theme.DARK2);
        int rowH = 16;
        maxScroll = Math.max(0, article.blocks.size() * rowH - (listBottom - listTop));
        scroll = Math.min(scroll, maxScroll);
        g.enableScissor(left, listTop - 2, colSplit, listBottom);
        int y = listTop - scroll;
        for (int i = 0; i < article.blocks.size(); i++) {
            Article.Block b = article.blocks.get(i);
            boolean sel = i == selected;
            boolean visible = y + rowH > listTop && y < listBottom;
            if (visible) {
                if (sel) g.fill(left, y - 1, colSplit, y + rowH - 2, 0xFF4A3418);
                String kind = switch (b.type) { case Limits.IMAGE -> "▣"; case Limits.INTERVIEW -> "❓"; default -> "¶"; };
                String preview = switch (b.type) {
                    case Limits.IMAGE -> b.text.isBlank() ? "Image" : b.text;
                    case Limits.INTERVIEW -> b.who.isBlank() && b.text.isBlank() ? "Interview" : (b.who.isBlank() ? "" : b.who + " : ") + b.text;
                    default -> b.text.isBlank() ? "Paragraphe vide" : b.text.replace('\n', ' ');
                };
                int chipsW = 3 * 12 + 6;
                g.drawString(font, Theme.clip(font, (i + 1) + ". " + kind + " " + preview, colSplit - left - chipsW - 6), left + 3, y + 3, sel ? Theme.GOLD_LIGHT : 0xFFD8C8A8, false);
                int fi = i;
                int top = Math.max(y - 1, listTop - 2), bot = Math.min(y + rowH - 2, listBottom);
                int cx = colSplit - chipsW;
                drawMini(g, cx, y + 1, "▲", mx, my, top, bot, () -> move(fi, -1));
                drawMini(g, cx + 12, y + 1, "▼", mx, my, top, bot, () -> move(fi, 1));
                drawMini(g, cx + 24, y + 1, "✕", mx, my, top, bot, () -> remove(fi));
                hit(left, top, cx - 2, bot, () -> { selected = fi; rebuildWidgets(); });
            }
            y += rowH;
        }
        g.disableScissor();
        if (article.blocks.isEmpty()) g.drawCenteredString(font, "Ajoutez un bloc ↓", (left + colSplit) / 2, listTop + 20, Theme.GOLD_DARK);

        // panneau du bloc selectionne
        int x = colSplit + 8;
        if (selected >= 0 && selected < article.blocks.size()) {
            Article.Block b = article.blocks.get(selected);
            switch (b.type) {
                case Limits.TEXTE -> g.drawString(font, "Paragraphe " + (selected + 1) + "  (" + b.text.length() + " / " + Limits.PARAGRAPH + ")", x, panelTop, Theme.GOLD_LIGHT, false);
                case Limits.INTERVIEW -> {
                    g.drawString(font, "Interview — bloc " + (selected + 1), x, panelTop, Theme.GOLD_LIGHT, false);
                    g.drawString(font, "Question", x, panelTop + 38, Theme.GOLD, false);
                    g.drawString(font, "Réponse  (" + b.answer.length() + " / " + Limits.PARAGRAPH + ")", x, panelTop + 72, Theme.GOLD, false);
                }
                case Limits.IMAGE -> {
                    g.drawString(font, "Image — bloc " + (selected + 1), x, panelTop, Theme.GOLD_LIGHT, false);
                    int ph = panelBottom - 48 - (panelTop + 14);
                    g.fill(x, panelTop + 12, right, panelTop + 14 + ph, 0xFF0E0B08);
                    ImageCache.draw(g, b.image, x + 4, panelTop + 16, right - x - 8, ph - 4, true);
                }
                default -> { }
            }
        } else {
            g.drawString(font, "Sélectionnez ou ajoutez un bloc.", x, panelTop + 20, Theme.GOLD_DARK, false);
        }
        if (uploading) g.drawString(font, "Envoi de l'image au serveur…", left, height - 70, Theme.GOLD_LIGHT, false);
    }

    private void drawMini(GuiGraphics g, int x, int y, String s, int mx, int my, int top, int bot, Runnable r) {
        boolean hov = hover(mx, my, x, Math.max(y, top), x + 11, Math.min(y + 11, bot));
        g.fill(x, y, x + 11, y + 11, hov ? 0xFF5A4020 : 0xFF2E2216);
        g.drawCenteredString(font, s, x + 6, y + 2, hov ? Theme.GOLD_LIGHT : Theme.GOLD);
        hit(x, Math.max(y, top), x + 11, Math.min(y + 11, bot), r);
    }
}
