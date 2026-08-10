package com.github.postyizhan.polymorph.network;

import com.github.postyizhan.polymorph.Polymorph;
import com.github.postyizhan.polymorph.core.CraftingContainerAccess;
import com.github.postyizhan.polymorph.core.RecipeSelection;
import com.github.postyizhan.polymorph.core.SelectionStore;
import moddedmite.rustedironcore.network.Network;
import net.minecraft.CraftingManager;
import net.minecraft.IRecipe;
import net.minecraft.ItemStack;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class RecipeSelectionHandler {
    private static final Map<String, RateState> RATE_STATES = new HashMap<>();

    private RecipeSelectionHandler() {
    }

    public static boolean select(ServerPlayer player, int windowId, int recipeIndex,
                                 int outItemId, int outSubtype, int outStackSize) {
        if (!(player.openContainer instanceof MITEContainerCrafting container)) {
            return false;
        }
        if (container.windowId != windowId || !container.canInteractWith(player)) {
            return false;
        }

        List recipes = CraftingManager.getInstance().getRecipeList();
        if (recipeIndex < 0 || recipeIndex >= recipes.size()) {
            return false;
        }
        if (!allowPacket(player)) {
            return false;
        }

        RecipeSelection current = SelectionStore.get(player, false);
        if (current != null && current.globalIndex() == recipeIndex
                && current.outItemId() == outItemId && current.outSubtype() == outSubtype
                && current.outStackSize() == outStackSize) {
            sendSelection(player, container, current);
            return true;
        }

        IRecipe recipe = (IRecipe) recipes.get(recipeIndex);
        ItemStack output = recipe.getRecipeOutput();
        if (output == null || output.itemID != outItemId || output.getItemSubtype() != outSubtype
                || output.stackSize != outStackSize) {
            sendCurrentSelection(player, container, current);
            return false;
        }

        RecipeSelection selection = new RecipeSelection(recipeIndex, outItemId, outSubtype, outStackSize);
        SelectionStore.set(player, false, selection);
        ((CraftingContainerAccess) container).polymorph$forceRefresh();
        container.onCraftMatrixChanged(container.craft_matrix);
        Network.sendToClient(player, new S2CConfirmSelection(container.windowId, recipeIndex,
                outItemId, outSubtype, outStackSize));
        return true;
    }

    public static void clearRateState(ServerPlayer player) {
        RATE_STATES.remove(player.getCommandSenderName());
    }

    private static boolean allowPacket(ServerPlayer player) {
        String name = player.getCommandSenderName();
        RateState state = RATE_STATES.get(name);
        if (state == null || state.tick != player.ticksExisted) {
            RATE_STATES.put(name, new RateState(player.ticksExisted, 1));
            return true;
        }
        if (state.count >= 2) {
            return false;
        }
        state.count++;
        return true;
    }

    /**
     * 请求被拒时把服务端真值回传，纠正客户端的乐观更新。
     *
     * <p>无有效选择时发 {@link S2CConfirmSelection#CLEAR_SENTINEL} 而非静默 return ——
     * 阶段 B 没有乐观更新，静默是安全的；阶段 C 加了乐观更新后，静默会让客户端的乐观值
     * 永久粘住，UI 与服务端真值长期分叉。
     *
     * <p>varint 负数往返已复验：RIC 的 writeVarInt 用 iushr（-1 编 5 字节），readVarInt 在
     * numRead &gt; 5 才抛，恰好 5 字节可读回。C2S 侧已有 recipeIndex &lt; 0 守卫，
     * 哨兵只走 S2C 方向。
     */
    private static void sendCurrentSelection(ServerPlayer player, MITEContainerCrafting container,
                                             RecipeSelection current) {
        if (current == null) {
            sendClear(player, container);
            return;
        }
        List recipes = CraftingManager.getInstance().getRecipeList();
        if (current.globalIndex() < 0 || current.globalIndex() >= recipes.size()) {
            sendClear(player, container);
            return;
        }
        ItemStack output = ((IRecipe) recipes.get(current.globalIndex())).getRecipeOutput();
        if (output != null && output.itemID == current.outItemId()
                && output.getItemSubtype() == current.outSubtype()
                && output.stackSize == current.outStackSize()) {
            sendSelection(player, container, current);
        } else {
            // 存的选择已对不上配方表（第三方 mod 重注册配方等），服务端侧也该丢弃。
            SelectionStore.clear(player, false);
            sendClear(player, container);
        }
    }

    private static void sendClear(ServerPlayer player, MITEContainerCrafting container) {
        Network.sendToClient(player, new S2CConfirmSelection(container.windowId,
                S2CConfirmSelection.CLEAR_SENTINEL, 0, 0, 0));
    }

    private static void sendSelection(ServerPlayer player, MITEContainerCrafting container,
                                      RecipeSelection selection) {
        Network.sendToClient(player, new S2CConfirmSelection(container.windowId, selection.globalIndex(),
                selection.outItemId(), selection.outSubtype(), selection.outStackSize()));
    }

    private static final class RateState {
        private final int tick;
        private int count;

        private RateState(int tick, int count) {
            this.tick = tick;
            this.count = count;
        }
    }
}
