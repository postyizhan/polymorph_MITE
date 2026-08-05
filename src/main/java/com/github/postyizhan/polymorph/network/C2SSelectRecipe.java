package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import moddedmite.rustedironcore.network.Packet;
import moddedmite.rustedironcore.network.PacketByteBuf;
import moddedmite.rustedironcore.network.Network;
import net.minecraft.EntityPlayer;
import net.minecraft.ResourceLocation;
import net.minecraft.ServerPlayer;

public record C2SSelectRecipe(int windowId, int recipeIndex, int outItemId, int outSubtype,
                              int outStackSize) implements Packet {
    public static Packet readPacket(PacketByteBuf buf) {
        try {
            return new C2SSelectRecipe(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt());
        } catch (Throwable throwable) {
            Polymorph.LOGGER.error("Failed to read recipe selection packet", throwable);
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
        try {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            RecipeSelectionHandler.select(serverPlayer, windowId, recipeIndex, outItemId, outSubtype, outStackSize);
        } catch (Throwable throwable) {
            Polymorph.LOGGER.error("Failed to apply recipe selection packet", throwable);
        }
    }

    @Override
    public ResourceLocation getChannel() {
        return PolymorphPackets.C2S_SELECT;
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
            return PolymorphPackets.C2S_SELECT;
        }
    }
}
