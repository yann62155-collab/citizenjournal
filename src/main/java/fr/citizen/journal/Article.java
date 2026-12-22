package fr.citizen.journal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Un article du journal. Enregistre en JSON (Gson) dans le dossier du monde. */
public class Article {
    public static final String BROUILLON = "BROUILLON", PROPOSE = "PROPOSE", PUBLIE = "PUBLIE";

    public long id;
    public long companyId;
    public String companyName = "";
    public String authorId = "";
    public String authorName = "";
    public String title = "";
    public String subtitle = "";
    public String category = Limits.CATEGORIES.get(0);
    public List<Block> blocks = new ArrayList<>();
    public String status = BROUILLON;
    public long createdAt;
    public long updatedAt;
    public long publishedAt;
    public String publishedBy = "";

    // Discord
    public String discordChannelId = "";
    public String discordMessageId = "";
    public String discordError = "";
    public Set<String> rewardedUsers = new LinkedHashSet<>();
    public long earned;
    public int reactions;

    // lectures en jeu
    public Set<String> readers = new LinkedHashSet<>();
    public long readEarned;

    public static class Block {
        public String type = Limits.TEXTE;
        /** texte du paragraphe, legende de l'image ou question de l'interview */
        public String text = "";
        /** reponse de l'interview */
        public String answer = "";
        /** personne interviewee */
        public String who = "";
        /** identifiant de l'image (32 caracteres hexadecimaux) */
        public String image = "";

        public Block() { }
        public Block(String type) { this.type = type; }
    }

    public List<String> images() {
        List<String> out = new ArrayList<>();
        for (Block b : blocks) if (Limits.IMAGE.equals(b.type) && Limits.isImageId(b.image)) out.add(b.image);
        return out;
    }
}
