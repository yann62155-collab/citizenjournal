package fr.citizen.journal.net;

import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.Limits;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Paquets du journal. Rien de ce que le client envoie n'est cru : identite et droits viennent du serveur. */
public final class Payloads {
    private Payloads() { }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(CitizenJournal.MODID, path); }

    /** Client -> serveur : action (kiosque, lire, sauver, publier...) et ses donnees en JSON. */
    public record Action(String action, String json) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(id("action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), Action::action,
                ByteBufCodecs.stringUtf8(30_000), Action::json,
                Action::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Serveur -> client : ecran a afficher (JSON). */
    public record Screen(String json) implements CustomPacketPayload {
        public static final Type<Screen> TYPE = new Type<>(id("screen"));
        public static final StreamCodec<ByteBuf, Screen> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1_000_000), Screen::json, Screen::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client -> serveur : morceau d'une image importee. */
    public record UploadChunk(String uploadId, int index, int total, byte[] data) implements CustomPacketPayload {
        public static final Type<UploadChunk> TYPE = new Type<>(id("upload"));
        public static final StreamCodec<ByteBuf, UploadChunk> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(40), UploadChunk::uploadId,
                ByteBufCodecs.VAR_INT, UploadChunk::index,
                ByteBufCodecs.VAR_INT, UploadChunk::total,
                ByteBufCodecs.byteArray(Limits.UPLOAD_CHUNK), UploadChunk::data,
                UploadChunk::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Serveur -> client : resultat d'un import (imageId vide = echec, voir error). */
    public record UploadDone(String uploadId, String imageId, String error) implements CustomPacketPayload {
        public static final Type<UploadDone> TYPE = new Type<>(id("upload_done"));
        public static final StreamCodec<ByteBuf, UploadDone> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(40), UploadDone::uploadId,
                ByteBufCodecs.stringUtf8(40), UploadDone::imageId,
                ByteBufCodecs.stringUtf8(300), UploadDone::error,
                UploadDone::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client -> serveur : demande d'une image a afficher. */
    public record ImageRequest(String imageId) implements CustomPacketPayload {
        public static final Type<ImageRequest> TYPE = new Type<>(id("image_request"));
        public static final StreamCodec<ByteBuf, ImageRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(40), ImageRequest::imageId, ImageRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Serveur -> client : morceau d'une image (total = 0 : image introuvable). */
    public record ImageData(String imageId, int index, int total, byte[] data) implements CustomPacketPayload {
        public static final Type<ImageData> TYPE = new Type<>(id("image"));
        public static final StreamCodec<ByteBuf, ImageData> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(40), ImageData::imageId,
                ByteBufCodecs.VAR_INT, ImageData::index,
                ByteBufCodecs.VAR_INT, ImageData::total,
                ByteBufCodecs.byteArray(Limits.DOWNLOAD_CHUNK), ImageData::data,
                ImageData::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
