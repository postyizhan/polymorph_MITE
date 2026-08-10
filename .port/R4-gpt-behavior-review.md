> ⚠️ **本文证据基础可疑，沿用前须逐条复验。**
>
> 下文 javap 片段使用**分层命名空间**（`net.minecraft.client.gui.GuiButton`、`net.minecraft.client.audio.SoundManager`），与编译面的**扁平命名空间**不符 —— 这正是 `HANDOFF.md §7 坑 1` 记录的「错 jar」问题（`mite-named.jar` 是分层的，与编译面不符）。
>
> 抽验结果：`GuiButton.setClickedSound` 在扁平面下**确实存在**（`net.minecraft.GuiButton.setClickedSound(String,float,float)`、`playClickedSound(net.minecraft.SoundManager)`），故本文**结论对、命名空间引用错**。但其余条目未逐条复验，引用前请对 `.port/mitejar.txt` 的权威 jar 自行 javap。
>
> 另：第 2 条「滚轮不要求指针悬停」**已被撤销**，改为要求指针在候选栏矩形内（EMI 兼容所迫，见 `08-emi-integration.md §1 事实 3`）。

**Q1**

以下是确认被静默丢掉的用户可见行为：

1. **候选栏每页最多显示 9 项，并提供左右箭头逐项翻页**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/widgets/children/SelectionWidget.java:39-45,92-125,230-234,243-257`
   - 行为：超过 9 项时只显示连续 9 项；左右箭头分别移动一个候选，而不是把 15 项放进普通裁剪滚动区域。
   - 1.6.4 对应物：**有**。可自行绘制箭头并维护 `scrollOffset`；不依赖现代 GUI API。

2. **滚轮不要求鼠标位于候选栏上，并且滚动方向是“正值向后、负值向前”**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/widgets/children/SelectionWidget.java:172-187`
   - 行为：只要选择器展开，滚轮在屏幕任意位置都能翻页；`scrollY > 0` 会增加 `scrollOffset`。
   - 1.6.4 对应物：**有**。`GuiScreen.handleMouseInput()` 可读取当前 LWJGL 滚轮事件。

3. **选择后自动关闭面板；展开时点击面板外也关闭并吞掉该次点击**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/base/AbstractRecipesWidget.java:128-142`
   - 行为：选中候选后收起；在展开状态点击候选和打开按钮以外区域，也会收起且返回 `true`，底层容器不会收到该点击。
   - 1.6.4 对应物：**有**。`GuiContainer` 暴露对应鼠标方法：
     ```text
     protected void mouseClicked(int, int, int);
     protected void mouseClickMove(int, int, int, long);
     protected void mouseMovedOrUp(int, int, int);
     ```

4. **打开按钮仅在候选数大于 1 时显示**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/base/AbstractRecipesWidget.java:76-80,110-119`
   - 行为：0 或 1 个候选时完全隐藏打开按钮；候选列表更新时动态重算显示状态。
   - 1.6.4 对应物：**有**。自行绘制时按候选数量跳过绘制和命中测试即可。

5. **打开按钮具有原生按钮点击音效**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/widgets/children/OpenSelectionButton.java:28,34-36`
   - 行为：它继承 `ImageButton` 的标准按钮按压反馈；计划中的纯代码按钮没有说明音效。
   - 1.6.4 对应物：**有**。jar 中 `GuiButton` 原始方法表：
     ```text
     private java.lang.String clicked_sound;
     public net.minecraft.client.gui.GuiButton setClickedSound(java.lang.String, float, float);
     public void playClickedSound(net.minecraft.client.audio.SoundManager);
     ```

6. **客户端先乐观应用选择，再发送 C2S**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/widgets/PlayerRecipesWidget.java:38-46`
   - 行为：点击后立即修改客户端玩家的配方选择，然后才发包，视觉反馈不等待服务端往返；PLAN 的流程只在 S2C 确认后更新客户端。
   - 1.6.4 对应物：**有**。客户端有独立容器和本地 `CraftingManager`，可先设置待确认选择；服务端拒绝时再回滚。

7. **候选按输出排序，并折叠输出完全相同的候选**
   - 源文件：
     - `D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/base/AbstractRecipesWidget.java:110-114`
     - `D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/common/util/RecipePair.java:53-85`
   - 行为：候选进入 `TreeSet`；主要按输出物品、数量和组件排序。输出及组件完全相同时 `compareTo` 返回 0，因此 UI 只显示一个。
   - 1.6.4 对应物：**部分有**。可按 `itemID`、`stackSize`、subtype/NBT 排序和去重；但 1.6.4 配方没有 namespace，无法等价复现“同组中 mod 配方排在原版前”。

