# EMI（retroEMI-MITE）兼容规格

本文补 `PLAN.md §1` 裁剪表里「JEI / EMI / REI / FastWorkbench 集成 → 移植，1.6.4 有 EMI，只移植 EMI」这一行的全部缺失规格。此前全部 `.port/` 文档对 EMI **零规格、零风险条目、零验收项**。

**证据基础**：直接对 maven 发布产物 `com.github.MinecraftIsTooEasy:EMI:1.1.27` 做 javap，非读 `retroEMI-MITE-master/` 源码。产物即运行时真值，强于源码。

---

## 0. 目标 mod 元信息（已核实）

```
modid        emi
version      1.1.27+1.6.4-MITE+fish
license      MIT
environment  *
maven        com.github.MinecraftIsTooEasy:EMI:1.1.27   （ModdedMITE 仓库，maven-metadata.xml 可达）
mixin config emi.mixins.json
```

entrypoints 含 `main` / `client` / `emi`（插件注册）/ `nei` / `modmenu`。插件实现类 `dev.emi.emi.VanillaPlugin` 与 `moddedmite.emi.MITEPlugin`。

---

## 1. 四项硬事实与定性

### 事实 1：注入点重叠面

`emi.mixins.json` 完整条目：

```
client: EntityRendererMixin, FontRendererMixin, GuiContainerCreativeMixin,
        GuiContainerMixin, GuiScreenMixin, GuiTextFieldMixin,
        InventoryEffectRendererMixin, MinecraftMixin, RenderBlockMixin,
        ResourceLocationMixin, packet.NetClientHandlerMixin
mixins: block.BlockMixin, crafting.CraftingManagerMixin, crafting.InventoryCraftingMixin,
        inventory.SlotCraftingMixin, inventory.SlotMixin, item.ItemMixin, item.ItemStackMixin,
        packet.NetServerHandlerMixin, recipe.IRecipeMixin, recipe.RecipesMITEMixin,
        recipe.ShapedRecipesMixin, recipe.ShapelessRecipesMixin,
        server.MinecraftServerMixin, server.PlayerControllerMPMixin,
        server.ServerConfigurationManagerMixin, world.WorldMixin
```

与 Polymorph 计划注入点重叠者：`GuiContainerMixin`、`GuiScreenMixin`、`CraftingManagerMixin`、`SlotCraftingMixin`。逐项定性见下。

### 事实 2：EMI 不改配方表 —— Polymorph 全局索引方案安全 ✅

`moddedmite.emi.mixin.crafting.CraftingManagerMixin` 全貌：

```java
public class CraftingManagerMixin implements moddedmite.emi.api.EMICraftingManager {
  private java.util.List recipes;          // @Shadow
  public java.util.List getRecipes();      // accessor
}
```

`javap -v` 确认该类只有 `@Mixin(value=[CraftingManager])` 一条注解，**零 `@Inject` / `@Redirect` / `@Overwrite` / `@ModifyVariable`**。它只是给 `recipes` 字段加一个公开 accessor 接口。

→ `CraftingManager.getRecipeList()` 的**内容与顺序不被 EMI 改动**。`PLAN.md §2.2` 的「全局索引 + 输出指纹」方案在 EMI 在场时依然成立。这是本次最需要确认的一条，结论是好的。

**`recipe.ShapedRecipesMixin` / `ShapelessRecipesMixin` / `IRecipeMixin` 已抽验（2026-08-09）：同为纯 accessor，`matches()` 未被改动。** `javap -v` 三者的注解表均**只有 `@Mixin(...)`**，零 `@Inject` / `@Redirect` / `@Overwrite` / `@ModifyVariable`。

→ `PLAN.md §2.1` 的「两端枚举一致性」前提（`ShapedRecipes.matches` / `ShapelessRecipes.matches` 字节码不读 `World` 参数）在 EMI 在场时**仍成立**。「客户端自行枚举候选、只同步选择」这整个架构安全。

