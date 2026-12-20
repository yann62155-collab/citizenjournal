package fr.citizen.journal.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Base des ecrans du journal : fond, message temporaire, zones cliquables dessinees a la main
 * (pratiques dans les listes qui defilent).
 */
abstract class BaseScreen extends Screen {
    private record Hit(int x1, int y1, int x2, int y2, Runnable action) { }

    private final List<Hit> hits = new ArrayList<>();
    private String flash;
    private boolean flashErr;
    private long flashUntil;
    protected int scroll;
    protected int maxScroll;

    protected BaseScreen(String title) { super(Component.literal(title)); }

    void flash(String msg, boolean err) {
        if (msg == null || msg.isBlank()) return;
        flash = msg;
        flashErr = err;
        flashUntil = System.currentTimeMillis() + (err ? 7000 : 4500);
    }

    /** Zone cliquable valable pour l'image en cours (a redeclarer a chaque rendu). */
    protected void hit(int x1, int y1, int x2, int y2, Runnable action) { hits.add(new Hit(x1, y1, x2, y2, action)); }

    protected boolean hover(int mx, int my, int x1, int y1, int x2, int y2) { return mx >= x1 && mx < x2 && my >= y1 && my < y2; }

    /** Contenu sous les boutons (fond + dessin de l'ecran). */
    protected abstract void drawContent(GuiGraphics g, int mouseX, int mouseY, float partialTick);

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, Theme.BACKDROP);
        hits.clear();
        drawContent(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (flash != null && System.currentTimeMillis() < flashUntil) {
            List<FormattedCharSequence> lines = Theme.wrap(font, flash, Math.min(360, width - 40));
            int w = 0;
            for (FormattedCharSequence l : lines) w = Math.max(w, font.width(l));
            int x = (width - w) / 2 - 8, y = 6, h = lines.size() * 10 + 8;
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.fill(x, y, x + w + 16, y + h, flashErr ? 0xF04A1010 : 0xF0142A14);
            g.renderOutline(x, y, w + 16, h, flashErr ? Theme.RED_LIGHT : Theme.GOLD);
            int ly = y + 5;
            for (FormattedCharSequence l : lines) { g.drawString(font, l, x + 8, ly, flashErr ? 0xFFFFD0D0 : 0xFFE8F5D0, false); ly += 10; }
            g.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0) return false;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mouseX >= h.x1 && mouseX < h.x2 && mouseY >= h.y1 && mouseY < h.y2) {
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                h.action.run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 24)));
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    static String date(long ts) {
        if (ts <= 0) return "";
        return java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(ts));
    }
}
