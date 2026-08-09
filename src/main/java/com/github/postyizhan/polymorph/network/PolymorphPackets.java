package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import moddedmite.rustedironcore.network.Network;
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

    /**
     * 客户端请求切换配方。
     *
     * <p>放在共通类而非客户端类：{@code Network.sendToServer} 与 {@code C2SSelectRecipe}
     * 都是共通类型，本方法不引用任何客户端类型，故不违反侧别隔离。服务端不会调它。
     */
    public static void sendSelect(int windowId, int recipeIndex, int outItemId, int outSubtype,
                                  int outStackSize) {
        Network.sendToServer(new C2SSelectRecipe(windowId, recipeIndex, outItemId, outSubtype,
                outStackSize));
    }
}
