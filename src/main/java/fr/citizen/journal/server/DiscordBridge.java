package fr.citizen.journal.server;

import fr.citizen.journal.JournalConfig;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ce que le journal emprunte a Citizen Discord : le token du bot et les comptes lies par /pseudo. Par reflexion. */
public final class DiscordBridge {
    private DiscordBridge() { }

    /** Token du bot : celui de la config du journal, sinon celui de Citizen Discord. Vide = aucun. */
    public static String token() {
        String own = JournalConfig.get().tokenBot.trim();
        if (!own.isEmpty()) return own;
        try {
            Class<?> cfg = Class.forName("fr.citizen.discord.DiscordConfig");
            Object inst = cfg.getMethod("get").invoke(null);
            Object t = cfg.getField("tokenBot").get(inst);
            String s = t == null ? "" : t.toString().trim();
            return s.startsWith("COLLE_ICI") ? "" : s;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return "";
        }
    }

    /** Identifiants Discord lies (via /pseudo de Citizen Discord) au pseudo Minecraft donne. */
    @SuppressWarnings("unchecked")
    public static Set<String> discordIdsOf(String minecraftName) {
        Set<String> out = new HashSet<>();
        if (minecraftName == null || minecraftName.isBlank()) return out;
        try {
            Class<?> api = Class.forName("fr.citizen.discord.api.DiscordApi");
            Method norm = api.getMethod("normalize", String.class);
            Map<String, List<String>> links = (Map<String, List<String>>) api.getMethod("allLinks").invoke(null);
            String me = (String) norm.invoke(null, minecraftName);
            for (Map.Entry<String, List<String>> e : links.entrySet())
                for (String p : e.getValue()) if (me.equals(norm.invoke(null, p))) out.add(e.getKey());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // Citizen Discord absent : personne n'est exclu
        }
        return out;
    }
}
