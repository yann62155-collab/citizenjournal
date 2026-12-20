package fr.citizen.journal.api;

import fr.citizen.journal.server.JournalServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Facade stable pour les autres mods Citizen (appelee par reflexion, sans dependance de compilation).
 * Citizen Economy s'en sert pour son onglet « Journal ».
 */
public final class JournalApi {
    private JournalApi() { }

    /** Version du contrat (augmente si une signature change). */
    public static int version() { return 1; }

    /**
     * Ouvre le journal chez le joueur : kiosque (companyId &lt; 0) ou redaction du journal donne.
     * Utilisable depuis n'importe quel fil. @return null si l'ecran s'ouvre, sinon un message pour le joueur
     */
    public static String ouvrir(ServerPlayer player, long companyId) { return JournalServer.open(player, companyId); }
}
