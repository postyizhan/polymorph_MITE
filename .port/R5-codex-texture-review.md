# R5 codex 审核：贴图替换（2026-08-10）

由 `codex exec -s read-only`（codex-cli 0.147.0）对未提交改动执行，指令稿见
`R5-codex-texture-prompt.txt`。

> **复核结论（ClaudeCode 事后验证）**：下述唯一缺陷**算术正确但前提不可达**，故未改代码。
> `guiWidth` 来自 `GuiContainerMixin` 传的 `xSize`，而整个 MITE jar 里 `xSize` 只有三处赋值
> —— `GuiContainer` 基类 176、`GuiContainerCreative` 195、`GuiBeacon` 230，全部 ≥176
> （穷举 `putfield xSize` 的所有前驱指令确认，不限字面量）。`guiWidth < 37` 在原版不可能出现。
> 残余风险仅限第三方模组自建窄 `GuiContainer` 子类，后果为绘制溢出（观感），非崩溃。
> **若日后改动 `PANEL_CHROME` 或要适配窄 GUI，此假设即失效，须回看本条。**

发现 1 个真实缺陷：

- 中等：`SelectorGeometry.java:81-87,105-113`
  
  当 `guiWidth` 小于面板最小宽度 `37`（两侧箭头各 `5+1`，至少一个 `25px` 候选格）且候选数大于 1 时，`visibleCount()` 强制返回至少 1，`panelX()` 又只能把左边界夹到 `guiLeft`，导致面板必然越过 GUI 右边界。例如 `guiWidth=30`、候选数为 2 时，面板宽度为 37，实际绘制范围为 `[guiLeft, guiLeft+37)`，超出 7px；命中区域和绘制区域也随之位于 GUI 外。若此类窄 GUI 容器输入确实可能出现，应允许可视格数为 0 或采用其他布局。

其余重点核查结果：

- `SelectorSprites.blit()` 顶点顺序与 `Gui.drawTexturedModalRect` 一致：左下→右下→右上→左上，UV 为 `(0,1)→(1,1)→(1,0)→(0,0)`，不会上下颠倒，也不会因背面剔除消失。
- `blit()` 在退出时执行 `glDisable(GL_BLEND)`；符合 `drawScreen TAIL` 契约中的 Blend 关闭要求，未发现会污染后续绘制的真实状态泄漏。
- `ResourceLocation(domain,path,false)` 不加入 `resources_to_verify`；`SimpleTexture.loadTexture()` 仍通过 `ResourceManager.getResource()` 加载，资源域 `polymorph` 也由共通入口注册，未发现缺陷。
- 候选数为 0/1 时渲染和命中路径均被 `hasConflict()` 排除；超过可见数时 `setVisibleSlots()` 会夹紧 `pageOffset`，未发现其他分页越界。
- README 与 `.port` 中关于贴图来源、尺寸、路径和构建要求的断言，与当前代码及资源核对一致。