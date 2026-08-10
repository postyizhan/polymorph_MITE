package com.github.postyizhan.polymorph;

import com.github.postyizhan.polymorph.command.PolymorphCommand;
import com.github.postyizhan.polymorph.core.CandidateSnapshot;
import com.github.postyizhan.polymorph.core.SelectionStore;
import com.github.postyizhan.polymorph.network.PolymorphPackets;
import com.github.postyizhan.polymorph.network.RecipeSelectionHandler;
import moddedmite.rustedironcore.api.event.Handlers;
import moddedmite.rustedironcore.api.event.listener.IPlayerEventListener;
import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.ModResourceManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Polymorph implements ModInitializer {
    public static final String MOD_ID = "polymorph";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ModResourceManager.addResourcePackDomain(MOD_ID);
        PolymorphPackets.registerServerReaders();
        Handlers.Command.register(event -> event.register(new PolymorphCommand()));
        Handlers.PlayerEvent.register(new IPlayerEventListener() {
            @Override
            public void onPlayerLoggedOut(moddedmite.rustedironcore.api.event.events.PlayerLoggedOutEvent event) {
                SelectionStore.clear(event.player(), false);
                RecipeSelectionHandler.clearRateState(event.player());
                CandidateSnapshot.clear(event.player());
            }
        });
        LOGGER.info("Polymorph initialized");
    }
}
