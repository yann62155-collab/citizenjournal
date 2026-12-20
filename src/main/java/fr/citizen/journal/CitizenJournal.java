package fr.citizen.journal;

import com.mojang.logging.LogUtils;
import fr.citizen.journal.net.JournalNetwork;
import fr.citizen.journal.server.JournalCommands;
import fr.citizen.journal.server.JournalServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

@Mod(CitizenJournal.MODID)
public class CitizenJournal {
    public static final String MODID = "citizenjournal";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CitizenJournal(IEventBus modBus) {
        JournalConfig.load();
        modBus.addListener(JournalNetwork::register);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> JournalServer.start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> JournalServer.stop());
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> JournalCommands.register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> JournalServer.forget(e.getEntity().getUUID()));
    }
}
