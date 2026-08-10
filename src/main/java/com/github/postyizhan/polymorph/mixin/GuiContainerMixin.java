package com.github.postyizhan.polymorph.mixin;

import com.github.postyizhan.polymorph.client.gui.GuiOffsetAccess;
import com.github.postyizhan.polymorph.client.gui.SelectorGeometry;
import com.github.postyizhan.polymorph.client.gui.SelectorRenderer;
import com.github.postyizhan.polymorph.core.ClientSelectionState;
import com.github.postyizhan.polymorph.core.CraftingContainerAccess;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import com.github.postyizhan.polymorph.network.PolymorphPackets;
import net.minecraft.Container;
import net.minecraft.GuiContainer;
import net.minecraft.ItemStack;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 选择器的绘制转发与点击拦截。绘制逻辑在 {@link SelectorRenderer}（普通静态类），
 * 本 mixin 只做转发 + 提供 protected 成员的可达性。
 *
 * <p>点击**三方法齐拦**：{@code GuiScreen.handleMouseInput} 有三条互斥分发路径
 * （mouseClicked 按下 / mouseMovedOrUp 释放 / mouseClickMove 按住移动）。只拦第一条会
 * 造成「按下被吞、释放泄漏」→ field_94074_J 双击标记残留、clickedSlot / draggedStack
 * 不复位 → 幽灵槽位操作。用吞噬闩锁记录被吞的 button，三方法一起按闩锁 cancel。
 */
@Mixin(GuiContainer.class)
public abstract class GuiContainerMixin implements GuiOffsetAccess {
    @Shadow protected int guiLeft;
    @Shadow protected int guiTop;
    @Shadow protected int xSize;
    @Shadow public Container inventorySlots;

    /** 3 参重载。4 参含 MITE 合成专用逻辑（强转 SlotCrafting 并改 crafting_result_shown_but_prevented）。 */
    @Shadow protected abstract void drawItemStackTooltip(ItemStack stack, int x, int y);

    @Override
    public int polymorph$guiLeft() {
        return this.guiLeft;
    }

    @Override
    public int polymorph$guiTop() {
        return this.guiTop;
    }

    @Override
    public int polymorph$guiWidth() {
        return this.xSize;
    }

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void polymorph$drawSelector(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (!(this.inventorySlots instanceof MITEContainerCrafting container)) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null) {
            return;
        }
        ClientSelectionState.get().refresh(container, mc.theWorld);
        SelectorRenderer.render(this.inventorySlots, this.guiLeft, this.guiTop, this.xSize,
                mouseX, mouseY);

        // tooltip 最后画才能盖住候选格。由本 mixin 调而非渲染器——drawItemStackTooltip
        // 是 protected，mixin 在 GuiContainer 内天然可达。
        ItemStack hovered = SelectorRenderer.hoveredStack(this.inventorySlots, this.guiLeft,
                this.guiTop, this.xSize, mouseX, mouseY);
        if (hovered != null) {
            this.drawItemStackTooltip(hovered, mouseX, mouseY);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void polymorph$onMouseClicked(int mouseX, int mouseY, int button, CallbackInfo ci) {
        if (!(this.inventorySlots instanceof MITEContainerCrafting)) {
            return;
        }
        ClientSelectionState state = ClientSelectionState.get();
        int hit = SelectorGeometry.hitTest(this.guiLeft, this.guiTop, this.xSize,
                this.inventorySlots, mouseX, mouseY);

        if (hit == SelectorGeometry.HIT_TOGGLE) {
            state.toggleExpanded();
        } else if (hit == SelectorGeometry.HIT_ARROW_BACK) {
            state.scrollBy(-1);
        } else if (hit == SelectorGeometry.HIT_ARROW_FORWARD) {
            state.scrollBy(1);
        } else if (hit >= 0) {
            polymorph$select(state, hit);
            state.collapse();
        } else if (state.expanded() && state.hasConflict()) {
            // 展开时点击面板外 → 收起并吞掉该次点击（对齐源 mod）。
            state.collapse();
        } else {
            return;
        }
        state.swallow(button);
        ci.cancel();
    }

    @Inject(method = "mouseMovedOrUp", at = @At("HEAD"), cancellable = true)
    private void polymorph$onMouseMovedOrUp(int mouseX, int mouseY, int button, CallbackInfo ci) {
        ClientSelectionState state = ClientSelectionState.get();
        if (state.swallowedButton() == button) {
            state.releaseSwallow();
            ci.cancel();
        }
    }

    @Inject(method = "mouseClickMove", at = @At("HEAD"), cancellable = true)
    private void polymorph$onMouseClickMove(int mouseX, int mouseY, int button, long heldTime,
                                            CallbackInfo ci) {
        if (ClientSelectionState.get().swallowedButton() == button) {
            ci.cancel();
        }
    }

    /**
     * 状态复位放 initGui TAIL 是**承重的**，不能只靠 onGuiClosed：EMI 在 onGuiClosed HEAD
     * 用 cancellable 注入，玩家打开 EMI 配方屏时会 cancel 掉它以保持容器存活，复位便不
     * 执行，闩锁将带着「已吞」状态残留回原界面，后续点击被静默吞掉。initGui 每次界面
     * 重建必调，且 EMI 在此处的注入不 cancel。见 08-emi-integration.md §1 事实 4。
     */
    @Inject(method = "initGui", at = @At("TAIL"))
    private void polymorph$resetOnInit(CallbackInfo ci) {
        ClientSelectionState.get().resetForNewScreen();
    }

    /** 辅助清理，不承担正确性（可能被 EMI cancel，理由见 initGui 注释）。 */
    @Inject(method = "onGuiClosed", at = @At("TAIL"))
    private void polymorph$resetOnClose(CallbackInfo ci) {
        ClientSelectionState.get().resetForNewScreen();
    }

    /** 乐观更新：先本地应用再发包，视觉反馈不等一个 RTT。拒绝时由确认包的 -1 哨兵回滚。 */
    private static void polymorph$select(ClientSelectionState state, int ordinal) {
        if (ordinal >= state.candidates().size()) {
            return;
        }
        RecipeCandidate candidate = state.candidates().get(ordinal);
        ItemStack output = candidate.recipe().getRecipeOutput();
        if (output == null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null
                || !(mc.thePlayer.openContainer instanceof MITEContainerCrafting container)) {
            return;
        }
        state.applyOptimistic(ordinal);
        // 本地立即刷新结果槽，与服务端 redirect 的动作对齐（置 null 才能绕过
        // haveEquivalentItemStacks 的静默跳过）。
        ((CraftingContainerAccess) container).polymorph$forceRefresh();
        container.onCraftMatrixChanged(container.craft_matrix);
        PolymorphPackets.sendSelect(container.windowId, candidate.globalIndex(), output.itemID,
                output.getItemSubtype(), output.stackSize);
    }
}
