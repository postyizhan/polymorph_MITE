package com.github.postyizhan.polymorph.client.gui;

/**
 * 由 {@code GuiContainerMixin} 实现的鸭子接口，把 {@code GuiContainer} 的 protected
 * 布局字段暴露给 {@code GuiScreenMixin}——后者的目标是 {@code GuiContainer} 的父类
 * {@code GuiScreen}，够不着子类的 protected 成员。用接口而非扩 accesswidener。
 *
 * <p>本接口必须留在 mixin 包之外：mixin 包内的类只能由 mixin 处理器加载，被直接
 * 引用时会抛 {@code IllegalClassLoadError}。
 */
public interface GuiOffsetAccess {
    int polymorph$guiLeft();

    int polymorph$guiTop();

    /** {@code GuiContainer.xSize}。候选面板须夹进它，否则会撞 EMI 侧边栏（HANDOFF.md §10.4）。 */
    int polymorph$guiWidth();
}
