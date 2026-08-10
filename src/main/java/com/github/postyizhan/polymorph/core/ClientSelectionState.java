package com.github.postyizhan.polymorph.core;

import net.minecraft.MITEContainerCrafting;
import net.minecraft.World;

import java.util.List;

/**
 * 客户端选择器的全部可变状态：候选集、选中项、展开态、当前页、点击吞噬闩锁。
 *
 * <p>**只允许被 PolymorphClient 与 client mixin 引用**（侧别隔离，见 task-phase-c.md §2.6）。
 * 共通类需要影响本类时走 {@link ClientSelectionBridge}。
 *
 * <p>状态复位以 {@link #resetForNewScreen()} 为准，由 mixin 在 {@code initGui} TAIL 调用。
 * **不能只依赖 onGuiClosed**——EMI 在 onGuiClosed HEAD 用 cancellable 注入，玩家打开 EMI
 * 配方屏时会 cancel 掉它以保持容器存活，复位便不执行，闩锁将带着「已吞」状态残留回原
 * 界面，导致后续点击被静默吞掉。详见 08-emi-integration.md §1 事实 4。
 */
public final class ClientSelectionState implements ClientSelectionBridge {
    /** 每页候选数，对齐源 mod SelectionWidget。分页而非 glScissor 滚动，见 PLAN.md §2.3d 第 5 点。 */
    public static final int PER_PAGE = 9;

    private static final ClientSelectionState INSTANCE = new ClientSelectionState();

    private List<RecipeCandidate> candidates = List.of();
    private int selectedOrdinal = -1;
    private boolean expanded;
    private int pageOffset;
    /** 被吞掉的鼠标 button，-1 为未吞。三方法（mouseClicked/mouseMovedOrUp/mouseClickMove）共用。 */
    private int swallowedButton = -1;
    /** 渲染侧按 GUI 宽度回填的实际可视格数，&lt;= 0 表示未回填。见 {@link #visibleSlots()}。 */
    private int visibleSlots;

    private ClientSelectionState() {
    }

    public static ClientSelectionState get() {
        return INSTANCE;
    }

    /**
     * 由 GuiContainerMixin 在 drawScreen TAIL 调用，从活矩阵重新枚举。
     *
     * <p>SelectionStore 在 isRemote 分支走静态 clientSelection 字段、不解引用 player，
     * 故传 null 安全。
     */
    public void refresh(MITEContainerCrafting container, World world) {
        RecipeSelection selection = SelectionStore.get(null, true);
        candidates = RecipeCandidateFinder.find(container, world, selection);
        selectedOrdinal = -1;
        for (int i = 0; i < candidates.size(); i++) {
            if (RecipeCandidateFinder.matches(candidates.get(i), selection)) {
                selectedOrdinal = i;
                break;
            }
        }
        if (candidates.size() <= 1) {
            expanded = false;
        }
        clampPage();
    }

    public List<RecipeCandidate> candidates() {
        return candidates;
    }

    /** 打开按钮仅在候选数 > 1 时显示（含命中测试），对齐源 mod。 */
    public boolean hasConflict() {
        return candidates.size() > 1;
    }

    public int selectedOrdinal() {
        return selectedOrdinal;
    }

    /** 乐观更新：点击即本地置选择，不等服务端往返。拒绝时由确认包回滚。 */
    public void applyOptimistic(int ordinal) {
        if (ordinal < 0 || ordinal >= candidates.size()) {
            return;
        }
        selectedOrdinal = ordinal;
        SelectionStore.set(null, true, RecipeCandidateFinder.selectionOf(candidates.get(ordinal)));
    }

    @Override
    public void onSelectionConfirmed(boolean cleared) {
        if (cleared) {
            selectedOrdinal = -1;
        }
    }

    public boolean expanded() {
        return expanded;
    }

    public void toggleExpanded() {
        expanded = !expanded;
    }

    public void collapse() {
        expanded = false;
    }

    public int pageOffset() {
        return pageOffset;
    }

    /** delta 为 ±1，逐项移动（对齐源 mod 的左右箭头语义，非整页翻）。 */
    public void scrollBy(int delta) {
        pageOffset += delta;
        clampPage();
    }

    public boolean canScrollBack() {
        return pageOffset > 0;
    }

    public boolean canScrollForward() {
        return pageOffset + visibleSlots() < candidates.size();
    }

    /**
     * 实际可视格数。由渲染侧按 GUI 宽度回填 —— 面板可能因 GUI 太窄而放不下 {@link #PER_PAGE}
     * 格（工作台 xSize 只有 176，9 格要 182）。
     *
     * <p>翻页夹取必须用这个值而非 PER_PAGE，否则会出现「箭头说还能翻、翻了却没变化」：
     * 箭头的可见性由本类算、格子的绘制数由渲染侧算，两者用不同上限就会分叉。
     */
    public int visibleSlots() {
        return visibleSlots > 0 ? Math.min(visibleSlots, PER_PAGE) : PER_PAGE;
    }

    /** 渲染侧每帧回填，见 {@link #visibleSlots()}。 */
    public void setVisibleSlots(int count) {
        visibleSlots = count;
        clampPage();
    }

    private void clampPage() {
        int max = Math.max(0, candidates.size() - visibleSlots());
        pageOffset = Math.max(0, Math.min(pageOffset, max));
    }

    public int swallowedButton() {
        return swallowedButton;
    }

    public void swallow(int button) {
        swallowedButton = button;
    }

    public void releaseSwallow() {
        swallowedButton = -1;
    }

    /** 由 initGui TAIL 调用（承重，理由见类注释）。onGuiClosed 亦可调，但不承担正确性。 */
    public void resetForNewScreen() {
        candidates = List.of();
        selectedOrdinal = -1;
        expanded = false;
        pageOffset = 0;
        swallowedButton = -1;
        visibleSlots = 0;
    }
}
