package fr.citizen.journal;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.neoforged.fml.loading.FMLPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/citizenjournal.json — relu par /cjournal reload. */
public class JournalConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static volatile JournalConfig instance = new JournalConfig();

    public String _aide_tokenBot = "Vide = le bot de Citizen Discord est réutilisé (même token). Sinon, token d'un autre bot.";
    public String tokenBot = "";

    public String _aide_idSalonJournal = "Identifiant du salon Discord où les articles sont publiés (clic droit sur le salon → Copier l'identifiant).";
    public String idSalonJournal = "";

    public String _aide_idRoleMention = "Rôle Discord mentionné à chaque publication (vide = aucune mention).";
    public String idRoleMention = "";

    public String _aide_ecusParReaction = "Écus versés sur le compte pro du journal pour chaque membre Discord qui réagit à l'article (une seule fois par membre et par article).";
    public long ecusParReaction = 100;

    public String _aide_ecusParLecture = "Écus versés sur le compte pro du journal quand un joueur ouvre un de ses articles en jeu (une seule fois par joueur et par article ; les membres du journal ne comptent pas). 0 = désactivé.";
    public long ecusParLecture = 25;

    public String _aide_plafondEcusParArticle = "Maximum d'écus gagnés par un article (0 = pas de plafond).";
    public long plafondEcusParArticle = 0;

    public String _aide_joursSuiviReactions = "Pendant combien de jours après la publication les réactions rapportent des écus (0 = toujours).";
    public int joursSuiviReactions = 14;

    public String _aide_intervalleVerificationSecondes = "Toutes les N secondes, les réactions des articles publiés sont relues (60 minimum).";
    public int intervalleVerificationSecondes = 120;

    public String _aide_exclureReactionAuteur = "La réaction de l'auteur de l'article (compte Discord lié par /pseudo) ne rapporte rien.";
    public boolean exclureReactionAuteur = true;

    public String _aide_emojiAuto = "Réaction ajoutée par le bot sous chaque article pour inviter à réagir (vide = aucune). La réaction du bot ne rapporte rien.";
    public String emojiAuto = "📰";

    public String _aide_couleurEmbed = "Couleur de l'encadré Discord (#RRGGBB).";
    public String couleurEmbed = "#B8860B";

    public String _aide_publicationParEmployes = "true = les employés publient eux-mêmes. false = ils proposent, le patron ou le gérant publie.";
    public boolean publicationParEmployes = false;

    public String _aide_annonceEnJeu = "Annonce dans le chat du jeu à chaque nouvel article.";
    public boolean annonceEnJeu = true;

    public String _aide_maxImagesParArticle = "Nombre d'images maximum dans un article (Discord en affiche 10 au plus).";
    public int maxImagesParArticle = 6;

    public String _aide_nomDuJournal = "Nom affiché en tête du kiosque.";
    public String nomDuJournal = "La Gazette du Royaume";

    public static JournalConfig get() { return instance; }

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("citizenjournal.json"); }

    public static synchronized void load() {
        Path f = file();
        JournalConfig cfg = null;
        if (Files.exists(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                cfg = GSON.fromJson(r, JournalConfig.class);
            } catch (Exception e) {
                CitizenJournal.LOGGER.error("[CitizenJournal] citizenjournal.json illisible, valeurs par défaut utilisées : {}", e.toString());
            }
        }
        if (cfg == null) cfg = new JournalConfig();
        cfg.clamp();
        instance = cfg;
        save(cfg); // ajoute les nouvelles options sans toucher aux valeurs
    }

    private void clamp() {
        if (ecusParReaction < 0) ecusParReaction = 0;
        if (ecusParLecture < 0) ecusParLecture = 0;
        if (plafondEcusParArticle < 0) plafondEcusParArticle = 0;
        if (joursSuiviReactions < 0) joursSuiviReactions = 0;
        if (intervalleVerificationSecondes < 60) intervalleVerificationSecondes = 60;
        maxImagesParArticle = Math.max(0, Math.min(10, maxImagesParArticle));
        if (tokenBot == null) tokenBot = "";
        if (idSalonJournal == null) idSalonJournal = "";
        if (idRoleMention == null) idRoleMention = "";
        if (emojiAuto == null) emojiAuto = "";
        if (couleurEmbed == null) couleurEmbed = "#B8860B";
        if (nomDuJournal == null || nomDuJournal.isBlank()) nomDuJournal = "La Gazette du Royaume";
    }

    private static void save(JournalConfig cfg) {
        try {
            Files.createDirectories(file().getParent());
            try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) { GSON.toJson(cfg, w); }
        } catch (Exception e) {
            CitizenJournal.LOGGER.warn("[CitizenJournal] impossible d'écrire citizenjournal.json : {}", e.toString());
        }
    }

    public int embedColor() {
        try { return Integer.parseInt(couleurEmbed.replace("#", "").trim(), 16); } catch (NumberFormatException e) { return 0xB8860B; }
    }
}
