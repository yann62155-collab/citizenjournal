package fr.citizen.journal;

import java.util.List;
import java.util.regex.Pattern;

/** Limites communes au client et au serveur (le serveur revalide tout). */
public final class Limits {
    public static final String TEXTE = "TEXTE", IMAGE = "IMAGE", INTERVIEW = "INTERVIEW";
    public static final List<String> CATEGORIES = List.of("Actualité", "Interview", "Enquête", "Chronique", "Annonce", "Économie", "Culture", "Aventure");

    public static final int TITLE = 80;
    public static final int SUBTITLE = 160;
    public static final int PARAGRAPH = 1500;
    public static final int CAPTION = 120;
    public static final int QUESTION = 200;
    public static final int WHO = 40;
    public static final int MAX_BLOCKS = 16;
    /** total des textes d'un article (le paquet client -> serveur est limite a 32 Ko) */
    public static final int TOTAL_CHARS = 9000;

    /** image envoyee par le client : taille maximale apres conversion */
    public static final int IMAGE_MAX_BYTES = 2 * 1024 * 1024;
    public static final int IMAGE_MAX_WIDTH = 1024;
    public static final int IMAGE_MAX_HEIGHT = 1400;
    public static final int UPLOAD_CHUNK = 24_000;
    public static final int DOWNLOAD_CHUNK = 256_000;

    private static final Pattern IMAGE_ID = Pattern.compile("^[a-f0-9]{32}$");

    private Limits() { }

    public static boolean isImageId(String s) { return s != null && IMAGE_ID.matcher(s).matches(); }
}
