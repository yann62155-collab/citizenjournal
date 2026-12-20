package fr.citizen.journal.client;

import fr.citizen.journal.CitizenJournal;
import fr.citizen.journal.net.JournalNetwork;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Partie client : ecrans du journal, images. */
@Mod(value = CitizenJournal.MODID, dist = Dist.CLIENT)
public class JournalClientMod {
    public JournalClientMod(IEventBus modBus) {
        JournalNetwork.clientScreen = p -> Minecraft.getInstance().execute(() -> ScreenRouter.show(p.json()));
        JournalNetwork.clientUploadDone = p -> Minecraft.getInstance().execute(() -> ImagePicker.onDone(p));
        JournalNetwork.clientImage = p -> Minecraft.getInstance().execute(() -> ImageCache.onData(p));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> ImageCache.clear());
    }
}
