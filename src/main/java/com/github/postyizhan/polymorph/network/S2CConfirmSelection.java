package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import com.github.postyizhan.polymorph.core.CraftingContainerAccess;
import com.github.postyizhan.polymorph.core.RecipeSelection;
import com.github.postyizhan.polymorph.core.SelectionStore;
import moddedmite.rustedironcore.network.Packet;
import moddedmite.rustedironcore.network.PacketByteBuf;
import net.minecraft.EntityPlayer;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.ResourceLocation;

public record S2CConfirmSelection(int windowId, int recipeIndex, int outItemId, int outSubtype,
                                  int outStackSize) implements Packet {
    public static Packet readPacket(PacketByteBuf buf) {
        // 承重结构，勿删：RIC 的 NetClientHandlerMixin.handleCustomPayload 同样无异常表,
        // 且 NetClientHandler.processReadPackets 无兜底。Throwable 外泄即崩客户端。
        try {
            return new S2CConfirmSelection(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt());
        } catch (Throwable throwable) {
            Polymorph.LOGGER.error("Failed to read recipe selection confirmation", throwable);
            return IgnoredPacket.INSTANCE;
        }
    }
    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(windowId);
        buf.writeVarInt(recipeIndex);
        buf.writeVarInt(outItemId);
        buf.writeVarInt(outSubtype);
        buf.writeVarInt(outStackSize);
    }

    @Override
    public void apply(EntityPlayer player) {
        // 承重结构，勿删：理由同 readPacket。onCraftMatrixChanged 会走进
        // MITEContainerCraftingMixin 的 redirect，其内部无 try/catch。
        try {
            if (!(player.openContainer instanceof MITEContainerCrafting container)
                    || container.windowId != windowId) {
                return;
            }
            SelectionStore.set(player, true, new RecipeSelection(recipeIndex, outItemId, outSubtype, outStackSize));
            ((CraftingContainerAccess) container).polymorph$forceRefresh();
            container.onCraftMatrixChanged(container.craft_matrix);
        } catch (Throwable throwable) {
            Polymorph.LOGGER.error("Failed to apply recipe selection confirmation", throwable);
        }
    }

    @Override
    public ResourceLocation getChannel() {
        return PolymorphPackets.S2C_CONFIRM;
    }

    private enum IgnoredPacket implements Packet {
        INSTANCE;

        @Override
        public void write(PacketByteBuf buf) {
        }

        @Override
        public void apply(EntityPlayer player) {
        }

        @Override
        public ResourceLocation getChannel() {
            return PolymorphPackets.S2C_CONFIRM;
        }
    }
}
