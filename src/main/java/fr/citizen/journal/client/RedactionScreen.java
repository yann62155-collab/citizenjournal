package fr.citizen.journal.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Salle de redaction d'un journal : brouillons, articles proposes et publies, gains Discord. */
final class RedactionScreen extends BaseScreen {
    private final JsonObject data;
    private final long company;
    private final boolean canPublish, manager;
    private final String me;
    private final JsonArray articles;
    private int x1, x2, listTop, listBottom;

    RedactionScreen(JsonObject data) {
        super("Rédaction");
        this.data = data;
        this.company = data.get("company").getAsLong();
        this.canPublish = data.get("canPublish").getAsBoolean();
        this.manager = data.get("manager").getAsBoolean();
        this.me = data.get("me").getAsString();
        this.articles = data.getAsJsonArray("articles");
    }

    @Override
    protected void init() {
        int w = Math.min(460, width - 30);
        x1 = (width - w) / 2;
        x2 = x1 + w;
        listTop = 58;
        listBottom = height - 34;
        int by = height - 26;
        addRenderableWidget(Button.builder(Component.literal("✒ Nouvel article"), b -> ClientNet.action("nouveau", "company", company)).bounds(width / 2 - 190, by, 120, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Kiosque"), b -> ClientNet.action("kiosque", null)).bounds(width / 2 - 60, by, 120, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Fermer"), b -> onClose()).bounds(width / 2 + 70, by, 120, 20).build());
    }

    @Override
    protected void drawContent(GuiGraphics g, int mx, int my, float pt) {
        Theme.frame(g, x1 - 8, 6, x2 + 8, height - 30);
        g.pose().pushPose();
        g.pose().scale(1.5f, 1.5f, 1f);
        g.drawCenteredString(font, "Rédaction — " + KioskScreen.str(data, "companyName"), (int) (width / 3f), 9, Theme.GOLD_LIGHT);
        g.pose().popPose();
        long ecus = data.has("ecus") ? data.get("ecus").getAsLong() : 0;
        g.drawCenteredString(font, (canPublish ? "Vous pouvez publier." : "Vous proposez vos articles, le patron ou le gérant les publie.")
                + "  Réaction Discord : +" + ecus + " écus, lecture en jeu : +" + (data.has("ecusLecture") ? data.get("ecusLecture").getAsLong() : 0) + " écus.", width / 2, 32, Theme.GOLD);
        Theme.rule(g, x1, x2, 46, Theme.GOLD_DARK);

        int rowH = 40;
        maxScroll = Math.max(0, articles.size() * (rowH + 4) - (listBottom - listTop));
        scroll = Math.min(scroll, maxScroll);
        if (articles.isEmpty()) {
            g.drawCenteredString(font, "Aucun article. Cliquez sur « Nouvel article » pour commencer.", width / 2, listTop + 30, Theme.GOLD);
            return;
        }
        g.enableScissor(x1, listTop, x2, listBottom);
        int y = listTop - scroll;
        for (JsonElement el : articles) {
            JsonObject a = el.getAsJsonObject();
            if (y + rowH >= listTop && y <= listBottom) drawRow(g, a, y, rowH, mx, my);
            y += rowH + 4;
        }
        g.disableScissor();
    }

    private void drawRow(GuiGraphics g, JsonObject a, int y, int h, int mx, int my) {
        Theme.paper(g, x1, y, x2, y + h);
        String status = KioskScreen.str(a, "status");
        long id = a.get("id").getAsLong();
        String label = switch (status) { case "PUBLIE" -> "PUBLIÉ"; case "PROPOSE" -> "PROPOSÉ"; default -> "BROUILLON"; };
        int color = switch (status) { case "PUBLIE" -> Theme.GREEN; case "PROPOSE" -> Theme.GOLD_DARK; default -> Theme.INK_SOFT; };
        g.drawString(font, label, x1 + 6, y + 5, color, false);
        String title = KioskScreen.str(a, "title");
        g.drawString(font, Theme.clip(font, title.isBlank() ? "(sans titre)" : title, x2 - x1 - 230), x1 + 72, y + 5, Theme.INK, false);
        String info = KioskScreen.str(a, "author") + " · modifié le " + date(a.get("updated").getAsLong());
        if ("PUBLIE".equals(status)) {
            int reads = a.has("reads") ? a.get("reads").getAsInt() : 0;
            long readEarned = a.has("readEarned") ? a.get("readEarned").getAsLong() : 0;
            info = KioskScreen.str(a, "author") + " · " + a.get("reactions").getAsInt() + " réaction(s), " + reads + " lecture(s) · +"
                    + (a.get("earned").getAsLong() + readEarned) + " écus";
            String err = KioskScreen.str(a, "discordError");
            if (!err.isBlank()) info += " · Discord : " + err;
            else if (!a.get("discord").getAsBoolean()) info += " · envoi Discord…";
        }
        g.drawString(font, Theme.clip(font, info, x2 - x1 - 230), x1 + 72, y + 18, Theme.INK_SOFT, false);
        g.drawString(font, Theme.clip(font, KioskScreen.str(a, "category"), 60), x1 + 6, y + 18, Theme.RED, false);

        // boutons de la ligne, de droite a gauche
        boolean mine = me.equals(KioskScreen.str(a, "authorId"));
        List<Object[]> chips = new ArrayList<>();
        chips.add(new Object[]{"Lire", (Runnable) () -> { JsonObject o = new JsonObject(); o.addProperty("id", id); o.addProperty("back", "redaction"); ClientNet.action("lire", o); }, Theme.GOLD});
        if (!"PUBLIE".equals(status)) chips.add(new Object[]{"Éditer", (Runnable) () -> ClientNet.action("editer", "id", id), Theme.GOLD});
        if (!"PUBLIE".equals(status) && canPublish) chips.add(new Object[]{"Publier", (Runnable) () -> confirm(
                "Publier « " + title + " » ?", "L'article sera visible en jeu et publié sur Discord. Il ne pourra plus être modifié.", "publier", id), Theme.GOLD_LIGHT});
        if ("PROPOSE".equals(status)) chips.add(new Object[]{"Brouillon", (Runnable) () -> ClientNet.action("retour_brouillon", "id", id), Theme.GOLD});
        boolean canDelete = "PUBLIE".equals(status) ? manager : (mine || manager);
        if (canDelete) chips.add(new Object[]{"Suppr.", (Runnable) () -> confirm("Supprimer « " + title + " » ?",
                "PUBLIE".equals(status) ? "L'article sera retiré du kiosque et supprimé de Discord." : "Le brouillon sera perdu.", "supprimer", id), Theme.RED_LIGHT});
        int cx = x2 - 6, cy = y + h - 16;
        for (Object[] c : chips) {
            String l = (String) c[0];
            int w = font.width(l) + 10;
            cx -= w;
            boolean hov = hover(mx, my, cx, cy, cx + w, cy + 12) && my >= listTop && my < listBottom;
            Theme.chip(g, font, cx, cy, w, l, hov, (int) c[2]);
            if (cy + 12 > listTop && cy < listBottom) hit(cx, Math.max(cy, listTop), cx + w, Math.min(cy + 12, listBottom), (Runnable) c[1]);
            cx -= 4;
        }
    }

    private void confirm(String title, String msg, String action, long id) {
        minecraft.setScreen(new ConfirmScreen(yes -> {
            if (yes) ClientNet.action(action, "id", id);
            minecraft.setScreen(this);
        }, Component.literal(title), Component.literal(msg)));
    }
}
