package fr.citizen.journal.client;

import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.Limits;
import fr.citizen.journal.net.Payloads;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Import d'une image depuis le PC du joueur : fenetre de choix de fichier, conversion en PNG reduit, envoi par morceaux.
 */
final class ImagePicker {
    private record Pending(byte[] png, BiConsumer<String, String> done) { }

    private static final Map<String, Pending> PENDING = new HashMap<>();
    private static volatile Path lastDir;

    private ImagePicker() { }

    /**
     * Ouvre le choix de fichier puis envoie l'image. done(imageId, erreur) est appele sur le fil de rendu :
     * imageId non vide = reussite.
     */
    static void pickAndUpload(BiConsumer<String, String> done, Runnable onStart) {
        String chosen;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(5);
            filters.put(stack.UTF8("*.png")).put(stack.UTF8("*.jpg")).put(stack.UTF8("*.jpeg")).put(stack.UTF8("*.bmp")).put(stack.UTF8("*.gif"));
            filters.flip();
            String start = lastDir == null ? System.getProperty("user.home") + java.io.File.separator : lastDir.toString() + java.io.File.separator;
            chosen = TinyFileDialogs.tinyfd_openFileDialog("Choisir une image pour l'article", start, filters, "Images (PNG, JPG)", false);
        } catch (Throwable t) {
            done.accept("", "Impossible d'ouvrir la fenêtre de choix de fichier (" + t.getClass().getSimpleName() + ").");
            return;
        }
        if (chosen == null || chosen.isBlank()) return; // annule
        Path file = Path.of(chosen);
        lastDir = file.getParent();
        onStart.run();
        Thread t = new Thread(() -> {
            byte[] png;
            try { png = encode(Files.readAllBytes(file)); }
            catch (IllegalArgumentException e) { Minecraft.getInstance().execute(() -> done.accept("", e.getMessage())); return; }
            catch (Exception e) {
                CitizenJournal.LOGGER.warn("[CitizenJournal] image {} : {}", file, e.toString());
                Minecraft.getInstance().execute(() -> done.accept("", "Image illisible."));
                return;
            }
            byte[] fpng = png;
            Minecraft.getInstance().execute(() -> send(fpng, done));
        }, "CitizenJournal-image");
        t.setDaemon(true);
        t.start();
    }

    /** Reduit l'image (largeur 1024 max) et la convertit en PNG. */
    static byte[] encode(byte[] raw) throws Exception {
        if (raw.length > 25 * 1024 * 1024) throw new IllegalArgumentException("Fichier trop lourd (25 Mo maximum).");
        BufferedImage src = ImageIO.read(new java.io.ByteArrayInputStream(raw));
        if (src == null) throw new IllegalArgumentException("Format non reconnu : choisissez un PNG ou un JPG.");
        int maxW = Limits.IMAGE_MAX_WIDTH, maxH = Limits.IMAGE_MAX_HEIGHT;
        for (int attempt = 0; attempt < 6; attempt++) {
            double s = Math.min(1.0, Math.min((double) maxW / src.getWidth(), (double) maxH / src.getHeight()));
            int w = Math.max(1, (int) Math.round(src.getWidth() * s)), h = Math.max(1, (int) Math.round(src.getHeight() * s));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bos);
            if (bos.size() <= Limits.IMAGE_MAX_BYTES - 64 * 1024) return bos.toByteArray();
            maxW = maxW * 3 / 4;
            maxH = maxH * 3 / 4;
        }
        throw new IllegalArgumentException("Image trop lourde, même réduite.");
    }

    private static void send(byte[] png, BiConsumer<String, String> done) {
        String id = UUID.randomUUID().toString();
        PENDING.put(id, new Pending(png, done));
        int total = (png.length + Limits.UPLOAD_CHUNK - 1) / Limits.UPLOAD_CHUNK;
        for (int i = 0; i < total; i++) {
            int from = i * Limits.UPLOAD_CHUNK;
            byte[] part = java.util.Arrays.copyOfRange(png, from, Math.min(png.length, from + Limits.UPLOAD_CHUNK));
            PacketDistributor.sendToServer(new Payloads.UploadChunk(id, i, total, part));
        }
    }

    static void onDone(Payloads.UploadDone p) {
        Pending pending = PENDING.remove(p.uploadId());
        if (pending == null) return;
        if (Limits.isImageId(p.imageId())) ImageCache.put(p.imageId(), pending.png());
        pending.done().accept(p.imageId(), p.error());
    }
}