### 事实 3：滚轮注入点正面冲突 ⚠️

`moddedmite.emi.mixin.client.GuiScreenMixin`：

```java
@Inject(method = "handleMouseInput", at = @At("HEAD"), cancellable = true)
public void handleMouseInputEMI(CallbackInfo ci) {
    this.emiMouseInput = RetroEMI.handleMouseInput();
    if (this.emiMouseInput) ci.cancel();
}
```

与 `PLAN.md §3` 注入点表的滚轮方案（`GuiScreen.handleMouseInput()V` `@At("HEAD")`）**同一方法同一位置**。

`shims.java.com.unascribed.retroemi.RetroEMI.handleMouseInput()` 字节码关键路径：

```
225: invokestatic Mouse.getEventDWheel:()I
232: ifeq 254                                    // 无滚轮 → 跳过
246: invokestatic EmiScreenManager.mouseScrolled:(DDD)Z
249: ifeq 254                                    // EMI 未处理 → 放行
252: iconst_1; ireturn                           // EMI 已处理 → 返 true → cancel
265: iconst_0; ireturn                           // 兜底放行
```

两条重要推论：

1. **EMI 不无条件 cancel**：仅当 `EmiScreenManager.mouseScrolled` 返 true（指针落在 EMI 面板上）才 cancel。其余情况放行，Polymorph 的注入正常执行。
2. **全类零 `Mouse.next()` 调用**（grep 计数 0）→ 滚轮事件对后续读取者仍有效，`PLAN.md §350`「不要调 `Mouse.next()`」的禁令未被 EMI 违反，`getEventDWheel()` 在 Polymorph 侧仍读得到值。

**决定（已确认）：滚轮降级为「指针需在候选栏矩形内才响应」。**

撤销 `PLAN.md §263` 与 `R4 §2` 的「滚轮不要求指针悬停在候选栏上，屏幕任意位置生效」。这是与源 mod 的**有意行为差异**，理由：源 mod 那条设计的前提是没有第二个滚轮消费者；EMI 是第二个消费者，保留原行为会导致「指针在 EMI 侧边栏上时 Polymorph 翻页静默失效」，用户感知为「有时能滚有时不能」。各管各的区域行为可预测。

配套：左右箭头点击翻页是**主交互**，滚轮是便利项。`glScissor` 整条复杂度按 `PLAN.md §2.3d` 第 5 点已省（分页方案）。

### 事实 4：绘制层级安全，但 `onGuiClosed` 会被 cancel ⚠️

`moddedmite.emi.mixin.client.GuiContainerMixin` 的注入点（`javap -v` 读出）：

| 方法 | 注入点 | cancellable |
|---|---|---|
| `onGuiClosed` | `HEAD` | **是** |
| `initGui` | `TAIL` | 否 |
| `drawScreen` | `INVOKE` → `drawGuiContainerBackgroundLayer(FII)V` | 否 |
| `drawScreen` | `INVOKE` → `drawGuiContainerForegroundLayer(II)V` | 否 |
| `drawSlotInventory` | （另有） | — |

**层级结论 ✅**：EMI 的 `drawScreen` 注入是两个 INVOKE 点，**不是 TAIL**。Polymorph 用 `drawScreen` TAIL → 执行在 EMI 之后 → 控件画在 EMI 之上。关掉 depth test 后「后画的在上」（`R2 MAJOR-3`），无层级冲突，`PLAN.md §373-382` 的单点 TAIL 决定不受影响。

**`onGuiClosed` 结论 ⚠️**：

```java
private void keepContainerOpenForEMIScreen(CallbackInfo ci) {
    if (REMIMixinHooks.consumeKeepContainerOpenForEmiScreen()) ci.cancel();
}
```

玩家从容器界面打开 EMI 配方屏时，EMI cancel `onGuiClosed` 以保持容器存活。**Polymorph 挂在 `onGuiClosed` 的逻辑不会执行。**

