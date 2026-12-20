package fr.citizen.journal.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Kiosque : la une du journal, liste des articles publies. */
final class KioskScreen extends BaseScreen {
    private final JsonObject data;
    private final JsonArray articles;
    private final JsonArray journals;
    private int x1, x2, listTop, listBottom;

    KioskScreen(JsonObject data) {
        super("Journal");
        this.data = data;
        this.articles = data.has("articles") ? data.getAsJsonArray("articles") : new JsonArray();
        this.journals = data.has("journals") ? data.getAsJsonArray("journals") : new JsonArray();
    }

    @Override
    protected void init() {
        int w = Math.min(420, width - 40);
        x1 = (width - w) / 2;
        x2 = x1 + w;
        listTop = 62;
        listBottom = height - 34;
        int by = height - 26;
        int n = Math.min(3, journals.size());
        int bw = 120, total = (n + 1) * (bw + 6) - 6, bx = (width - total) / 2;
        for (int i = 0; i < n; i++) {
            JsonObject j = journals.get(i).getAsJsonObject();
            long id = j.get("id").getAsLong();
            addRenderableWidget(Button.builder(Component.literal("✒ " + Theme.clip(font, j.get("name").getAsString(), bw - 22)),
                    b -> ClientNet.action("redaction", "company", id)).bounds(bx, by, bw, 20).build());
            bx += bw + 6;
        }
        addRenderableWidget(Button.builder(Component.literal("Fermer"), b -> onClose()).bounds(bx, by, bw, 20).build());
    }

    @Override
    protected void drawContent(GuiGraphics g, int mx, int my, float pt) {
        Theme.frame(g, x1 - 8, 6, x2 + 8, height - 30);
        // en-tete facon une de journal
        String name = data.has("journal") ? data.get("journal").getAsString() : "Le Journal";
        g.pose().pushPose();
        g.pose().scale(2f, 2f, 1f);
        g.drawCenteredString(font, name, width / 4, 8, Theme.GOLD_LIGHT);
        g.pose().popPose();
        String sub = "Édition du " + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " · " + articles.size() + " article(s)";
        g.drawCenteredString(font, sub, width / 2, 36, Theme.GOLD);
        Theme.rule(g, x1, x2, 50, Theme.GOLD_DARK);

        int cardH = 58;
        int content = articles.size() * (cardH + 6);
        maxScroll = Math.max(0, content - (listBottom - listTop));
        scroll = Math.min(scroll, maxScroll);
        if (articles.isEmpty()) {
            g.drawCenteredString(font, "Aucun article publié pour le moment.", width / 2, listTop + 30, Theme.GOLD);
            return;
        }
        g.enableScissor(x1, listTop, x2, listBottom);
        int y = listTop - scroll;
        for (JsonElement el : articles) {
            JsonObject a = el.getAsJsonObject();
            if (y + cardH >= listTop && y <= listBottom) {
                boolean hov = hover(mx, my, x1, Math.max(y, listTop), x2, Math.min(y + cardH, listBottom));
                Theme.paper(g, x1, y, x2, y + cardH);
                if (hov) g.renderOutline(x1, y, x2 - x1, cardH, Theme.GOLD);
                int tx = x1 + 8;
                String img = a.has("image") ? a.get("image").getAsString() : "";
                if (!img.isEmpty()) {
                    ImageCache.draw(g, img, x1 + 5, y + 5, 64, cardH - 10, true);
                    tx = x1 + 76;
                }
                int tw = x2 - tx - 8;
                g.drawString(font, Theme.clip(font, "【" + str(a, "category") + "】", tw), tx, y + 6, Theme.RED, false);
                g.drawString(font, Theme.clip(font, str(a, "title"), tw), tx, y + 17, Theme.INK, false);
                g.drawString(font, Theme.clip(font, str(a, "subtitle"), tw), tx, y + 29, Theme.INK_SOFT, false);
                g.drawString(font, Theme.clip(font, str(a, "company") + " · " + str(a, "author") + " · " + date(a.get("date").getAsLong()), tw), tx, y + 43, Theme.GOLD_DARK, false);
                long id = a.get("id").getAsLong();
                if (y >= listTop - cardH) hit(x1, Math.max(y, listTop), x2, Math.min(y + cardH, listBottom), () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("back", "kiosque");
                    ClientNet.action("lire", o);
                });
            }
            y += cardH + 6;
        }
        g.disableScissor();
    }

    static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
}
