package com.github.postyizhan.polymorph.client.gui;

import com.github.postyizhan.polymorph.core.ClientSelectionState;
import net.minecraft.Container;
import net.minecraft.SlotCrafting;

/**
 * 选择器控件的几何计算与命中测试。绘制与命中共用本类，避免两处各算一遍导致坐标漂移。
 *
 * <p>结果槽坐标**运行期从 Slot 读**，不用硬编码表：{@code Slot.xDisplayPosition} /
 * {@code yDisplayPosition} 与 {@code Container.inventorySlots} 均为 public（已 javap 复验）。
 * 一套代码覆盖工作台 3x3 与背包 2x2，且第三方 mod 改布局时不失效。
 * 预期值仅作断言参考：ContainerWorkbench = 124,35；ContainerPlayer = 144,36。
 */
public final class SelectorGeometry {
    /** 原版槽位间距。锚点计算用它（结果槽自身恒 18px），与候选格尺寸无关。 */
    public static final int SLOT = 18;
    /**
     * 候选格边长 = 贴图原始边长。上游 {@code SelectionWidget.BUTTON_SIZE} 亦为 25。
     * 不可改小：贴图是 1px 斜面的原版风格按钮，非整数缩放会把斜面糊成脏边。
     */
    public static final int CELL = SelectorSprites.CELL_PX;
    /** 展开/收起按钮边长 = 贴图原始边长。 */
    public static final int BUTTON_SIZE = SelectorSprites.SELECTOR_PX;
    /** 按钮与结果槽的水平间距。 */
    public static final int BUTTON_GAP = 4;
    /** 候选栏与结果槽的垂直间距。 */
    public static final int PANEL_GAP = 2;
    /** 箭头宽度与格间隙，对齐上游 {@code ARROW_WIDTH} / {@code ARROW_GAP}。 */
    public static final int ARROW_WIDTH = 5;
    public static final int ARROW_GAP = 1;

    /** hitTest 返回值：未命中。 */
    public static final int HIT_NONE = -1;
    /** hitTest 返回值：命中展开/收起按钮。 */
    public static final int HIT_TOGGLE = -2;
    /** hitTest 返回值：命中「上一项」箭头。 */
    public static final int HIT_ARROW_BACK = -3;
    /** hitTest 返回值：命中「下一项」箭头。返回值 >= 0 时即为候选 ordinal（已含 pageOffset）。 */
    public static final int HIT_ARROW_FORWARD = -4;

    private SelectorGeometry() {
    }

    /** 找不到结果槽返回 null —— 该容器不支持选择器，调用方须判空。 */
    public static SlotCrafting findResultSlot(Container container) {
        for (Object raw : container.inventorySlots) {
            if (raw instanceof SlotCrafting slot) {
                return slot;
            }
        }
        return null;
    }

    /**
     * 按钮锚在结果槽右侧。用 {@link #SLOT} 而非 {@link #CELL} —— 锚点跟的是结果槽（18px），
     * 候选格变宽不该把按钮推走。
     */
    public static int buttonX(int guiLeft, SlotCrafting slot) {
        return guiLeft + slot.xDisplayPosition + SLOT + BUTTON_GAP;
    }

    public static int buttonY(int guiTop, SlotCrafting slot) {
        return guiTop + slot.yDisplayPosition + (SLOT - BUTTON_SIZE) / 2;
    }

    /** 面板除格子外的固定开销：两侧各一个箭头加一道间隙（上游同构）。 */
    private static final int PANEL_CHROME = (ARROW_WIDTH + ARROW_GAP) * 2;

    /**
     * 可视项数 = min(候选数, 每页上限, **GUI 宽度容得下的格数**)。
     *
     * <p>第三个约束是承重的：上游固定 9 格算出的面板宽 = 9*25 + 12 = 237，而
     * {@code GuiContainer.xSize} 只有 176 —— 面板比 GUI 本身还宽，必然伸出右边界，
     * 而 EMI 侧边栏就在那里、且在本 mod 的 drawScreen TAIL **之后**绘制，于是候选图标
     * 被 EMI 的物品图标压住一半。这是绘制顺序问题，关深度、调 zLevel 一概无效。
     * 见 HANDOFF.md §10.4。
     *
     * @param guiWidth {@code GuiContainer.xSize}；传 0 表示未知，退回不限宽的旧行为
     */
    public static int visibleCount(int candidateCount, int guiWidth) {
        int byPage = Math.min(candidateCount, ClientSelectionState.PER_PAGE);
        if (guiWidth <= 0) {
            return byPage;
        }
        int byWidth = Math.max(1, (guiWidth - PANEL_CHROME) / CELL);
        return Math.min(byPage, byWidth);
    }

