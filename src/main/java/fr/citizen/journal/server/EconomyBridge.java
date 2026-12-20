package fr.citizen.journal.server;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Ce que le journal utilise de Citizen Economy (0.2.5+). Pas de dependance de compilation : appel par reflexion.
 * Appels bloquants (base de donnees) : jamais depuis le thread serveur.
 */
public final class EconomyBridge {
    public static final String EMBLEM = "JOU";
    private static final String API = "fr.citizen.economy.api.Entreprises";

    /** Un journal dont le joueur est membre. */
    public record Journal(long id, String name, String matricule, String role) {
        public boolean manager() { return "OWNER".equals(role) || "MANAGER".equals(role); }
    }

    private EconomyBridge() { }

    private static Class<?> api() {
        try { return Class.forName(API); } catch (ClassNotFoundException | LinkageError e) { return null; }
    }

    public static boolean available() { return api() != null; }

    private static Object call(String name, Class<?>[] types, Object... args) {
        Class<?> api = api();
        if (api == null) throw new IllegalStateException("Citizen Economy (0.2.5 ou plus) n'est pas installé");
        try {
            Method m = api.getMethod(name, types);
            return m.invoke(null, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException(c.getMessage() == null ? c.toString() : c.getMessage(), c);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Citizen Economy trop ancien (" + name + " absent) : mettez-le à jour en 0.2.5 ou plus", e);
        }
    }

    /** Journaux (entreprises actives d'emblème JOU) dont le joueur est membre. */
    @SuppressWarnings("unchecked")
    public static List<Journal> journalsOf(UUID player) {
        List<String[]> rows = (List<String[]>) call("membreDe", new Class<?>[]{UUID.class, String.class}, player, EMBLEM);
        List<Journal> out = new ArrayList<>();
        for (String[] r : rows) out.add(new Journal(Long.parseLong(r[0]), r[1], r[2], r[3]));
        return out;
    }

    /** Tous les journaux actifs (pour les administrateurs). */
    @SuppressWarnings("unchecked")
    public static List<Journal> allJournals() {
        List<String[]> rows = (List<String[]>) call("parEmbleme", new Class<?>[]{String.class}, EMBLEM);
        List<Journal> out = new ArrayList<>();
        for (String[] r : rows) out.add(new Journal(Long.parseLong(r[0]), r[1], r[2], "ADMIN"));
        return out;
    }

    /** Verse des ecus sur le compte pro du journal ; la meme cle ne paie qu'une fois. @return true si verse maintenant */
    @SuppressWarnings("unchecked")
    public static boolean credit(long companyId, long amount, String key, String description) {
        CompletableFuture<Boolean> f = (CompletableFuture<Boolean>) call("crediter",
                new Class<?>[]{long.class, long.class, String.class, String.class}, companyId, amount, key, description);
        return f.join();
    }
}
