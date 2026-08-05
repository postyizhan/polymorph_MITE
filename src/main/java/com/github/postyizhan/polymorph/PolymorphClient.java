package com.github.postyizhan.polymorph;

import com.github.postyizhan.polymorph.network.PolymorphPackets;
import net.fabricmc.api.ClientModInitializer;

public class PolymorphClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        PolymorphPackets.registerClientReaders();
        Polymorph.LOGGER.info("Polymorph client initialized");
    }
}
