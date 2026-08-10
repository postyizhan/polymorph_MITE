package com.github.postyizhan.polymorph.client.gui;

import com.github.postyizhan.polymorph.core.ClientSelectionState;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import net.minecraft.Container;
import net.minecraft.FontRenderer;
import net.minecraft.Gui;
import net.minecraft.GuiContainer;
import net.minecraft.ItemStack;
import net.minecraft.Minecraft;
import net.minecraft.RenderHelper;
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
    private static final int COLOR_PANEL_BG = 0xD0100010;
    private static final int COLOR_BORDER = 0xFF5A5A6E;
    private static final int COLOR_SELECTED = 0xFF3FBF5F;
    private static final int COLOR_HOVER = 0x80FFFFFF;
    private static final int COLOR_BUTTON_BG = 0xD0202030;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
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

    /** 1px 边框。1.6.4 无描边 API，用四条细矩形拼。 */
    private static void border(int x, int y, int w, int h, int argb) {
        rect(x, y, w, 1, argb);
        rect(x, y + h - 1, w, 1, argb);
        rect(x, y, 1, h, argb);
        rect(x + w - 1, y, 1, h, argb);
    }

    private static void drawToggleButton(int guiLeft, int guiTop, SlotCrafting slot,
                                         ClientSelectionState state, int mouseX, int mouseY) {
        int x = SelectorGeometry.buttonX(guiLeft, slot);
        int y = SelectorGeometry.buttonY(guiTop, slot);
        int size = SelectorGeometry.BUTTON_SIZE;

        rect(x, y, size, size, COLOR_BUTTON_BG);
        border(x, y, size, size, state.expanded() ? COLOR_SELECTED : COLOR_BORDER);
        if (SelectorGeometry.inRect(mouseX, mouseY, x, y, size, size)) {
            rect(x + 1, y + 1, size - 2, size - 2, COLOR_HOVER);
        }
        // 只用 ASCII：dev 资源缓存缺整个 font/ 目录，FontRenderer.unicodeFlag 在 en_US 下恒
        // 为 false，CJK codepoint 会撞进长度 256 的 charWidth 数组抛 AIOOBE。
        String label = state.expanded() ? "-" : "+";
        FontRenderer fr = font();
        fr.drawStringWithShadow(label, x + (size - fr.getStringWidth(label)) / 2,
                y + (size - 8) / 2, COLOR_TEXT);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawPanel(int guiLeft, int guiTop, int guiWidth, SlotCrafting slot,
                                  ClientSelectionState state, int mouseX, int mouseY) {
        List<RecipeCandidate> candidates = state.candidates();
        int count = candidates.size();
        int px = SelectorGeometry.panelX(guiLeft, slot, count, guiWidth);
        int py = SelectorGeometry.panelY(guiTop, slot);
        int pw = SelectorGeometry.panelWidth(count, guiWidth);

        rect(px, py, pw, SelectorGeometry.panelHeight(), COLOR_PANEL_BG);
        border(px, py, pw, SelectorGeometry.panelHeight(), COLOR_BORDER);

        int cy = SelectorGeometry.cellY(py);
        int visible = SelectorGeometry.visibleCount(count, guiWidth);
        // 分页而非 glScissor 滚动：只画当前页天然不出界，整条裁剪复杂度可省。
        for (int i = 0; i < visible; i++) {
            int ordinal = state.pageOffset() + i;
            if (ordinal >= count) {
                break;
            }
            int cx = SelectorGeometry.cellX(px, i);
            if (ordinal == state.selectedOrdinal()) {
                border(cx, cy, SelectorGeometry.CELL, SelectorGeometry.CELL, COLOR_SELECTED);
            }
            if (SelectorGeometry.inRect(mouseX, mouseY, cx, cy,
                    SelectorGeometry.CELL, SelectorGeometry.CELL)) {
                rect(cx + 1, cy + 1, SelectorGeometry.CELL - 2, SelectorGeometry.CELL - 2,
                        COLOR_HOVER);
            }
            drawStack(candidates.get(ordinal).result().item_stack, cx + 1, cy + 1);
        }
        drawArrows(state, px, cy, visible);
    }

    private static void drawArrows(ClientSelectionState state, int px, int cy, int visible) {
        int textY = cy + (SelectorGeometry.CELL - 8) / 2;
        FontRenderer fr = font();
        if (state.canScrollBack()) {
            fr.drawStringWithShadow("<", px + SelectorGeometry.PANEL_PADDING + 1, textY,
                    COLOR_TEXT);
        }
        if (state.canScrollForward()) {
            fr.drawStringWithShadow(">", SelectorGeometry.cellX(px, visible) + 1, textY,
                    COLOR_TEXT);
        }
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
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

    /**
     * 用 public 的 Minecraft.fontRenderer，不用 GuiScreen.fontRenderer —— 后者是
     * GuiContainer 的继承成员，从静态类经 GuiContainer 引用会撞编译期访问问题
     * （accesswidener 不作用于编译 classpath 的继承成员解析）。
     */
    private static FontRenderer font() {
        return Minecraft.getMinecraft().fontRenderer;
    }
}
