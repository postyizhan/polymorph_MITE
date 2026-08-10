package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import com.github.postyizhan.polymorph.core.ClientSelectionBridge;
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
    /**
     * recipeIndex 取此值时表示「清除选择」，其余三个指纹字段无意义。
     *
     * <p>没有它，客户端的乐观更新在服务端拒绝时无法回滚。varint 负数往返已复验：
     * RIC 的 writeVarInt 用 iushr（-1 编 5 字节），readVarInt 在 numRead &gt; 5 才抛。
     */
    public static final int CLEAR_SENTINEL = -1;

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
            boolean cleared = recipeIndex == CLEAR_SENTINEL;
            if (cleared) {
                // 服务端拒绝了请求或已丢弃选择 → 回滚客户端的乐观更新。
                SelectionStore.clear(player, true);
            } else {
                SelectionStore.set(player, true,
                        new RecipeSelection(recipeIndex, outItemId, outSubtype, outStackSize));
            }
            // 经共通接口通知客户端 UI，不直接引用 ClientSelectionState —— 后者持有客户端
            // 类型，dedicated server 上校验本类时会触发解析并抛 NoClassDefFoundError。
            // 服务端 get() 恒返回 null，故必须判空。
            ClientSelectionBridge bridge = ClientSelectionBridge.get();
            if (bridge != null) {
                bridge.onSelectionConfirmed(cleared);
            }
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
