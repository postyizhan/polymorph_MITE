package com.github.postyizhan.polymorph.mixin;

import com.github.postyizhan.polymorph.client.gui.GuiOffsetAccess;
import com.github.postyizhan.polymorph.client.gui.SelectorGeometry;
import com.github.postyizhan.polymorph.core.ClientSelectionState;
import net.minecraft.GuiContainer;
import net.minecraft.GuiScreen;
import net.minecraft.Minecraft;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 滚轮翻页。**便利项，非主交互** —— 主交互是候选栏的左右箭头点击。
 *
 * <p>注入 {@code handleMouseInput} HEAD 且**不 cancellable**：EMI 在同一位置以
 * cancellable 注入，但仅当 {@code EmiScreenManager.mouseScrolled} 返 true（指针落在 EMI
 * 面板上）才 cancel，其余放行；且 EMI 全类零 {@code Mouse.next()} 调用，滚轮事件对本方
 * 仍有效。本方亦**不得**调 {@code Mouse.next()}——那会吞掉整个事件、破坏原版分发。
 *
 * <p>原版先例：{@code GuiContainerCreative.handleMouseInput} 在 {@code super} 之后调
 * {@code Mouse.getEventDWheel()} 并正常工作，反证事件在整个方法生命周期内有效。
 */
@Mixin(GuiScreen.class)
public abstract class GuiScreenMixin {
    @Inject(method = "handleMouseInput", at = @At("HEAD"))
    private void polymorph$scrollSelector(CallbackInfo ci) {
        // instanceof 需 (Object) 中转：mixin 类不作为独立运行时类型存在，直接比较编译不过。
        if (!((Object) this instanceof GuiContainer screen)) {
            return;
        }
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.expanded() || !state.hasConflict()) {
            return;
        }
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }

        // 换算照原版 GuiScreen.handleMouseInput 的字节码：
        //   mx = getEventX() * width  / displayWidth
        //   my = height - getEventY() * height / displayHeight - 1
        // width / height / displayWidth / displayHeight 均为 public，无需 @Shadow 或 AW。
        Minecraft mc = Minecraft.getMinecraft();
        int mouseX = Mouse.getEventX() * screen.width / mc.displayWidth;
        int mouseY = screen.height - Mouse.getEventY() * screen.height / mc.displayHeight - 1;

        // 第三重守卫「指针在候选栏内」是与源 mod 的**有意差异**：源 mod 允许屏幕任意位置
        // 生效，其前提是没有第二个滚轮消费者；EMI 正是第二个，保留原行为会让翻页时灵时
        // 不灵。见 08-emi-integration.md §1 事实 3。
        GuiOffsetAccess offset = (GuiOffsetAccess) this;
        if (!SelectorGeometry.isMouseOverPanel(offset.polymorph$guiLeft(),
                offset.polymorph$guiTop(), offset.polymorph$guiWidth(), screen.inventorySlots,
                mouseX, mouseY)) {
            return;
        }
        // 源 mod 语义：scrollY > 0 增大 scrollOffset。
        state.scrollBy(wheel > 0 ? 1 : -1);
    }
}
