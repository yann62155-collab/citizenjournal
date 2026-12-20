package fr.citizen.journal.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

/** Ecran envoye par le serveur -> ecran du client. */
final class ScreenRouter {
    private ScreenRouter() { }

    static void show(String json) {
        JsonObject o;
        try { o = JsonParser.parseString(json).getAsJsonObject(); } catch (RuntimeException e) { return; }
        Minecraft mc = Minecraft.getInstance();
        String screen = o.has("screen") ? o.get("screen").getAsString() : "kiosque";
        String msg = o.has("msg") ? o.get("msg").getAsString() : null;
        boolean err = o.has("kind") && "err".equals(o.get("kind").getAsString());
        // refus pendant l'edition : on garde ce que le joueur a ecrit
        if (err && mc.screen instanceof EditorScreen ed) {
            ed.flash(msg, true);
            return;
        }
        BaseScreen next = switch (screen) {
            case "article" -> new ArticleScreen(o);
            case "redaction" -> new RedactionScreen(o);
            case "editeur" -> new EditorScreen(o);
            default -> new KioskScreen(o);
        };
        if (msg != null) next.flash(msg, err);
        mc.setScreen(next);
    }
}
