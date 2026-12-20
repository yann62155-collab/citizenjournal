package fr.citizen.journal.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Couleurs et dessins du journal : noir, or ancien, rouge sombre, parchemin. */
final class Theme {
    static final int BACKDROP = 0xE6100C08;
    static final int DARK = 0xFF1A1410;
    static final int DARK2 = 0xFF261C14;
    static final int GOLD = 0xFFC9A227;
    static final int GOLD_DARK = 0xFF8A6A12;
    static final int GOLD_LIGHT = 0xFFF0D77A;
    static final int RED = 0xFF7A1E1E;
    static final int RED_LIGHT = 0xFFB33A3A;
    static final int PAPER = 0xFFEADBB8;
    static final int PAPER_DARK = 0xFFD6C192;
    static final int INK = 0xFF2B1D0E;
    static final int INK_SOFT = 0xFF6B5638;
    static final int GREEN = 0xFF2E6B2E;

    private Theme() { }

    /** Cadre sombre a double filet dore. */
    static void frame(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, DARK);
        g.renderOutline(x1, y1, x2 - x1, y2 - y1, GOLD_DARK);
        g.renderOutline(x1 + 2, y1 + 2, x2 - x1 - 4, y2 - y1 - 4, GOLD);
    }

    /** Feuille de parchemin avec bord legerement plus fonce. */
    static void paper(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, PAPER_DARK);
        g.fill(x1 + 2, y1 + 2, x2 - 2, y2 - 2, PAPER);
        g.fillGradient(x1 + 2, y1 + 2, x2 - 2, y1 + 10, 0x22000000, 0x00000000);
        g.fillGradient(x1 + 2, y2 - 10, x2 - 2, y2 - 2, 0x00000000, 0x22000000);
    }

    /** Filet orne : ligne doree avec losange au centre. */
    static void rule(GuiGraphics g, int x1, int x2, int y, int color) {
        g.fill(x1, y, x2, y + 1, color);
        int c = (x1 + x2) / 2;
        g.fill(c - 2, y - 1, c + 3, y + 2, color);
        g.fill(c - 1, y - 2, c + 2, y + 3, color);
    }

    /** Petit bouton dessine (listes defilantes). */
    static void chip(GuiGraphics g, Font font, int x, int y, int w, String label, boolean hover, int color) {
        g.fill(x, y, x + w, y + 12, hover ? 0xFF3A2A1A : DARK2);
        g.renderOutline(x, y, w, 12, hover ? GOLD_LIGHT : color);
        g.drawCenteredString(font, label, x + w / 2, y + 2, hover ? GOLD_LIGHT : color);
    }

    static List<FormattedCharSequence> wrap(Font font, String text, int width) {
        return font.split(Component.literal(text == null ? "" : text), Math.max(20, width));
    }

    static String clip(Font font, String s, int width) {
        if (s == null) return "";
        if (font.width(s) <= width) return s;
        String dots = "…";
        int w = width - font.width(dots);
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (font.width(b.toString() + ch) > w) break;
            b.append(ch);
        }
        return b + dots;
    }
}