这直接冲击两处计划内容：
- `PLAN.md §352`：清理注入点为 `GuiContainer.onGuiClosed()V`
- `PLAN.md §370`：吞噬闩锁「`initGui` / `onGuiClosed` 里复位」

**决定：闩锁与选择器展开状态的复位以 `initGui` TAIL 为准**（每次界面重建必调，EMI 也注入此处但不 cancel），`onGuiClosed` 仅作辅助清理、不承担正确性。否则闩锁会带着「已吞」状态残留回原界面，造成后续点击被静默吞掉。

---

## 2. 集成实现规格

### 2.1 挂钩点

```
dev.emi.emi.registry.EmiRecipeFiller
  public static <T extends Container> boolean performFill(
      EmiRecipe, GuiContainer, EmiFillAction, int)
```

`public static`，可直接 mixin（`@Inject` at HEAD 或 TAIL）。这是 EMI 把配方填进矩阵的唯一入口，与源 mod `MixinEmiRecipeFiller` 挂的是同一个方法。

### 2.2 **不需要 id 映射**（与源 mod 的架构差异）

源 mod 方案是「暂存 EMI 配方 id → 填充后按 id 选择」。**该方案在此无法照搬**：

- `dev.emi.emi.api.recipe.EmiRecipe` 接口只有 `ResourceLocation getId()`，**无 backing `IRecipe` 句柄**。
- `dev.emi.emi.api.recipe.EmiCraftingRecipe` 字段为 `id` / `input` / `output` / `crafting_difficulty`，**不持有 `IRecipe`**。
- `VanillaPlugin.addRecipeSafe(EmiRegistry, Supplier<EmiRecipe>, IRecipe)` 的 `IRecipe` 参数**只用于异常日志**（字节码：`String.valueOf(Object)` → `makeConcatWithConstants` → `EmiReloadLog.warn`）。`EmiRecipe` 及其 id 来自上游 `Supplier`，**配方表索引未编入 id**。

→ 无 `EmiRecipe → globalIndex` 反查路径。

**但也不需要**。EMI 填充矩阵后 `onCraftMatrixChanged` 必然触发，Polymorph 的 `RecipeCandidateFinder` 从活矩阵重新枚举候选。集成层只需拿 `EmiRecipe.getOutputs()` 的首个 `EmiStack` 换算出**输出指纹**（itemID + subtype + stackSize），在候选集里按指纹认领并发 C2S。这与已落地的指纹架构（`PLAN.md §2.2`）天然契合，比源 mod 方案更简单。

时序上也无需 JEI 那种握手包：`performFill` TAIL 时矩阵已填好，`onCraftMatrixChanged` 已跑，候选集已是新矩阵的候选集。

### 2.3 「填充的配方不在候选集里」的处置

指纹在候选集中无匹配时（EMI 展示的配方被 `isRecipeForbidden` 挡掉、或候选数超 15 被截断），**不发包、不改选择**，静默沿用现有选择。理由：redirect 侧每次全量复验，选不中不构成安全问题；强行选择会造成两端分叉。

### 2.4 软依赖形态（硬性要求）

`fml.mod.json` 的 `depends` **不加 emi**。EMI 是可选增强，不是运行前提。

- `build.gradle` 用 `compileOnly`（编译集成层）+ `localRuntime`（dev 验收）。
- EMI 集成的 mixin 单独放一个 mixin config 或用 `@Pseudo` / 条件加载；EMI 缺席时集成层整体跳过，不得导致 mixin apply 失败。
- 集成层类**不得**被共通类或 Polymorph 核心类引用（侧别与可选性双重隔离，规则同 `R2 §514`）。

### 2.5 mixin 优先级

`polymorph.mixins.json` 显式声明 `"priority"`，不依赖默认顺序。EMI 的 config 未声明 priority（默认 1000），Polymorph 与其在 `handleMouseInput` / `GuiContainer` 上共存时顺序应可预测而非偶然。

---

## 3. 风险台账增补（并入 `PLAN.md §6`）

