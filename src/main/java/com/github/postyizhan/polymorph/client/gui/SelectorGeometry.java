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
    public static final int CELL = 18;
    public static final int BUTTON_SIZE = 12;
    /** 按钮与结果槽的水平间距。 */
    public static final int BUTTON_GAP = 4;
    /** 候选栏与结果槽的垂直间距。 */
    public static final int PANEL_GAP = 2;
    public static final int PANEL_PADDING = 2;
    public static final int ARROW_WIDTH = 8;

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

    public static int buttonX(int guiLeft, SlotCrafting slot) {
        return guiLeft + slot.xDisplayPosition + CELL + BUTTON_GAP;
    }

    public static int buttonY(int guiTop, SlotCrafting slot) {
        return guiTop + slot.yDisplayPosition + (CELL - BUTTON_SIZE) / 2;
    }

    /** 可视项数 = min(候选数, 每页上限)。 */
    public static int visibleCount(int candidateCount) {
        return Math.min(candidateCount, ClientSelectionState.PER_PAGE);
    }

    public static int panelWidth(int candidateCount) {
        return visibleCount(candidateCount) * CELL + PANEL_PADDING * 2 + ARROW_WIDTH * 2;
    }

    public static int panelHeight() {
        return CELL + PANEL_PADDING * 2;
    }

    /** 候选栏左上角 X。以结果槽为锚点居中，使控件尽量落在 GUI 内。 */
    public static int panelX(int guiLeft, SlotCrafting slot, int candidateCount) {
        return guiLeft + slot.xDisplayPosition + CELL / 2 - panelWidth(candidateCount) / 2;
    }

    /** 候选栏左上角 Y。画在结果槽下方，避开 IER 的 debuff 面板与 professions tooltip。 */
    public static int panelY(int guiTop, SlotCrafting slot) {
        return guiTop + slot.yDisplayPosition + CELL + PANEL_GAP;
    }

    /** 第 i 个可视格（i 为页内序号 0..visibleCount-1）的左上角 X。 */
    public static int cellX(int panelX, int i) {
        return panelX + PANEL_PADDING + ARROW_WIDTH + i * CELL;
    }

    public static int cellY(int panelY) {
        return panelY + PANEL_PADDING;
    }

    public static boolean inRect(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** 面板未展开时恒 false。滚轮守卫用（源 mod 不要求悬停，本移植要求，因 EMI 共存）。 */
    public static boolean isMouseOverPanel(int guiLeft, int guiTop, Container container,
                                           int mouseX, int mouseY) {
        ClientSelectionState state = ClientSelectionState.get();
        if (!state.expanded() || !state.hasConflict()) {
            return false;
        }
        SlotCrafting slot = findResultSlot(container);
        if (slot == null) {
            return false;
        }
        int count = state.candidates().size();
        return inRect(mouseX, mouseY, panelX(guiLeft, slot, count), panelY(guiTop, slot),
                panelWidth(count), panelHeight());
    }

    /**
     * 命中测试。返回 {@link #HIT_NONE} / {@link #HIT_TOGGLE} / {@link #HIT_ARROW_BACK} /
     * {@link #HIT_ARROW_FORWARD}，或 >= 0 的候选 ordinal。
     */
    public static int hitTest(int guiLeft, int guiTop, Container container, int mouseX, int mouseY) {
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
        int px = panelX(guiLeft, slot, count);
        int cy = cellY(panelY(guiTop, slot));

        if (state.canScrollBack() && inRect(mouseX, mouseY, px + PANEL_PADDING, cy,
                ARROW_WIDTH, CELL)) {
            return HIT_ARROW_BACK;
        }
        int visible = visibleCount(count);
        if (state.canScrollForward() && inRect(mouseX, mouseY, cellX(px, visible), cy,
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
