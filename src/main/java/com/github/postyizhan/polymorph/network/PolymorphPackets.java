package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import moddedmite.rustedironcore.network.PacketReader;
import net.minecraft.ResourceLocation;
public final class PolymorphPackets {
    public static final ResourceLocation C2S_SELECT = new ResourceLocation(Polymorph.MOD_ID, "select_recipe");
    public static final ResourceLocation S2C_CONFIRM = new ResourceLocation(Polymorph.MOD_ID, "confirm_selection");

    private PolymorphPackets() {
    }

    public static void registerServerReaders() {
        PacketReader.registerServerPacketReader(C2S_SELECT, C2SSelectRecipe::readPacket);
    }

    public static void registerClientReaders() {
        PacketReader.registerClientPacketReader(S2C_CONFIRM, S2CConfirmSelection::readPacket);
    }
}