    public static int panelWidth(int candidateCount, int guiWidth) {
        return visibleCount(candidateCount, guiWidth) * CELL + PANEL_CHROME;
    }

    /** 面板高 = 一格。上游没有面板背景，格子自带斜面边框，无需额外内衬。 */
    public static int panelHeight() {
        return CELL;
    }

    /**
     * 候选栏左上角 X：以结果槽为锚点居中，再**夹进 GUI 横向边界**。
     *
     * <p>夹取不是美观问题：伸出右边界会撞上 EMI 侧边栏（它在本 mod 之后绘制），
     * 见 {@link #visibleCount} 与 HANDOFF.md §10.4。
     */
    public static int panelX(int guiLeft, SlotCrafting slot, int candidateCount, int guiWidth) {
        int width = panelWidth(candidateCount, guiWidth);
        int centered = guiLeft + slot.xDisplayPosition + SLOT / 2 - width / 2;
        if (guiWidth <= 0) {
            return centered;
        }
        int max = guiLeft + guiWidth - width;
        return Math.max(guiLeft, Math.min(centered, max));
    }

    /** 候选栏左上角 Y。画在结果槽下方，避开 IER 的 debuff 面板与 professions tooltip。 */
    public static int panelY(int guiTop, SlotCrafting slot) {
        return guiTop + slot.yDisplayPosition + SLOT + PANEL_GAP;
    }

    /** 第 i 个可视格（i 为页内序号 0..visibleCount-1）的左上角 X。格子紧贴平铺，无间隙。 */
    public static int cellX(int panelX, int i) {
        return panelX + ARROW_WIDTH + ARROW_GAP + i * CELL;
    }

    /** 面板无内衬，格顶即面板顶。保留此函数是为了让绘制与命中共用同一处定义。 */
    public static int cellY(int panelY) {
        return panelY;
    }

    /** 左箭头左上角 X：贴面板左边缘。 */
    public static int arrowBackX(int panelX) {
        return panelX;
    }

    /** 右箭头左上角 X：末格右侧隔一道 {@link #ARROW_GAP}。 */
    public static int arrowForwardX(int panelX, int visible) {
        return cellX(panelX, visible) + ARROW_GAP;
    }

    public static boolean inRect(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** 面板未展开时恒 false。滚轮守卫用（源 mod 不要求悬停，本移植要求，因 EMI 共存）。 */
    public static boolean isMouseOverPanel(int guiLeft, int guiTop, int guiWidth,
                                           Container container, int mouseX, int mouseY) {
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.expanded() || !state.hasConflict()) {
            return false;
        }
        SlotCrafting slot = findResultSlot(container);
        if (slot == null) {
            return false;
        }
        int count = state.candidates().size();
        return inRect(mouseX, mouseY, panelX(guiLeft, slot, count, guiWidth),
                panelY(guiTop, slot), panelWidth(count, guiWidth), panelHeight());
    }

    /**
     * 命中测试。返回 {@link #HIT_NONE} / {@link #HIT_TOGGLE} / {@link #HIT_ARROW_BACK} /
     * {@link #HIT_ARROW_FORWARD}，或 >= 0 的候选 ordinal。
     */
    public static int hitTest(int guiLeft, int guiTop, int guiWidth, Container container,
                              int mouseX, int mouseY) {
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.hasConflict()) {
            return HIT_NONE;
        }
        SlotCrafting slot = findResultSlot(container);
        if (slot == null) {
            return HIT_NONE;
        }
        if (inRect(mouseX, mouseY, buttonX(guiLeft, slot), buttonY(guiTop, slot),
                BUTTON_SIZE, BUTTON_SIZE)) {
            return HIT_TOGGLE;
        }
        if (!state.expanded()) {
            return HIT_NONE;
        }

        int count = state.candidates().size();
        int px = panelX(guiLeft, slot, count, guiWidth);
        int cy = cellY(panelY(guiTop, slot));

        if (state.canScrollBack() && inRect(mouseX, mouseY, arrowBackX(px), cy,
                ARROW_WIDTH, CELL)) {
            return HIT_ARROW_BACK;
        }
        int visible = visibleCount(count, guiWidth);
        if (state.canScrollForward() && inRect(mouseX, mouseY, arrowForwardX(px, visible), cy,
                ARROW_WIDTH, CELL)) {
            return HIT_ARROW_FORWARD;
        }
        for (int i = 0; i < visible; i++) {
            if (inRect(mouseX, mouseY, cellX(px, i), cy, CELL, CELL)) {
                return state.pageOffset() + i;
            }
        }
        return HIT_NONE;
    }
}
