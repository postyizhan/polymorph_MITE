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
        // 承重结构，勿删：RIC 的 NetServerHandlerMixin.handleCustomPayload 异常表条目数为 0,
        // readPacket 与 apply 均为裸调用。任何 Throwable 会上抛至 NetworkListenThread.networkTick,
        // 而后者只捕 Exception 不捕 Error；单人模式走 MemoryConnection 时直接崩游戏。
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
        // 承重结构，勿删：理由同 readPacket。此处恒在服务端主线程 tick 内执行
        // （Packet.canProcessAsync() 为 false 且 Packet250CustomPayload 未 override,
        // 故分发在 processReadPackets），Throwable 外泄会经 NetworkListenThread
        // 传播；单人模式走 MemoryConnection，直接崩游戏。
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
