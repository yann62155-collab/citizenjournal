package fr.citizen.journal.client;

import com.google.gson.JsonObject;
import fr.citizen.journal.net.Payloads;
import net.neoforged.neoforge.network.PacketDistributor;

final class ClientNet {
    private ClientNet() { }

    static void action(String action, JsonObject data) {
        PacketDistributor.sendToServer(new Payloads.Action(action, data == null ? "{}" : data.toString()));
    }

    static void action(String action, String key, long value) {
        JsonObject o = new JsonObject();
        o.addProperty(key, value);
        action(action, o);
    }
}
