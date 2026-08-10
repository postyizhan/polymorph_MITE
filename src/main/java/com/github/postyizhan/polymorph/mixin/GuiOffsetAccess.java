package com.github.postyizhan.polymorph.mixin;

/**
 * 把 {@code GuiContainer} 的 guiLeft / guiTop 暴露给 {@code GuiScreenMixin}。
 *
 * <p>两者是 protected int，而 GuiScreenMixin 的目标 {@code GuiScreen} 是 GuiContainer 的
 * **父类**，够不着子类的 protected 成员。用 accessor 接口而非扩 accesswidener，与既有
 * {@code CraftingContainerAccess} 同一套路：AW 是全局放开，接口只在本 mod 内可见。
 */
public interface GuiOffsetAccess {
    int polymorph$guiLeft();

    int polymorph$guiTop();

    /** {@code GuiContainer.xSize}。候选面板须夹进它，否则会撞 EMI 侧边栏（HANDOFF.md §10.4）。 */
    int polymorph$guiWidth();
}
