package fr.citizen.journal.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import fr.citizen.journal.Article;
import fr.citizen.journal.Limits;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Lecture d'un article, mis en page sur une feuille de parchemin. Sert aussi d'apercu dans l'editeur. */
final class ArticleScreen extends BaseScreen {
    private static final Gson GSON = new Gson();

    private final Article article;
    private final Runnable back;
    private final boolean preview;
    private int px1, px2, top, bottom;

    ArticleScreen(JsonObject data) {
        super("Article");
        this.article = GSON.fromJson(data.getAsJsonObject("article"), Article.class);
        String b = data.has("back") ? data.get("back").getAsString() : "kiosque";
        long company = data.has("company") ? data.get("company").getAsLong() : -1;
        this.back = "redaction".equals(b) && company >= 0 ? () -> ClientNet.action("redaction", "company", company) : () -> ClientNet.action("kiosque", null);
        this.preview = false;
    }

    /** Apercu local (rien n'est envoye au serveur). */
    ArticleScreen(Article article, Screen parent) {
        super("Aperçu");
        this.article = article;
        this.back = () -> minecraft.setScreen(parent);
        this.preview = true;
    }

    @Override
    protected void init() {
        int w = Math.min(380, width - 40);
        px1 = (width - w) / 2;
        px2 = px1 + w;
        top = 8;
        bottom = height - 32;
        addRenderableWidget(Button.builder(Component.literal(preview ? "Retour à l'édition" : "Retour"), b -> back.run())
                .bounds(width / 2 - 70, height - 26, 140, 20).build());
    }

    @Override
    public void onClose() { back.run(); }

    @Override
    protected void drawContent(GuiGraphics g, int mx, int my, float pt) {
        Theme.paper(g, px1 - 6, top, px2 + 6, bottom);
        g.renderOutline(px1 - 6, top, px2 - px1 + 12, bottom - top, Theme.GOLD_DARK);
        int inner = px2 - px1 - 20, x = px1 + 10;
        g.enableScissor(px1 - 4, top + 2, px2 + 4, bottom - 2);
        int y = top + 10 - scroll;

        // bandeau : nom du journal + categorie
        g.drawCenteredString(font, "⚜ " + article.companyName + " ⚜", (px1 + px2) / 2, y, Theme.RED);
        y += 12;
        Theme.rule(g, x, x + inner, y, Theme.GOLD_DARK);
        y += 6;
        g.drawString(font, "【" + article.category + "】", x, y, Theme.RED, false);
        String when = article.publishedAt > 0 ? date(article.publishedAt) : (preview ? "Aperçu — non publié" : "Non publié");
        g.drawString(font, when, x + inner - font.width(when), y, Theme.INK_SOFT, false);
        y += 14;

        // titre en grand
        List<FormattedCharSequence> titleLines = Theme.wrap(font, article.title.isBlank() ? "(sans titre)" : article.title, inner / 2);
        g.pose().pushPose();
        g.pose().scale(2f, 2f, 1f);
        int ty = y;
        for (FormattedCharSequence l : titleLines) { g.drawString(font, l, x / 2, ty / 2, Theme.INK, false); ty += 20; }
        g.pose().popPose();
        y = ty + 2;
        if (!article.subtitle.isBlank()) {
            for (FormattedCharSequence l : Theme.wrap(font, article.subtitle, inner)) { g.drawString(font, l, x, y, Theme.INK_SOFT, false); y += 10; }
            y += 2;
        }
        g.drawString(font, "Par " + article.authorName, x, y, Theme.GOLD_DARK, false);
        y += 12;
        Theme.rule(g, x, x + inner, y, Theme.GOLD_DARK);
        y += 10;

        for (Article.Block b : article.blocks) {
            switch (b.type) {
                case Limits.TEXTE -> {
                    for (String para : b.text.split("\n", -1)) {
                        if (para.isBlank()) { y += 6; continue; }
                        for (FormattedCharSequence l : Theme.wrap(font, para, inner)) { g.drawString(font, l, x, y, Theme.INK, false); y += 10; }
                    }
                    y += 8;
                }
                case Limits.IMAGE -> {
                    y += ImageCache.draw(g, b.image, x, y, inner, 240, true) + 3;
                    if (!b.text.isBlank()) {
                        for (FormattedCharSequence l : Theme.wrap(font, b.text, inner - 20)) {
                            g.drawCenteredString(font, l, (px1 + px2) / 2, y, Theme.INK_SOFT);
                            y += 10;
                        }
                    }
                    y += 8;
                }
                case Limits.INTERVIEW -> {
                    if (!b.text.isBlank()) {
                        for (FormattedCharSequence l : Theme.wrap(font, "❓ " + b.text, inner)) { g.drawString(font, l, x, y, Theme.RED, false); y += 10; }
                        y += 2;
                    }
                    if (!b.answer.isBlank()) {
                        int startY = y;
                        String who = b.who.isBlank() ? "" : b.who + " : ";
                        boolean first = true;
                        for (String para : b.answer.split("\n", -1)) {
                            for (FormattedCharSequence l : Theme.wrap(font, (first ? who : "") + para, inner - 10)) { g.drawString(font, l, x + 8, y, Theme.INK, false); y += 10; }
                            first = false;
                        }
                        g.fill(x + 1, startY - 1, x + 3, y - 1, Theme.GOLD_DARK);
                    }
                    y += 8;
                }
                default -> { }
            }
        }
        Theme.rule(g, x, x + inner, y, Theme.GOLD_DARK);
        y += 10;
        g.disableScissor();
        int contentHeight = y + scroll - top;
        maxScroll = Math.max(0, contentHeight - (bottom - top) + 10);
        scroll = Math.min(scroll, maxScroll);
        if (maxScroll > 0) { // barre de defilement
            int barH = Math.max(20, (bottom - top) * (bottom - top) / contentHeight);
            int barY = top + (int) ((bottom - top - barH) * (scroll / (double) maxScroll));
            g.fill(px2 + 8, barY, px2 + 11, barY + barH, Theme.GOLD);
        }
    }
}
