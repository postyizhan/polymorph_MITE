package com.github.postyizhan.polymorph.client.gui;

import com.github.postyizhan.polymorph.core.ClientSelectionState;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import net.minecraft.Container;
import net.minecraft.Gui;
import net.minecraft.GuiContainer;
import net.minecraft.ItemStack;
import net.minecraft.Minecraft;
import net.minecraft.RenderHelper;
import net.minecraft.ResourceLocation;
import net.minecraft.SlotCrafting;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.util.List;

/**
 * 选择器控件的绘制。**普通静态类，不是 mixin** —— 把 this 强转成另一个 mixin 类型编译期
 * 即失败，用 (Object) 骗过编译器则运行时必 ClassCastException（mixin 类应用后不作为独立
 * 运行时类型存在）。mixin 只做转发。
 *
 * <p>tooltip **不在本类画**：{@code drawItemStackTooltip} 是 GuiContainer 的 protected 方法，
 * 由 mixin 自己调用（mixin 在 GuiContainer 内，protected 天然可达）。本类的
 * {@link #hoveredStack} 只负责告诉 mixin 该给哪个 stack 画 tooltip。
 */
public final class SelectorRenderer {
    /** 箭头底色，对齐上游 {@code SelectionWidget.ARROW_BG}。 */
    private static final int COLOR_ARROW_BG = 0xCC000000;
    /** 箭头可用 / 不可用时的三角颜色，对齐上游 {@code ARROW_FG_ON} / {@code ARROW_FG_OFF}。 */
    private static final int COLOR_ARROW_ON = 0xFFFFFFFF;
    private static final int COLOR_ARROW_OFF = 0x66FFFFFF;
    /** 物品在格内的偏移，对齐上游 {@code OutputWidget} 的 {@code k = 4}。 */
    private static final int ITEM_INSET = 4;
    /** 画 ItemStack 时临时抬高，画完复位。 */
    private static final float ITEM_Z = 200.0F;

    private SelectorRenderer() {
    }

    /**
     * 在 {@code drawScreen} TAIL 调用。候选数 <= 1 时完全不绘制（含按钮），对齐源 mod。
     *
     * <p>{@code guiLeft} / {@code guiTop} 由 mixin 用 {@code @Shadow} 读出后传入
     * （两者是 protected int，不在 accesswidener 内，静态类访问不到）。
     */
    public static void render(Container container, int guiLeft, int guiTop, int guiWidth,
                              int mouseX, int mouseY) {
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.hasConflict()) {
            return;
        }
        SlotCrafting slot = SelectorGeometry.findResultSlot(container);
        if (slot == null) {
            return;
        }
        // 回填实际可视格数，让翻页箭头与绘制用同一个上限。
        state.setVisibleSlots(SelectorGeometry.visibleCount(state.candidates().size(), guiWidth));