| 级别 | 风险 | 缓解 |
|---|---|---|
| MAJOR | EMI 在 `onGuiClosed` HEAD cancellable 注入，打开 EMI 配方屏时 cancel → Polymorph 清理不执行，吞噬闩锁带「已吞」状态残留 → 后续点击被静默吞掉 | 闩锁复位以 `initGui` TAIL 为准，`onGuiClosed` 不承担正确性（本文 §1 事实 4） |
| MEDIUM | 指针在 EMI 面板上时 EMI 先 cancel `handleMouseInput` → Polymorph 滚轮翻页失效 | 已决定滚轮只在候选栏矩形内响应，各管各的区域（本文 §1 事实 3） |
| — | ~~EMI 改 `matches()` 致两端枚举错位~~ | **已排除（2026-08-09 抽验）**：三个 recipe mixin 注解表只有 `@Mixin`，零注入，同为纯 accessor（本文 §1 事实 2 末） |
| LOW | EMI 缺席时集成层 mixin apply 失败 → 整个 mod 起不来 | 软依赖形态：独立 config + 条件加载，`depends` 不含 emi |
| — | ~~EMI 改配方表致全局索引错位~~ | **已排除**：EMI `CraftingManagerMixin` 只加 accessor，零字节码修改（本文 §1 事实 2） |
| — | ~~EMI 覆盖层遮挡 Polymorph 控件~~ | **已排除**：EMI 注入 `drawScreen` 的 INVOKE 点而非 TAIL，Polymorph TAIL 在其后（本文 §1 事实 4） |

---

## 4. 验收项（并入 `PLAN.md §5` 阶段 C）

前置：`build.gradle` 已加 `localRuntime "com.github.MinecraftIsTooEasy:EMI:1.1.27"`，`gradlew dependencies --configuration runtimeClasspath` 确认 EMI **在运行期 classpath 上**。

✅ **已确认：FishModLoader 会发现 classpath 上的 mod，无需手动往 `run/mods/` 丢 jar。** `runClient` 日志的 `Loading 17 mods` 列表含 `emi 1.1.27+1.6.4-MITE+fish`，且 `Selecting config emi.mixins.json` / `Preparing emi.mixins.json (27)` 与 `Preparing polymorph.emi.mixins.json (1)` 均成功 —— 两个 config 都被选中，`@Pseudo` 目标类在场。原先「FML 可能只扫 `run/mods/`」的顾虑不成立。

1. ✅ EMI 在场时 Polymorph 控件正常绘制且**在 EMI 之上**，不串色。2026-08-10 通过，但**头两轮不通过** —— 面板越界撞侧边栏，成因与修法见 `HANDOFF.md §10.4`。
2. ⬜ 用 EMI 的配方填充按钮填一个**有冲突**的配方 → Polymorph 应自动选中对应配方（按输出指纹认领）。**未单独验。** `EmiRecipeFillerMixin` 整体 `catch Throwable`，失败会静默退化为「不自动认领」而非崩溃，故不阻塞主干；但这也意味着没验就等于不知道它是否真生效。
3. ✅ 从工作台界面打开 EMI 配方屏再返回 → **点击仍正常响应**。闩锁复位从 `onGuiClosed` 改到 `initGui` 的决策（本文 §1 事实 4）由此获得实机背书。
4. ⬜ 指针在 EMI 侧边栏上滚轮 → EMI 滚动生效、Polymorph 不翻页；指针在候选栏内滚轮 → Polymorph 翻页生效。**未单独验。** 滚轮是便利项非主交互（`PLAN.md §3`），守卫已降级为「指针须在候选栏内」，冲突面本就窄。
5. ⬜ **EMI 不在场时** mod 正常加载、选择器正常工作（验软依赖）。**未验** —— 需临时摘掉 `localRuntime` 的 EMI，或换个无 EMI 的实例。`fml.mod.json` 的 `depends` 不含 emi、`polymorph.emi.mixins.json` 为 `required: false`，两处都按软依赖配好了，但纸面配置不等于验过。