8. **自动支持具有结果容器的其他合成 GUI，并允许第三方注册自定义 widget**
   - 源文件：
     - `D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/client/PolymorphWidgetsImpl.java:64-74,78-98,100-111`
     - `D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/client/PolymorphWidgets.java:19-31`
   - 行为：除内置界面外，任意容器屏幕只要能找到结果槽就自动获得选择器；第三方还可注册专用 widget factory。PLAN 只覆盖工作台和玩家背包，没有移植或裁剪这项兼容能力。
   - 1.6.4 对应物：**有，但需约定接口**。可识别 `SlotCrafting` 或开放 widget factory；jar 中存在：
     ```text
     public class net.minecraft.inventory.SlotCrafting extends net.minecraft.inventory.Slot
     public java.util.List inventorySlots;
     public net.minecraft.inventory.Slot getSlot(int);
     ```

9. **公开配方管理 API 可让第三方把选择逻辑用于任意玩家菜单，并可传入预枚举候选**
   - 源文件：`D:/code/polymorph_MITE/polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/api/common/base/IPolymorphRecipeManager.java:32-45`
   - 行为：第三方可调用 `getPlayerRecipe(...)`，选择任意 `RecipeType`，并可传入已有候选列表；还公开方块实体配方选择入口。PLAN 只设计内部 `RecipeCandidateFinder`，未说明保留公共扩展 API。
   - 1.6.4 对应物：**玩家合成部分有**。可提供基于 `Container`、`InventoryCrafting`、`World` 和候选 `List<IRecipe>` 的兼容接口；通用 `RecipeType` 不存在，不能原样移植。
     ```text
     public net.minecraft.item.crafting.CraftingResult findMatchingRecipe(
         net.minecraft.inventory.InventoryCrafting,
         net.minecraft.world.World,
         net.minecraft.entity.player.EntityPlayer);
     public java.util.List getRecipeList();
     ```

各重点方向中确认**无遗漏**的部分：

- **键盘交互：无遗漏。** `SelectionWidget` 不实现按键处理，且 `isFocused()` 恒返回 `false`（`SelectionWidget.java:271-279`）。
- **OutputWidget 渲染内容：无遗漏。** 背景、hover 状态、选中高亮、物品图标、数量/耐久装饰和物品 tooltip 均已被阶段 C 的“按钮 + 高亮 + tooltip”及既有物品渲染要求覆盖（源 `OutputWidget.java:47-66`、`SelectionWidget.java:198-208`）。
- **PolymorphClientConfig：无遗漏。** 只有 `pinSelector` 和 `tutorialStep` 两项，分别只服务于已裁剪的固定面板和教程（`PolymorphClientConfig.java:18-24,29-50`）。
- **PolymorphClientEvents / PolymorphCommonEvents：无遗漏。** 客户端初始化、绘制、点击、滚轮和清理均已有对应阶段；公共事件中的方块实体轮询、监听者清理和集成 open-container 路径均属于已明确省掉的服务端候选同步或集成功能。
- **IRecipeContext：无遗漏。** 它只给 `RecipeManager` 临时附加方块实体上下文，实际消费者是已裁剪的方块实体/Crafter 路径（`IRecipeContext.java:5-10`、`MixinRecipeManager.java:53-81`）。

**Q2**

1. **§2.2 与 §4 / §5 阶段 B：包结构自相矛盾**
   - §2.2 要求 C2S 携带 `{windowId, recipeIndex, outItemId, outSubtype, outStackSize}`。
   - §4 的 `C2SSelectRecipe`、`S2CConfirmSelection` 注释仍只有 `{windowId, recipeIndex}`；§5 阶段 B 又引用这组未带指纹的旧定义。
   - 指纹是服务端拒绝跨端索引错位的必要字段，不能同时采用两种包契约。

2. **§3“客户端 GUI 注入点”与同节后续“决定”及 §4：绘制层级方案自相矛盾**
   - §3 注入点表要求额外注入 `InventoryEffectRenderer.drawScreen` TAIL。
   - §3 后文明确决定只用 `GuiContainer.drawScreen` 单点注入、不做双 mixin。
   - §4 目标结构仍保留 `InventoryEffectRendererMixin`，与后一个决定冲突。

3. **§1 与 §5 阶段 B：命令范围自相矛盾**
   - §1 将 `/polymorph conflicts` 定为“阶段 3 可选”。
   - §5 阶段 B 将它和新增的 `/polymorph select <n>` 一并设为阶段 B 必须实现和验收的入口。
   - 同一命令同时是后期可选项和早期强制项。

4. **§3 资源决策与 §5 阶段划分：阶段编号和交付时点冲突**
   - §3 称“阶段 1 用纯代码绘制，贴图留到阶段 3”。
   - §5 实际把纯代码绘制放在阶段 C，把贴图放在阶段 D。
   - 若 A/B/C/D 是正式阶段，§3 仍残留旧阶段编号，无法据此确定贴图何时进入范围。