        enterGuiState();
        try {
            drawToggleButton(guiLeft, guiTop, slot, state, mouseX, mouseY);
            if (state.expanded()) {
                drawPanel(guiLeft, guiTop, guiWidth, slot, state, mouseX, mouseY);
            }
        } finally {
            // finally 是承重的：中途抛异常若不复原状态，InventoryEffectRenderer 等子类在
            // super 返回后继续画时会拿到错误的 GL 状态，整个 GUI 花屏。
            exitGuiState();
        }
    }

    /** 悬停在某候选格上时返回其 ItemStack，否则 null。供 mixin 画 tooltip。 */
    public static ItemStack hoveredStack(Container container, int guiLeft, int guiTop, int guiWidth,
                                         int mouseX, int mouseY) {
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.expanded() || !state.hasConflict()) {
            return null;
        }
        int hit = SelectorGeometry.hitTest(guiLeft, guiTop, guiWidth, container, mouseX, mouseY);
        if (hit < 0 || hit >= state.candidates().size()) {
            return null;
        }
        return state.candidates().get(hit).result().item_stack;
    }

    /**
     * drawScreen TAIL 的 GL 契约状态：矩阵已 glPopMatrix 回绝对屏幕坐标，GL_LIGHTING /
     * GL_DEPTH_TEST / GL_RESCALE_NORMAL 全开，standard item lighting 开，
     * **glColor4f 与绑定贴图处于未定义状态**。
     */
    private static void enterGuiState() {
        // 必需：Gui.drawRect 是 public static，顶点 z 恒为 0；GUI 背景与槽位已在 z=0 写过深度，
        // depth func 为 GL_LESS → 不关深度测试，新画的 z=0 几何体测试失败，控件完全不可见。
        // 这就是原版每次画平面元素前都先 glDisable(2929) 的原因。
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
        GL11.glDisable(GL11.GL_LIGHTING);
        RenderHelper.disableStandardItemLighting();
        // 清残留颜色，否则文字与图标串色（TAIL 时颜色未定义）。
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 精确复现 TAIL 契约状态 —— 子类在 super 返回后还要画，它们假设的就是这套。 */
    private static void exitGuiState() {
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        RenderHelper.enableStandardItemLighting();
    }

    /** drawRect 退出时留下 BLEND 关、TEXTURE_2D 开、绑定上一张贴图 → 每次调用后重设颜色。 */
    private static void rect(int x, int y, int w, int h, int argb) {
        Gui.drawRect(x, y, x + w, y + h, argb);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * 箭头：满高的半透明底 + 9 个 1px 点拼出的三角。逐点画而非用字形，与上游
     * {@code SelectionWidget.drawArrow} 逐像素一致 —— 换成 "&lt;" / "&gt;" 字形在
     * GUI scale 下与 25px 格子的比例会明显偏小。
     *
     * @param enabled false 时不隐藏，只把三角调暗（上游语义：占位仍在，提示已到端）
     */
    private static void arrow(int x, int y, boolean rightFacing, boolean enabled) {
        rect(x, y, SelectorGeometry.ARROW_WIDTH, SelectorGeometry.CELL, COLOR_ARROW_BG);
        int fg = enabled ? COLOR_ARROW_ON : COLOR_ARROW_OFF;
        int cy = y + SelectorGeometry.CELL / 2;
        int[] dy = {-4, -3, -2, -1, 0, 1, 2, 3, 4};
        int[] tips = rightFacing
                ? new int[]{0, 1, 2, 3, 4, 3, 2, 1, 0}
                : new int[]{4, 3, 2, 1, 0, 1, 2, 3, 4};
        for (int i = 0; i < dy.length; i++) {
            rect(x + tips[i], cy + dy[i], 1, 1, fg);
        }
    }

    private static void drawToggleButton(int guiLeft, int guiTop, SlotCrafting slot,
                                         ClientSelectionState state, int mouseX, int mouseY) {
        int x = SelectorGeometry.buttonX(guiLeft, slot);
        int y = SelectorGeometry.buttonY(guiTop, slot);
        int size = SelectorGeometry.BUTTON_SIZE;

        // 上游按钮贴图自带图标，不叠文字标签。展开态不换图（上游亦无展开态贴图），
        // 展开与否由候选栏是否出现来体现。
        boolean hover = SelectorGeometry.inRect(mouseX, mouseY, x, y, size, size)
                || state.expanded();
        SelectorSprites.blit(hover ? SelectorSprites.SELECTOR_HOVER : SelectorSprites.SELECTOR,
                x, y, size, size);
    }

    private static void drawPanel(int guiLeft, int guiTop, int guiWidth, SlotCrafting slot,
                                  ClientSelectionState state, int mouseX, int mouseY) {
        List<RecipeCandidate> candidates = state.candidates();
        int count = candidates.size();
        int px = SelectorGeometry.panelX(guiLeft, slot, count, guiWidth);
        int py = SelectorGeometry.panelY(guiTop, slot);

        // 无面板背景：上游的格子贴图自带斜面边框，紧贴平铺即成工具条。多画一层底
        // 反而会在半透明格角处透出杂色。整条宽度只有命中判定要用，绘制一路靠 px 递推。
        int cy = SelectorGeometry.cellY(py);
        int visible = SelectorGeometry.visibleCount(count, guiWidth);
        // 分页而非 glScissor 滚动：只画当前页天然不出界，整条裁剪复杂度可省。
        for (int i = 0; i < visible; i++) {
            int ordinal = state.pageOffset() + i;
            if (ordinal >= count) {
                break;
            }
            int cx = SelectorGeometry.cellX(px, i);
            // 四态贴图，与上游 OutputWidget 一致：选中/未选中 × 悬停/常态。
            boolean selected = ordinal == state.selectedOrdinal();
            boolean hover = SelectorGeometry.inRect(mouseX, mouseY, cx, cy,
                    SelectorGeometry.CELL, SelectorGeometry.CELL);
            SelectorSprites.blit(cellSprite(selected, hover), cx, cy,
                    SelectorGeometry.CELL, SelectorGeometry.CELL);
            drawStack(candidates.get(ordinal).result().item_stack,
                    cx + ITEM_INSET, cy + ITEM_INSET);
        }
        drawArrows(state, px, cy, visible);
    }

    /** 选中 × 悬停 的四态贴图查表，对齐上游 {@code OutputWidget.renderWidget}。 */
    private static ResourceLocation cellSprite(boolean selected, boolean hover) {
        if (selected) {
            return hover ? SelectorSprites.CURRENT_HOVER : SelectorSprites.CURRENT;
        }
        return hover ? SelectorSprites.OUTPUT_HOVER : SelectorSprites.OUTPUT;
    }

    /**
     * 两侧箭头。**只要能滚就两个都画**，到端的那侧只变暗不隐藏 —— 上游语义如此，且这样
     * 面板宽度恒定，不会因翻到端而整条左右跳动（宽度由 {@code PANEL_CHROME} 固定含两个箭头位）。
     */
    private static void drawArrows(ClientSelectionState state, int px, int cy, int visible) {
        if (!state.canScrollBack() && !state.canScrollForward()) {
            return;
        }
        arrow(SelectorGeometry.arrowBackX(px), cy, false, state.canScrollBack());
        arrow(SelectorGeometry.arrowForwardX(px, visible), cy, true, state.canScrollForward());
    }

    private static void drawStack(ItemStack stack, int x, int y) {
        if (stack == null) {
            return;
        }
        // GUI 专用光照，不是 enableStandardItemLighting。
        RenderHelper.enableGUIStandardItemLighting();
        float saved = GuiContainer.itemRenderer.zLevel;
        GuiContainer.itemRenderer.zLevel = ITEM_Z;
        Minecraft mc = Minecraft.getMinecraft();
        GuiContainer.itemRenderer.renderItemAndEffectIntoGUI(mc.fontRenderer,
                mc.getTextureManager(), stack, x, y);
        GuiContainer.itemRenderer.renderItemOverlayIntoGUI(mc.fontRenderer,
                mc.getTextureManager(), stack, x, y);
        GuiContainer.itemRenderer.zLevel = saved;
        RenderHelper.disableStandardItemLighting();
        GL11.glDisable(GL11.GL_LIGHTING);
        // 必须重新关掉：renderItemAndEffectIntoGUI 内部有两处 glEnable(GL_DEPTH_TEST)
        // 而无对应 disable（3D 方块模型需要深度）。不关的话，第一个图标之后深度测试就一直
        // 开着，后续格子的背景与图标层级由深度缓冲决定而非绘制顺序，行为不可预测。
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
