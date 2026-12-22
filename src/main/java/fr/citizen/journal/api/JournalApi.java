package fr.citizen.journal.api;

import fr.citizen.journal.server.JournalServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Facade stable pour les autres mods Citizen (appelee par reflexion, sans dependance de compilation).
 * Citizen Economy s'en sert pour son onglet « Journal », en jeu et sur son panneau web.
 */
public final class JournalApi {
    private JournalApi() { }

    /** Version du contrat (augmente si une signature change). */
    public static int version() { return 3; }

    /**
     * Ouvre le journal chez le joueur : kiosque (companyId &lt; 0) ou redaction du journal donne.
     * Utilisable depuis n'importe quel fil. @return null si l'ecran s'ouvre, sinon un message pour le joueur
     */
    public static String ouvrir(ServerPlayer player, long companyId) { return JournalServer.open(player, companyId); }

    /** Articles du journal (version 2+), voir JournalServer.webArticles. Appel bloquant : jamais depuis le thread serveur. */
    public static List<String[]> articles(long companyId) { return JournalServer.webArticles(companyId); }

    /** Contenu d'un article (version 2+), voir JournalServer.webArticle. */
    public static List<String[]> article(long companyId, long articleId) { return JournalServer.webArticle(companyId, articleId); }

    /** publier / brouillon / supprimer (version 2+). @return le message à afficher ; une erreur lève IllegalStateException */
    public static String action(long companyId, long articleId, String action, String byName, UUID by, boolean manager) {
        return JournalServer.webAction(companyId, articleId, action, byName, by, manager);
    }

    /** Nouvel article en brouillon (version 3+). @return son identifiant */
    public static long creer(long companyId, String companyName, String authorName, UUID author) {
        return JournalServer.webCreate(companyId, companyName, authorName, author);
    }

    /** Modification d'un article (version 3+), voir JournalServer.webEdit. @return le message à afficher */
    public static String modifier(long companyId, long articleId, String op, Map<String, String> args) {
        return JournalServer.webEdit(companyId, articleId, op, args);
    }

    /** Image d'un bloc image (version 3+). @return le message à afficher */
    public static String image(long companyId, long articleId, int index, byte[] data) {
        return JournalServer.webImage(companyId, articleId, index, data);
    }

    /** PNG d'une image du journal (version 3+), null si elle n'est pas à lui. */
    public static byte[] imageData(long companyId, String imageId) { return JournalServer.webImageData(companyId, imageId); }
}
