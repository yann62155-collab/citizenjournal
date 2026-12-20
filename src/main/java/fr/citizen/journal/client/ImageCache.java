package fr.citizen.journal.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.Limits;
import fr.citizen.journal.net.Payloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/** Images des articles, telechargees a la demande et gardees en texture jusqu'a la deconnexion. */
final class ImageCache {
    static final class Entry {
        ResourceLocation loc;
        int w, h;
        boolean failed;
        long requestedAt;
        ByteArrayOutputStream partial;
        int next;
    }

    private static final Map<String, Entry> ENTRIES = new HashMap<>();

    private ImageCache() { }

    /** Image prete a dessiner, ou null (demandee au serveur si besoin). Fil de rendu uniquement. */
    static Entry get(String id) {
        if (!Limits.isImageId(id)) return null;
        Entry e = ENTRIES.computeIfAbsent(id, k -> new Entry());
        if (e.loc != null) return e;
        if (!e.failed && System.currentTimeMillis() - e.requestedAt > 15_000) {
            e.requestedAt = System.currentTimeMillis();
            e.partial = null;
            e.next = 0;
            PacketDistributor.sendToServer(new Payloads.ImageRequest(id));
        }
        return null;
    }

    static void onData(Payloads.ImageData p) {
        Entry e = ENTRIES.computeIfAbsent(p.imageId(), k -> new Entry());
        if (e.loc != null) return;
        if (p.total() <= 0) { e.failed = true; return; }
        if (p.index() == 0) { e.partial = new ByteArrayOutputStream(); e.next = 0; }
        if (e.partial == null || p.index() != e.next) return;
        e.partial.writeBytes(p.data());
        e.next++;
        if (e.next >= p.total()) {
            byte[] all = e.partial.toByteArray();
            e.partial = null;
            put(p.imageId(), all);
        }
    }

    /** Enregistre une image deja connue (ex. celle que le joueur vient d'importer). */
    static void put(String id, byte[] png) {
        if (!Limits.isImageId(id)) return;
        Entry e = ENTRIES.computeIfAbsent(id, k -> new Entry());
        try {
            NativeImage img = NativeImage.read(new ByteArrayInputStream(png));
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(CitizenJournal.MODID, "journal_img/" + id);
            Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(img));
            e.w = img.getWidth();
            e.h = img.getHeight();
            e.loc = loc;
            e.failed = false;
        } catch (Exception ex) {
            e.failed = true;
            CitizenJournal.LOGGER.warn("[CitizenJournal] image {} illisible : {}", id, ex.toString());
        }
    }

    /** Dessine l'image dans le rectangle en gardant ses proportions ; renvoie la hauteur utilisee. */
    static int draw(GuiGraphics g, String id, int x, int y, int maxW, int maxH, boolean center) {
        Entry e = get(id);
        if (e == null || e.loc == null) {
            int h = Math.min(maxH, 90);
            g.fill(x, y, x + maxW, y + h, 0x33000000);
            boolean failed = e != null && e.failed;
            g.drawCenteredString(Minecraft.getInstance().font, failed ? "Image indisponible" : "Chargement de l'image…", x + maxW / 2, y + h / 2 - 4, 0xFFB0A080);
            return h;
        }
        double s = Math.min((double) maxW / e.w, (double) maxH / e.h);
        int w = Math.max(1, (int) (e.w * s)), h = Math.max(1, (int) (e.h * s));
        int dx = center ? x + (maxW - w) / 2 : x;
        g.blit(e.loc, dx, y, w, h, 0f, 0f, e.w, e.h, e.w, e.h);
        return h;
    }

    /** Hauteur qu'aura l'image une fois chargee (estimation tant qu'elle ne l'est pas). */
    static int height(String id, int maxW, int maxH) {
        Entry e = get(id);
        if (e == null || e.loc == null) return Math.min(maxH, 90);
        double s = Math.min((double) maxW / e.w, (double) maxH / e.h);
        return Math.max(1, (int) (e.h * s));
    }

    static void clear() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            for (Entry e : ENTRIES.values()) if (e.loc != null) mc.getTextureManager().release(e.loc);
            ENTRIES.clear();
        });
    }
}
