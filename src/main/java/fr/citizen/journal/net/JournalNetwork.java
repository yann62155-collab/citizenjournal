package fr.citizen.journal.net;

import fr.citizen.journal.server.JournalServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.function.Consumer;

/** Enregistrement des paquets. Aucun import client ici : ce code est charge aussi sur serveur dedie. */
public final class JournalNetwork {
    public static final String VERSION = "1";

    /** Renseignes cote client uniquement (JournalClient). */
    public static volatile Consumer<Payloads.Screen> clientScreen;
    public static volatile Consumer<Payloads.UploadDone> clientUploadDone;
    public static volatile Consumer<Payloads.ImageData> clientImage;

    private JournalNetwork() { }

    public static void register(RegisterPayloadHandlersEvent event) {
        // optionnel : un joueur sans le mod (console) peut se connecter
        PayloadRegistrar r = event.registrar(VERSION).optional();
        r.playToServer(Payloads.Action.TYPE, Payloads.Action.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) JournalServer.onAction(sp, p.action(), p.json());
        });
        r.playToServer(Payloads.UploadChunk.TYPE, Payloads.UploadChunk.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) JournalServer.onUploadChunk(sp, p);
        });
        r.playToServer(Payloads.ImageRequest.TYPE, Payloads.ImageRequest.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) JournalServer.onImageRequest(sp, p.imageId());
        });
        r.playToClient(Payloads.Screen.TYPE, Payloads.Screen.CODEC, (p, ctx) -> {
            Consumer<Payloads.Screen> h = clientScreen;
            if (h != null) h.accept(p);
        });
        r.playToClient(Payloads.UploadDone.TYPE, Payloads.UploadDone.CODEC, (p, ctx) -> {
            Consumer<Payloads.UploadDone> h = clientUploadDone;
            if (h != null) h.accept(p);
        });
        r.playToClient(Payloads.ImageData.TYPE, Payloads.ImageData.CODEC, (p, ctx) -> {
            Consumer<Payloads.ImageData> h = clientImage;
            if (h != null) h.accept(p);
        });
    }
}
