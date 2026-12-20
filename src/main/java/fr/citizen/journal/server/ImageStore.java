package fr.citizen.journal.server;

import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.Limits;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Images des articles : &lt;monde&gt;/citizenjournal/images/&lt;id&gt;.png.
 * Toute image recue est relue puis reecrite en PNG par le serveur (rien d'autre n'est garde du fichier envoye).
 */
public final class ImageStore {
    private final Path dir;
    private final Map<UUID, Upload> uploads = new ConcurrentHashMap<>();

    private static final class Upload {
        final String id;
        final int total;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int next;
        final long startedAt = System.currentTimeMillis();
        Upload(String id, int total) { this.id = id; this.total = total; }
    }

    public ImageStore(Path dir) {
        this.dir = dir.resolve("images");
        try { Files.createDirectories(this.dir); } catch (IOException e) { CitizenJournal.LOGGER.error("[CitizenJournal] dossier images : {}", e.toString()); }
    }

    public Path file(String imageId) {
        if (!Limits.isImageId(imageId)) throw new IllegalArgumentException("identifiant d'image invalide");
        return dir.resolve(imageId + ".png");
    }

    public boolean exists(String imageId) { return Limits.isImageId(imageId) && Files.exists(file(imageId)); }

    public byte[] read(String imageId) throws IOException { return Files.readAllBytes(file(imageId)); }

    public void delete(String imageId) {
        try { if (Limits.isImageId(imageId)) Files.deleteIfExists(file(imageId)); } catch (IOException ignored) { }
    }

    /**
     * Ajoute un morceau. @return null tant que l'image n'est pas complete, puis l'identifiant de l'image enregistree.
     * @throws IllegalArgumentException si l'envoi est invalide (message lisible par le joueur)
     */
    public String chunk(UUID player, String uploadId, int index, int total, byte[] data) throws IOException {
        int maxChunks = (Limits.IMAGE_MAX_BYTES + 512 * 1024) / Limits.UPLOAD_CHUNK + 1;
        if (total <= 0 || total > maxChunks) throw new IllegalArgumentException("Image trop lourde.");
        Upload up = uploads.get(player);
        if (index == 0 || up == null || !up.id.equals(uploadId)) {
            if (index != 0) throw new IllegalArgumentException("Envoi interrompu, recommencez.");
            up = new Upload(uploadId, total);
            uploads.put(player, up);
        }
        if (index != up.next || total != up.total) { uploads.remove(player); throw new IllegalArgumentException("Envoi interrompu, recommencez."); }
        if (System.currentTimeMillis() - up.startedAt > 120_000) { uploads.remove(player); throw new IllegalArgumentException("Envoi trop long, recommencez."); }
        up.bytes.write(data);
        up.next++;
        if (up.bytes.size() > Limits.IMAGE_MAX_BYTES + 512 * 1024) { uploads.remove(player); throw new IllegalArgumentException("Image trop lourde."); }
        if (up.next < up.total) return null;
        uploads.remove(player);
        return store(up.bytes.toByteArray());
    }

    public void forget(UUID player) { uploads.remove(player); }

    /** Relit l'image, la reduit si besoin et l'enregistre en PNG. */
    public String store(byte[] raw) throws IOException {
        BufferedImage src;
        try { src = ImageIO.read(new ByteArrayInputStream(raw)); }
        catch (Exception e) { throw new IllegalArgumentException("Fichier image illisible."); }
        if (src == null) throw new IllegalArgumentException("Format d'image non reconnu (PNG ou JPG).");
        if (src.getWidth() < 8 || src.getHeight() < 8) throw new IllegalArgumentException("Image trop petite.");
        byte[] png = encode(src, Limits.IMAGE_MAX_WIDTH, Limits.IMAGE_MAX_HEIGHT);
        int max = Limits.IMAGE_MAX_WIDTH;
        while (png.length > Limits.IMAGE_MAX_BYTES && max > 256) {
            max = max * 3 / 4;
            png = encode(src, max, max * Limits.IMAGE_MAX_HEIGHT / Limits.IMAGE_MAX_WIDTH);
        }
        if (png.length > Limits.IMAGE_MAX_BYTES) throw new IllegalArgumentException("Image trop lourde.");
        String id = HexFormat.of().formatHex(random16());
        Files.write(file(id), png);
        return id;
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private static byte[] random16() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return b;
    }

    static byte[] encode(BufferedImage src, int maxW, int maxH) throws IOException {
        double scale = Math.min(1.0, Math.min((double) maxW / src.getWidth(), (double) maxH / src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(out, "png", bos);
        return bos.toByteArray();
    }
}
