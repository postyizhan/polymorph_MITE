# Polymorph → MITE 1.6.4 / FishModLoader 移植计划

包名根：`com.github.postyizhan`
mod id：`polymorph`
目标平台：Minecraft 1.6.4-MITE + FishModLoader 3.4.2 + RustedIronCore 1.5.0
Java 语法级别 17（`build.gradle` 已设 `release = 17`）

---

## 0. Ground Truth 规则（违反即产出错误代码）

项目编译面对的是**扁平命名空间**：

```
net.minecraft.CraftingManager        ✅
net.minecraft.item.crafting.CraftingManager   ❌ 不存在于编译面
```

唯一权威 jar：

```
~/.gradle/caches/fml-loom/minecraftMaven/net/minecraft/
  minecraft-merged-empty-intermediate/1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2/
  minecraft-merged-empty-intermediate-1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2.jar
```

路径已写入 `/tmp/mitejar.txt`。验证方式：

```bash
export MITEJAR=$(cat /tmp/mitejar.txt)
javap -p -c -classpath "$MITEJAR" net.minecraft.CraftingManager
```

该 jar **带字节码**，可用 `javap -c` 读实现。

**不要用** `FishModLoader/build/tmp/mite-named.jar`（分层命名空间，与编译面不符）。
**不要用** `named.tiny`（描述原版 1.6.4，非 MITE）。

---

## 1. 范围裁剪

原 mod 面向 MC 1.21，大量功能在 1.6.4 没有对应物。裁剪结论：

| 原功能 | 决定 | 依据 |
|---|---|---|
| 工作台 3x3 配方冲突选择 | **移植** | `ContainerWorkbench extends MITEContainerCrafting` 存在 |
| 玩家背包 2x2 冲突选择 | **移植** | `ContainerPlayer extends MITEContainerCrafting` 存在 |
| 熔炉冲突选择 | **不移植** | `FurnaceRecipes.smeltingList` 是 `Map<Integer,ItemStack>`，同一 itemID 只能有一个结果，`addSmelting` 用 `Map.put` 覆盖。原生无冲突可言 |
| 锻造台 | **不移植** | MITE 无 Smithing 类 |
| Crafter 自动工作台 | **不移植** | MITE 无 Crafter 类 |
| JEI / REI / FastWorkbench 集成 | **不移植** | 1.6.4 无对应 mod |
| EMI（retroEMI-MITE）集成 | **移植，软依赖** | 完整规格见 `08-emi-integration.md`（含四项 javap 实证的兼容面定性）。挂钩点 `EmiRecipeFiller.performFill`，按输出指纹认领候选，**不需要源 mod 的 id 暂存与握手包机制**。放阶段 C |
| `/polymorph conflicts` + `/polymorph select <n>` 命令 | **移植，且提前到阶段 B（必做）** | `Handlers.Command` 可用。阶段 B 需要它作为唯一触发入口才能行为验收，见 §5 阶段 B 第 5 步 |
| 教程覆盖层 TutorialOverlay | **不移植** | 原 mod 中该类无任何调用点，是死代码 |
| 固定面板 pinSelector | **不移植** | 原 mod 中配置项无调用点，是死代码 |
| 选择状态持久化到存档 | **不移植** | 原 Fabric 版 `readData/writeData` 为空实现，本身不持久化。跟随原行为 |
| 任意含结果槽的第三方 GUI 自动支持 | **不移植** | 源 mod `PolymorphWidgetsImpl:64-111` 会对任意能找到结果槽的容器屏自动挂选择器。1.6.4 生态无此需求，且"自动识别任意容器"会放大 GL 与点击冲突面。只支持工作台与背包 2x2 两个已知界面 |
| 公开扩展 API（`PolymorphWidgets` 注册 widget factory / `IPolymorphRecipeManager`） | **不移植** | 源 mod 为第三方预留的扩展点（`IPolymorphRecipeManager:32-45`）。当前无第二个消费者，属 YAGNI。内部用 `RecipeCandidateFinder` 即可，需要时再抽接口 |

裁剪后的本质：**合成配方冲突选择器**。这不是缩水，是原 mod 在此平台上唯一有意义的部分。

---

## 2. 关键架构决策

### 2.1 客户端自行枚举候选，只同步"选择"

这是与原 mod 最大的架构差异，也是最重要的简化。

已验证事实：

1. `GuiCrafting` 构造器 `new ContainerWorkbench(...)`，客户端**拥有自己的容器实例**。
2. `MITEContainerCrafting` 构造器末尾调用 `onCraftMatrixChanged`，其中调用 `CraftingManager.findMatchingRecipe`。客户端**自己跑配方查找**。
3. `ServerPlayer.sendSlotContents` 首行即 `getSlot(i) instanceof SlotCrafting → return`。服务端**故意不增量同步合成结果槽**。

推论：

- 客户端可以本地枚举候选，**不需要服务端下发候选列表**。省掉原 mod 的 `SPacketRecipesList` / `SPacketPlayerRecipeSync` / listener 注册 / `BlockEntityTicker` 一整套机制。
- 但"选中哪个配方"不是矩阵的固有属性，**必须双向同步**，否则客户端会回落到本地第一个匹配项，两端结果槽分叉。

**两端枚举一致性已独立验证**（这是该架构成立的前提）：

- `ShapedRecipes.matches` / `ShapelessRecipes.matches` 字节码中**不读 `World` 参数**，纯粹比对矩阵内容。因此 `WorldClient` 与 `WorldServer` 不产生分歧。
- `MITEContainerCrafting.isRecipeForbidden` 读 `world.areCoinsEnabled()`，而 `WorldInfo.areCoinsEnabled()` 字节码是 `iconst_1; ireturn`（硬编码 true）。无分歧。
- `ContainerWorkbench.isRecipeForbidden` 读静态 `DedicatedServer.tournament_type`。该字段由 `Minecraft` 与 `NetClientHandler` 写入（已扫描 `putstatic` 确认），说明会同步到客户端。无分歧。
- 残余风险：第三方 mod 的自定义 `IRecipe.matches` 若读 `World` 状态，可能造成两端枚举错位。缓解手段是服务端强制复验（见 2.2）。

网络模型：

```
矩阵变化
  ├─ 客户端容器本地枚举候选 → 渲染选择器
  └─ 服务端容器本地枚举候选 → 用当前选择算结果槽

玩家点击候选 n
  → C2S SelectRecipe{windowId, recipeIndex}
  → 服务端校验 → 更新选择 → 强制刷新结果槽
  → S2C ConfirmSelection{windowId, recipeIndex}
  → 客户端更新选择 → 强制刷新本地结果槽
```

### 2.2 配方标识用全局索引 + 输出指纹

`IRecipe` 在 MITE 中**没有任何唯一标识**（无 id / name / ResourceLocation）。

使用 `getRecipeList()` 全局索引（`int`）**加上输出指纹校验**。

**为何必须加指纹（修正早期误判）**：单靠 `matches()` 复验无法发现索引错位。因为**冲突集合里的每一条都能匹配当前矩阵**——这正是冲突的定义。索引错位到同一冲突集合内另一条时，复验全部通过，服务端会"合法地"给出玩家没选的产物。复验对这个故障模式是盲的。

错位成因（已验证）：

- `RecipeSorter.compareRecipes` **不是全序**。只比 shaped/shapeless 分类与 `getRecipeSize()`；同类型同 size 返回 0，`Collections.sort` 稳定排序下相对顺序**完全由插入顺序决定**。而冲突配方通常恰好同类型同 size——最需要稳定顺序的那一组，顺序最脆弱。
- 插入顺序取决于 mod 加载与事件监听器注册顺序。FML `ItemBlockRecipeRegistryMixin` 在 `CraftingManager.<init>` 里 @Redirect 插入事件驱动注册，第二个 @Redirect 还在**排序之前 remove + re-add** 配方。

**修法**：包体从 `{windowId, recipeIndex}` 改为
`{windowId, recipeIndex, outItemId, outSubtype, outStackSize}`（多 3 个 varint）。
服务端比对 `getRecipeList().get(idx).getRecipeOutput()` 的这三项，不一致则拒绝并回发刷新包。把静默错位变成显式拒绝。

指纹在此处的价值是**跨端一致性校验**，与持久化无关。

### 2.2b 完整校验清单

关键认知：**包侧校验只是快速拒绝，redirect 侧校验才是安全边界**。矩阵在包到达后还会变（玩家继续摆放、`onPickupFromSlot` 消耗输入后再触发）。只在包到达时校验一次，之后矩阵变了但选择仍生效，`@Redirect` 就会返回与当前矩阵不匹配的结果：产物按 A 配方给、消耗按 B 配方扣 → **真正的刷物品**。

**包侧（快速拒绝）**
1. 整体 `try/catch Throwable`，异常绝不外泄
2. `player.openContainer instanceof MITEContainerCrafting`（**不能只比 windowId**：`currentWindowId` 是小整数循环递增，会撞）
3. `openContainer.windowId == packet.windowId`（仅用于丢弃陈旧包）
4. `openContainer.canInteractWith(player)`（自定义 payload 绕过了原版 `handleWindowClick` 的这层；不验则玩家可走远或挖掉工作台后仍远程操控）
5. `0 <= recipeIndex < getRecipeList().size()`（size 每次现取；`readVarInt` 可解出负数）
6. 每 tick 速率上限
7. 幂等短路：`recipeIndex == 当前选择` 则直接返回
8. 输出指纹一致

**redirect 侧（安全边界，每次结果槽计算）**
9. `recipe.matches(container.craft_matrix, player.worldObj)`
10. `!container.isRecipeForbidden(recipe)`
11. `result = recipe.getCraftingResult(craft_matrix)`，`result != null && result.item_stack != null`
12. `!container.isCraftingResultForbidden(result)`
13. 任一失败 → **交还原版**（本次结果槽用原版值）。注意：**不清除持久选择**，见 §2.2c——选择只在"候选集非空且选中项不在其中"时才被回落覆盖，不因单次不匹配而丢弃
14. 原版 `findMatchingRecipe` 返回 `recipe == null`（特殊修理）时无条件放弃接管

**必须用 recipe 自己的 `getCraftingResult()`，绝不手工 `new CraftingResult(...)`**。MITE 的技能/品质/难度检查依赖 `CraftingResult.recipe` 与 `applicable_skillsets` 字段（`SlotCrafting.canPlayerCraftItem` 读 `hasSkillsForCraftingResult` 与 `crafting_result.recipe`），手工构造会丢字段 → 绕过技能限制。

**无需校验的（已确认）**：技能 / 品质 / 经验 / 工作台等级均在**取出**时执行（`SlotCrafting.canPlayerCraftItem`、`checkCraftingResultIndex`），不在 `findMatchingRecipe` 路径上。选择器只改"哪条配方"，不改 `crafting_result_index`，无法绕过。

### 2.2c 选择的生命周期：持久存储 + 每次重新解析（**不是** tick 缓存）

早期版本本节主张"矩阵签名 + lastValidTick + 宽限期"。**已核对源码，该方案是在解一个自造的问题，且行为劣于原 mod。作废。**

原 mod 真实机制（`AbstractRecipeData.getRecipe`，共 3 段）：

1. **选择按身份持久存储**，不随矩阵变化清除。字段 `selectedRecipe`（`AbstractRecipeData:57`），身份是 `ResourceLocation id`。
2. **每次查找都重新解析**：遍历候选，`getSelectedRecipe().id().equals(id)` 命中即认回（`:106-110`）。矩阵怎么变都无所谓——只要选中配方仍在候选集内就留住。
3. **两种失配区别对待**（这是关键，容易漏）：
   - 候选集为空（矩阵不成任何配方）→ `:73-76` 只 `updateRecipesList(empty)` 然后 return，**`selectedRecipe` 原样保留**。
   - 候选集非空但选中项不在其中 → `:117-120` 回落首项**并写回** `setSelectedRecipe`。

第 3 点的后果：玩家把输入耗尽、界面空掉、再重新摆满同样的材料，**选择依然粘着**。宽限期方案做不到这个。

移植方案（等价复现）：

- `RecipeSelection = {globalIndex, outItemId, outSubtype, outStackSize}`，存于 `SelectionStore`（按 `ServerPlayer`），**不因矩阵变化清除**。
- 每次结果槽计算：枚举候选 → 在候选集内按 `globalIndex` + 输出指纹认回 → 命中则用它。
- 未命中且**候选集非空** → 回落首项并写回存储。
- 未命中且**候选集为空** → 什么都不做，保留存储。

如此则"连续合成冲突配方"天然不掉选择，无需宽限期、无需矩阵签名。矩阵签名仍可保留，但降级为纯性能优化（避免重复枚举），不承担正确性职责。

**tick 级缓存的真实用途（与上面无关）**：`PlayerRecipeData:54-64` 的 `lastAccessTick` / `cachedSelection` 是为了应对 **crafting remainder** 导致同一 tick 内 `getRecipe` 被调两次（一次不带 remainder、一次带），注释原文即"Workaround for crafting remainders"。1.6.4 无 `getRecipeRemainder` 概念（对应物是 `Item.getContainerItem()`，且由 `SlotCrafting.onPickupFromSlot` 处理），**该 workaround 大概率不需要移植**。阶段 B 若观察到同一 tick 内 redirect 被调用多次且结果不一致，再补此缓存。
`PlayerRecipeData:77` 还有个 `validateThread` 守卫（只在主线程缓存），我们的 `apply()` 已确认恒在主线程（§3），不需要。

### 2.2d 候选列表上限与回落规则

- 候选上限 15 项（跟随原 mod），且**当前选择必须在列表内**，即使排在 15 名之后。源码依据：`AbstractRecipeData:112` 的 `if (recipesList.size() < 15 || flag)`，其中 `flag` 正是"这一项是当前选择"。
- 回落规则：**仅当候选集非空**时回落第一条并立即写回（`AbstractRecipeData:117-120`）；候选集为空时保留选择不动。两者的区别见 §2.2c 第 3 点，写反会导致"输入耗尽后选择丢失"。

### 2.3 候选枚举：自建枚举器，不 mixin `findMatchingRecipe`

`CraftingManager.findMatchingRecipe` 字节码范围 `0..897`，包含两条 MITE 特殊早退路径（同物品耐久合并、丝线/筋腱修皮甲）和容器副作用（`repair_fail_condition`）。改写它风险过高且与其他 mod 冲突概率大。

采用：独立枚举器遍历 `getRecipeList()`，对每项跑
`matches → isRecipeForbidden → getCraftingResult → isCraftingResultForbidden`。

**特殊修理路径的处理**：先调一次原版 `findMatchingRecipe`，若返回结果的 `recipe == null`（即特殊修理），则**不显示选择器**，完全交给原版。这两条路径在原版中优先于普通配方表，不能被选择覆盖。

判据可靠性已独立验证：`ShapedRecipes.getCraftingResult` 与 `ShapelessRecipes.getCraftingResult` 字节码末尾均为 `aload_0` → `CraftingResult.<init>(ItemStack,F,[I,IRecipe)`，即恒把 `this` 作为 recipe 传入，**普通配方永不产生 `recipe == null`**。因此该判据无误判。

### 2.3b redirect handler 必须无条件先调一次原版（补早期遗漏）

`@Redirect` 会**整体替换**那次 `findMatchingRecipe` 调用。若 handler 直接返回自己算的结果而不调原版，原版内部的容器副作用就永久丢失。已核实的链路：

- offset 0-19：入口**无条件**执行 `player.openContainer.repair_fail_condition = 0`（重置）
- offset 293：写非零值，位于 `if (非空格数 == 2)` 分支内（offset 81 `if_icmpne 386` 划界）——即**只有 2 格特殊修理路径**会写，普通配方表路径不写
- `Container.repair_fail_condition` 是 `public int`。消费者：`SlotCrafting` 读 1 处，**`GuiContainer` 读 2 处**（offset 851 / 908）——值为 1 时给结果槽 tooltip 追加 `container.repair.insufficientSkill`，值为 2 时追加另一条

后果很具体：不调原版 → 重置不发生 → 上一次特殊修理留下的非零值**滞留** → 之后普通合成的结果槽上挂着一条假的"技能不足"提示且不会自行消失。

所以 handler 第一步固定为：**先调原版 `findMatchingRecipe`**，再决定是否用选中配方替换其返回值。这一步同时兼顾三件事——保住重置副作用、拿到 §2.3 的特殊修理判据（`recipe == null`）、以及取得回落用的默认结果。不是额外成本。

**枚举器实现注意**：`getRecipeList()` 返回**裸 `List`**（字段声明为 `private java.util.List recipes`，无泛型），遍历时需显式强转 `IRecipe`。

### 2.3c 已排除的替代方案：`Handlers.Crafting`

RIC 提供 `Handlers.Crafting`（`CraftingHandler`），一眼看去像是比 mixin 更干净的官方钩子。已 javap 核实**它不是配方查找钩子**：

```
class CraftingHandler extends EventHandler<CraftingRecipeRegisterEvent>
  void registerArmorRepairRecipe(Item, Material)
  CraftingResult repairArmor(EntityPlayer, ItemStack, ItemStack)
```

只有配方**注册**事件与护甲修理两项能力，无任何介入"给定矩阵选哪条配方"的入口。mixin `@Redirect` 仍是唯一路径。记录此结论以免实施期重新纠结。

**已排除的替代方案：`Handlers.Crafting`**。RIC 确实有 `Handlers.Crafting`（`CraftingHandler`），但 javap 显示它 `extends EventHandler<CraftingRecipeRegisterEvent>`，公开成员只有 `registerArmorRepairRecipe(Item, Material)` 与 `repairArmor(EntityPlayer, ItemStack, ItemStack)`——纯粹是**配方注册**事件加护甲修理，**不含任何配方查找钩子**。因此 mixin `@Redirect` 是唯一路径，不必再找"更干净的官方钩子"。

**API 细节**：`CraftingManager.getRecipeList()` 返回**裸 `List`**（字段声明为 `private java.util.List recipes;`，无泛型），实现时需显式强转 `(IRecipe) list.get(i)`，且编译会有 unchecked 警告。

### 2.3d 源 mod 交互细节补遗（交叉审核补入）

以下行为在源 mod 中存在，早期版本的本计划既未列入移植、也未在 §1 裁剪表说明，属静默丢失。逐条给出处置。

**1. 候选去重与排序 —— 需 MITE 适配，不可照搬**

源 mod `RecipePair.compareTo` 在 item / count / components 三者全同时返回 `0`，而 `recipesList` 是 `TreeSet`，因此**输出完全相同的候选会被折叠成一条**。

MITE 不能照搬：`CraftingResult` 的差异维度远超 ItemStack——
```
public ItemStack     item_stack;
private final float  difficulty;
public EnumQuality   quality_override;
public final int[]   applicable_skillsets;
public int           consumption;
public boolean       is_experience_cost_exempt;
```
按 ItemStack 折叠会把「同一产物但品质/适用技能/难度/消耗量不同」的候选合并掉，而这恰是 MITE 值得选择的差异。

**决定**：去重键 = `itemID + subtype + stackSize + quality_override + applicable_skillsets + difficulty + consumption`。仅当全部相同才折叠。
排序：按 `itemID` → `stackSize` → 品质。原 mod 的「mod 配方排在原版前」无法移植（1.6.4 配方无 namespace），放弃。

**截断时机——与源 mod 的有意差异（阶段 B 交叉审核提出，已裁定不改）**

源 mod `AbstractRecipeData:87/101/112/117` 在**原始遍历顺序**中保留前 15 项，并以**原始首个有效配方**作为失配回落项。本移植改为**先全量枚举并排序，再截取排序后前 15 项**，失配回落取**排序首项**。

差异只在冲突数 > 15 时可见（可见集合从「原始前 15」变为「排序前 15」），以及失配回落的默认项不同。

**裁定：保持排序后截断，不回退为原始顺序。** 理由是原始顺序等于注册顺序，而 §2.2 已证 `RecipeSorter.compareRecipes` 非全序、同类型同 size 的相对顺序完全由 mod 加载与监听器注册顺序决定——最需要稳定的那一组恰恰最脆弱。排序后截断给出确定性结果，优于跟随一个本身不稳定的顺序。此条记录在此，避免后续审核重复提出。

顺带：这条也再次坐实 §2.4——`haveEquivalentItemStacks` 字节码只调 `ItemStack.areItemStacksEqual`，对上述维度全盲。

**2. 打开按钮仅在候选数 > 1 时显示**。0 或 1 个候选时完全隐藏（含命中测试）。低成本，采纳。

**3. 客户端乐观更新**。源 mod 点击后**先本地应用选择再发包**，视觉反馈不等服务端往返。§2.1 的流程图只画了「S2C 确认后更新客户端」，手感会比原 mod 迟滞一个 RTT。
**决定**：采纳乐观更新。客户端点击即本地置选择并刷新结果槽，同时发 C2S；收到 S2C 确认则确认，收到拒绝（或指纹不符的刷新包）则回滚为服务端值。

**4. 展开时点击面板外 → 收起并吞掉该次点击**。属交互完整性，与 §3 的三方法吞噬闩锁天然配套，采纳。

**5. 分页而非滚动 —— 可简化 §3 的 glScissor 方案**。源 mod 候选栏每页固定 9 项、用左右箭头逐项移动 `scrollOffset`，**不使用裁剪滚动区域**。
**决定**：采纳分页。这样 §3「1.6.4 无裁剪机制，需自行 `glScissor` + `ScaledResolution` 换算」整条复杂度可以省掉——只画当前页的 9 项即可，天然不出界。`glScissor` 降级为备选。

**6. 按钮点击音效**。`GuiButton` 在扁平命名空间下确有 `setClickedSound(String,float,float)` 与 `playClickedSound(SoundManager)`（已 javap 复验）。低成本，阶段 D 采纳。

**7. 滚轮不要求指针悬停在候选栏上**（只要面板展开，屏幕任意位置生效）。

**～～采纳～～ → 已撤销，改为「指针需在候选栏矩形内」**（EMI 兼容审核后修正）。源 mod 该设计的前提是没有第二个滚轮消费者；EMI 在 `GuiScreen.handleMouseInput` HEAD **cancellable** 注入，指针在其面板上时会先消费滚轮，保留原行为将导致翻页「有时生效有时不生效」。守卫条件为「面板已展开 **且** 指针在候选栏内」。详见 `08-emi-integration.md §1 事实 3`。这是与源 mod 的**有意行为差异**。

### 2.4 强制结果槽刷新

`MITEContainerCrafting.onCraftMatrixChanged` 只在
`CraftingResult.haveEquivalentItemStacks(new, previous) == false`
时才刷新结果槽，而该方法**只比较输出 ItemStack，不比较配方身份**。

两个输出相同、配方不同的候选之间切换会被静默跳过。

解法：选择变更时把 `previous_crafting_result` 置 `null`（`@Shadow` 私有字段），使等价判定必然为 false。

`@Redirect` 目标唯一性已独立验证：`MITEContainerCrafting.onCraftMatrixChanged` 中 `findMatchingRecipe` 调用**只出现一次**；`ContainerWorkbench` 与 `ContainerPlayer` 均**未 override** `onCraftMatrixChanged`（只 override 了 `isRecipeForbidden`）。父类 mixin 对两个子类都生效，无歧义。

---

## 3. 平台设施（均已验证）

### 3.0 关键类全限定名（已逐个 javap / 源码坐实）

写错包名是实施期最常见的卡点，先固定下来：

| 用途 | 全限定名 | 备注 |
|---|---|---|
| 主入口接口 | `net.fabricmc.api.ModInitializer` | `void onInitialize()`；**不是** `net.xiaoyu233.fml.api.*` |
| 客户端入口接口 | `net.fabricmc.api.ClientModInitializer` | `void onInitializeClient()` |
| 配置挂载 | `ModInitializer.createConfig()` | default 方法，返回 `Optional<ConfigRegistry>` |
| 资源域注册 | `net.xiaoyu233.fml.ModResourceManager` | `static void addResourcePackDomain(String)` |
| 翻译 | `net.minecraft.StatCollector` | `translateToLocal` / `translateToLocalFormatted` |
| 翻译（MITE 原生） | `net.minecraft.Translator` | `get` / `getFormatted` / `addToList`；`GuiContainer` 自身用的是这个，做 tooltip 风格一致时优先 |
| 配方表 | `CraftingManager.getRecipeList()` | 返回**裸 `List`**（字段声明 `private java.util.List recipes`，无泛型）→ 遍历需显式 `(IRecipe)` 强转 |

### 网络：RustedIronCore 封装

```java
moddedmite.rustedironcore.network.Packet        // 实现 write/apply/getChannel
moddedmite.rustedironcore.network.PacketByteBuf
moddedmite.rustedironcore.network.PacketReader  // registerServerPacketReader / registerClientPacketReader
moddedmite.rustedironcore.network.Network       // sendToServer / sendToClient
```

底层是 `Packet250CustomPayload`，channel 为 `ResourceLocation.toString()`。
不要用 FML 的 `PacketRegisterEvent`（自动 ID 从 134 递增，两端加载顺序不同会错位，且已标记 deprecated）。

**线程模型（已验证，修正早期误判）**：`Packet.apply()` **恒在服务端主线程 tick 内执行**，不是网络线程。证据链：`Packet.canProcessAsync()` 字节码为 `iconst_0; ireturn`；`Packet250CustomPayload` **未 override** 它（javap 方法表无该方法）；因此 `TcpConnection.readPacket` 恒走入队分支，真正分发在 `processReadPackets`，而后者由 `MinecraftServer.tick → updateTimeLightAndEntities → NetworkListenThread.networkTick → NetServerHandler.networkTick` 驱动。**直接修改容器状态是安全的，不需要排队到 tick。**

**但正因为在主线程，两个风险升级为 BLOCKER**：

1. **异常后果按连接类型分岔**（已逐条字节码核实，修正早期"一律崩服"的粗略表述）。
   RIC 的 `NetServerHandlerMixin.handleCustomPayload` **异常表条目数 = 0**，`readPacket()` 与 `apply()` 均裸调；且它在 offset 27-31 把 `data == null` 兜成空数组——空数组照样让 `readInt()` 抛 `EOFException`。异常向上抛到 `NetworkListenThread.networkTick`，被异常表 `from 29 to 33 target 36 Class java/lang/Exception` 捕获后**分两条路**：

   ```
   if (netManager instanceof MemoryConnection)      // 单人 / 局域网主机
       CrashReport → ReportedException → athrow     → 崩游戏
   else                                             // 真实 TCP（专用服）
       logWarningException + kickPlayerFromServer("Internal server error")
       移除连接 → 继续循环                            → 不崩服，只踢发包者
   ```

   三点推论：
   - **单人模式是真 BLOCKER**（走 `MemoryConnection`），而这是最常见的游玩形态；专用服是 MAJOR（自己被踢 + 刷日志）。
   - 捕的是 `Exception` **不是 `Throwable`**。抛 `Error`（如 `StackOverflowError`）会直接穿透这层，**无条件崩服**。
   - 客户端侧同理：`NetClientHandler.processReadPackets` **自身无异常表**，S2C 的 `apply()` 抛异常会穿透出去。

   → 结论不变且更强：`apply()` 与 `readPacket()` 必须整体 `try { ... } catch (Throwable t) { 记日志; return; }`，**C2S 与 S2C 两侧都要**。
2. **无速率限制即 CPU DoS**。每个包触发全表枚举 + 一次 `onCraftMatrixChanged`，直打主线程。
   → 仿照原版 `chatSpamThresholdCount` 模式：每玩家每 tick 最多处理 1-2 个选择包，超出丢弃。
   注：`CraftingManager` 内 `addRecipe`/`addShapelessRecipe` 调用点仅 109 处（含循环注册，实际条数为数百量级），单次全表 `matches()` 成本很低。速率限制是为挡恶意高频刷包，不是因为单次枚举贵。

**注意**：`PacketByteBuf.write(byte[], int, int)` 实现忽略 off/len 参数，不要用该重载。

### 事件

```java
Handlers.Tick.register(ITickListener)                 // onClientTick / onServerTick
Handlers.PlayerEvent.register(IPlayerEventListener)   // onPlayerLoggedOut → 清服务端缓存
Handlers.Connection.register(IConnectionListener)     // onClientQuit → 清客户端缓存
Handlers.Initialization.register(IInitializationListener)
```

### 客户端 GUI 注入点

| 目的 | 注入点 |
|---|---|
| 绘制悬浮控件 | `GuiContainer.drawScreen(IIF)V` `@At("TAIL")` |
| ~~保证在 MITE debuff 面板之上~~ | ~~另加 `InventoryEffectRenderer.drawScreen(IIF)V` TAIL~~ **已否决**，见本节末「层级方案修正」——只用 `GuiContainer` 单点 |
| 吞掉点击 | `GuiContainer.mouseClicked(III)V` `@At("HEAD")` + `cancellable` |
| 滚轮（**便利项，非主交互**） | `GuiScreen.handleMouseInput()V` `@At("HEAD")`，读 `Mouse.getEventDWheel()`（原版丢弃了它，但 LWJGL 事件仍有效；**不要**调 `Mouse.next()`）。⚠️ **EMI 在同一位置 HEAD cancellable 注入**，须守卫「指针在候选栏矩形内」，见 `08-emi-integration.md §1 事实 3` |
| 初始化 + **状态复位（承重）** | `GuiContainer.initGui()V` `@At("TAIL")` |
| 清理（**辅助，不承担正确性**） | `GuiContainer.onGuiClosed()V` —— ⚠️ **EMI 会 cancel 它**（打开 EMI 配方屏时），见 `08-emi-integration.md §1 事实 4` |

`drawScreen` TAIL 时的 GL 状态（已验证）：矩阵已 `glPopMatrix` 回到**绝对屏幕坐标**，`GL_LIGHTING` 开、`GL_DEPTH_TEST` 开、`GL_RESCALE_NORMAL` 开、standard item lighting 开。

**硬性前置条件，不是建议**（否则控件根本画不出来）：

- `Gui.drawRect` 是 `public static`，访问不到实例 `zLevel`，顶点 z 恒为 0。TAIL 时 `GL_DEPTH_TEST` 已开、depth func 为 `GL_LESS`，而 GUI 背景与槽位已在 z=0 写过深度 → **新画的 z=0 几何体深度测试失败，完全不可见**。这就是原版每次画平面元素前都先 `glDisable(2929)` 的原因。
- TAIL 时 `glColor4f` 与当前绑定贴图处于**未定义状态**。`drawScreen` 内最后一次显式设色在槽位循环之前，之后 `RenderItem` / `FontRenderer` / `drawItemStackTooltip` 都会改颜色和绑定贴图，且没有任何一处在 TAIL 前恢复。不清色会导致文字与图标**串色**。
- `Gui.drawRect` 自身会 `glEnable(BLEND)` / `glDisable(TEXTURE_2D)`，退出时留下 **BLEND 关闭、TEXTURE_2D 开启、绑定的还是上一张贴图**。每次 drawRect 后需重设。
- 退出时必须**精确复现** TAIL 契约状态（LIGHTING 开、DEPTH_TEST 开、RESCALE_NORMAL 开、`enableStandardItemLighting`），因为 `InventoryEffectRenderer` 等子类在 super 返回后还会继续画，它们假设的就是这套状态。

**滚动裁剪 —— 已作废，无需实现**：本节原先规定候选条滚动需自行 `GL11.glScissor` + `ScaledResolution.getScaleFactor()` 换算（物理像素、原点左下角 vs GUI 逻辑坐标、原点左上角）。`§2.3d` 第 5 点已决定**改用分页**（每页 9 项、左右箭头翻页，对齐源 mod），只画当前页天然不出界，**整条裁剪复杂度省掉**。`glScissor` 降级为备选，阶段 C 不实现。

**滚轮方案有原版先例背书**：`GuiContainerCreative.handleMouseInput` 在 `super.handleMouseInput()` 之后调 `Mouse.getEventDWheel()` 并正常工作，反证事件在整个 `handleMouseInput` 生命周期内有效。`Mouse.next()` 只在 `GuiScreen.handleInput()` 里调用，`handleMouseInput` 内不调用（**EMI 亦零调用**，已 javap 复验）。滚轮钩子**不要 cancellable**，并需守卫 `(Object) this instanceof GuiContainer` + 控件已展开 + **指针在候选栏矩形内**，否则会影响聊天框、主菜单、创造模式物品栏，以及与 EMI 侧边栏滚动打架。

**与源 mod 的有意差异**：源 mod 的滚轮不要求指针悬停（`§2.3d` 第 7 点原记录），本移植**要求指针在候选栏内**。理由：源 mod 那条设计的前提是没有第二个滚轮消费者，而 EMI 正是第二个。详见 `08-emi-integration.md §1 事实 3`。

**点击拦截必须三方法齐拦**（只拦 `mouseClicked` 会造成"按下被吞、释放泄漏"）：`GuiScreen.handleMouseInput` 有三条互斥分发路径——`mouseClicked`（按下）、`mouseMovedOrUp`（释放）、`mouseClickMove`（按住移动）。只拦第一条会让后两条照常送进容器，导致 `field_94074_J`（双击标记）残留、`clickedSlot` / `draggedStack` / 拖拽槽集合不复位 → 幽灵槽位操作与容器状态分叉。用一个"吞噬闩锁"记录被吞的 button，三个方法一起按闩锁 cancel，`initGui` / `onGuiClosed` 里复位。
touchscreen 模式下 `handleMouseInput` 用 `field_92018_d` 计数器提前 return，`mouseClicked` 根本不被调用 → 该模式下选择器无法点击，声明为不支持。

**闩锁复位位置修正（EMI 兼容所迫）**：闩锁复位**以 `initGui` TAIL 为准**，不能只靠 `onGuiClosed`。EMI 在 `onGuiClosed` HEAD cancellable 注入，玩家从容器界面打开 EMI 配方屏时会 cancel 掉它以保持容器存活 → 复位不执行 → 闩锁带「已吞」状态残留回原界面 → 后续点击被静默吞掉。`initGui` 每次界面重建必调，且 EMI 在此处的注入不 cancel。详见 `08-emi-integration.md §1 事实 4`。

**层级方案修正**：`GuiContainer.drawScreen` TAIL 位于 `InventoryEffectRenderer` 的 debuff 面板之前；而 `GuiInventory extends InventoryEffectRenderer` 且 override 了 `drawScreen`，会在 `super.drawScreen` 之后再画 `drawProfessionsTooltip`（已验证 offset 16 调 super、offset 28 调 tooltip）。这恰好是本 mod 要支持的 2x2 界面。所以"追 TAIL"需要多个 mixin 且第三方再加一层就破。

层级链实况：
```
GuiCrafting          extends InventoryEffectRenderer  未 override drawScreen → IER TAIL 即最上层 ✓
GuiInventory         extends InventoryEffectRenderer  override，之后画 professions tooltip ✗
GuiContainerCreative extends InventoryEffectRenderer  override，之后画一堆 ✗
```

**决定**：采用 `GuiContainer.drawScreen` TAIL **单点注入**，并接受可能被 debuff 面板 / professions tooltip 遮挡。控件位置避开这些区域即可（IER `initGui` 会把 `guiLeft` 右移到 `160 + (width - xSize - 200) / 2`）。不做双 mixin——一层更简单也更可预测。

**绝不跳 mixin 调用**：把 `this` 强转成另一个 mixin 类型编译期就失败；即便用 `(Object)` 骗过编译器，运行时必然 `ClassCastException`——mixin 类应用后不作为独立运行时类型存在。绘制逻辑抽到普通静态类，mixin 只做转发。
`instanceof` 跨类型判断需 `(Object) this instanceof Xxx` 中转，否则报 `inconvertible types`。

**静态帮助类需要 AccessWidener**（这修正了下文"只需头行"的判断）：
```
accessible field  net/minecraft/GuiContainer itemRenderer Lnet/minecraft/RenderItem;
accessible method net/minecraft/GuiContainer drawItemStackTooltip (Lnet/minecraft/ItemStack;II)V
accessible field  net/minecraft/GuiScreen fontRenderer Lnet/minecraft/FontRenderer;
```

画 ItemStack 用 `RenderHelper.enableGUIStandardItemLighting()`（不是 `enableStandardItemLighting`）+ `RenderItem.renderItemAndEffectIntoGUI` + `renderItemOverlayIntoGUI`，`zLevel` 设 200 再复位。

两个方法的**完整签名与依赖**（原计划未给，已 javap 复验）：

```java
RenderItem.renderItemAndEffectIntoGUI(FontRenderer, TextureManager, ItemStack, int x, int y)
RenderItem.renderItemOverlayIntoGUI (FontRenderer, TextureManager, ItemStack, int x, int y)
RenderItem.renderItemOverlayIntoGUI (FontRenderer, TextureManager, ItemStack, int x, int y, String)
```

`TextureManager` 从 `Minecraft.getMinecraft().getTextureManager()` 取（public，已验证）。`FontRenderer` 走 accesswidener 放开的 `GuiScreen.fontRenderer`（语义上是 GUI 的字体，优于 `Minecraft.fontRenderer`）。`RenderItem` 实例即 `GuiContainer.itemRenderer` —— 注意它是 **`protected static`**，按静态字段访问。

tooltip 用 3 参数 `drawItemStackTooltip(stack, mouseX, mouseY)`。**不要**用 4 参数重载传伪造 slot——它含 MITE 合成专用逻辑（会强转 `SlotCrafting` 并改 `crafting_result_shown_but_prevented`）。

### 结果槽屏幕坐标 —— 改为动态定位（修正原硬编码方案）

**决定：运行期从 `Slot` 读，不用硬编码表。** 已 javap 复验三者均为 public：

```
net.minecraft.Slot       public int xDisplayPosition;  public int yDisplayPosition;
net.minecraft.Container  public java.util.List inventorySlots;
net.minecraft.SlotCrafting extends Slot          （遍历 inventorySlots 找 instanceof SlotCrafting）
```

绝对屏幕坐标 = `guiLeft + slot.xDisplayPosition`、`guiTop + slot.yDisplayPosition`。

好处：一套代码覆盖工作台与背包 2x2 两个容器，且第三方 mod 改布局时不失效。

下表为**预期值，仅作实机断言参考**，不写进代码：

```
ContainerWorkbench  SlotCrafting  x=124  y=35
ContainerPlayer     SlotCrafting  x=144  y=36
```

**`guiLeft` / `guiTop` 的取得方式（原计划缺失）**：两者是 `GuiContainer` 的 `protected int`，**不在 accesswidener 三条目内**。静态渲染类不能直接访问 → 由 mixin 用 `@Shadow` 读出后**当参数传入** `SelectorRenderer`。不要为此扩 accesswidener（mixin 内 `@Shadow` 无需 AW，见 `§4` 末）。

### 资源与本地化

```java
ModResourceManager.addResourcePackDomain("polymorph");   // 必须调用
```

- 贴图：`src/main/resources/assets/polymorph/textures/gui/*.png`
  → `new ResourceLocation("polymorph", "textures/gui/xxx.png")`
- 语言：FML 支持 JSON。放 `assets/polymorph/lang/en_US.json` 与 `zh_CN.json`
  （原版 1.6.4 是 `.lang` properties 格式；FML 的 `LanguageLoaderTrans` 额外支持 `.json`）
- 取翻译：`StatCollector.translateToLocal(key)` / `translateToLocalFormatted(key, args...)`

**风险**：`ResourceLocation` 默认构造器会登记存在性验证，资源缺失时调用 `Minecraft.setErrorMessage`。带 `false` 的重载只跳过验证登记，**不能修复缺失资源**。
**降风险决定**：阶段 C 用纯代码绘制（`Gui.drawRect` + `fontRenderer`），不引入自带贴图。贴图留到阶段 D 打磨。（阶段编号统一用 A/B/C/D，见 §5；早期草稿的"阶段 1/2/3"编号已全部废弃。）

### 配置

`net.xiaoyu233.fml.config`：`ConfigRoot.create(version)` + `ConfigEntry.of(name, FieldReference)` + `ConfigRegistry`，通过 `ModInitializer.createConfig()` 返回。文件落在 FML 的 `config/` 目录。
注意：`config_version` 升级会整体重置为默认值，无逐字段迁移。

---

## 4. 目标代码结构

```
src/main/java/com/github/postyizhan/polymorph/
  Polymorph.java                      # ModInitializer 主入口
  PolymorphClient.java                # 客户端初始化（贴图域、GUI 状态）
  core/
    RecipeCandidate.java              # {globalIndex, IRecipe, ItemStack output}
    RecipeCandidateFinder.java        # 枚举器：遍历 getRecipeList()
    RecipeSelection.java              # 单个容器的选择状态
    SelectionStore.java               # 服务端：ServerPlayer → RecipeSelection
    ClientSelectionState.java         # 客户端：当前界面的候选列表 + 选中项（仅客户端引用）
    ClientSelectionBridge.java        # 共通接口：S2C apply() 经此改客户端状态，见 §4b 第 3 条
  network/
    PolymorphPackets.java             # channel 常量 + 注册
    C2SSelectRecipe.java             # {windowId, recipeIndex, outItemId, outSubtype, outStackSize}
    S2CConfirmSelection.java         # 同上；recipeIndex == -1 为哨兵，表示「清除选择」（见 §7 结案项）
  client/gui/
    SelectorRenderer.java            # 普通静态类：绘制 + 命中测试（非 mixin，见 §3 GUI 节）
  integration/emi/                   # 可选，EMI 缺席时整体跳过。规格见 08-emi-integration.md
    EmiRecipeFillerMixin.java        # @Inject performFill，按输出指纹认领候选
  mixin/
    MITEContainerCraftingMixin.java  # @Redirect findMatchingRecipe + @Shadow previous_crafting_result
    GuiContainerMixin.java           # drawScreen TAIL / 三方法点击吞噬 / initGui（复位承重）/ onGuiClosed（辅助）
                                     # 另需 @Shadow guiLeft / guiTop 传给 SelectorRenderer
    GuiScreenMixin.java              # handleMouseInput HEAD（滚轮，不 cancellable，须守卫指针在候选栏内）
  config/
    PolymorphConfig.java

src/main/resources/
  fml.mod.json
  polymorph.mixins.json
  polymorph.accesswidener
  assets/polymorph/lang/en_US.json
  assets/polymorph/lang/zh_CN.json
  assets/polymorph/icon.png
```

删除 `src/main/java/com/example/**` 与 `modid.*` 资源。

`build.gradle` / `gradle.properties` 改动：

```properties
maven_group=com.github.postyizhan
archives_base_name=polymorph
```

```groovy
accessWidenerPath = file("src/main/resources/polymorph.accesswidener")
mods { "polymorph" { sourceSet sourceSets.main } }
```

`polymorph.accesswidener` 需要 3 条 GUI 相关条目（见 2.x GUI 节），用于让非-mixin 的静态绘制类访问 `itemRenderer` / `fontRenderer` / `drawItemStackTooltip`。
服务端侧无需 AW：`getRecipeList()`、`Container.inventorySlots`、`Container.windowId`、`ServerPlayer.sendPacket` 均已是 public，Mixin `@Shadow` 私有字段也不需要 AW（已验证 FML 自身大量使用 `@Shadow private`，如 `ItemToolMixin` / `DefaultResourcePackMixin` / `FixMinecart` 的 `private static`）。
internal name 用扁平形式 `net/minecraft/Xxx`。

---

## 4b. Mixin 侧别隔离

FML 内置 Mixin 0.8.7（`MixinBootstrap.VERSION = "0.8.7"`）支持 `client` / `server` 数组（`MixinConfig` 有 `@SerializedName("client") mixinClassesClient` 与 `@SerializedName("server")`，并在 `prepareMixins` 里按侧别加载）。glacier 已在同一 loader 上实际使用该字段。

```json
{
  "required": true,
  "package": "com.github.postyizhan.polymorph.mixin",
  "compatibilityLevel": "JAVA_17",
  "target": "DEFAULT",
  "minVersion": "0.8.3",
  "mixins": [
    "MITEContainerCraftingMixin"
  ],
  "client": [
    "GuiContainerMixin",
    "GuiScreenMixin"
  ],
  "injectors": { "defaultRequire": 1 }
}
```

入口点分侧：

```json
"entrypoints": {
  "main":   ["com.github.postyizhan.polymorph.Polymorph"],
  "client": ["com.github.postyizhan.polymorph.PolymorphClient"]
}
```

**共通类不得在签名或字段类型上出现客户端类型。** `ClientSelectionState` / `RecipeSelectorWidget` 只被 `PolymorphClient` 与 client mixin 引用；`Handlers.Connection.onClientQuit` 的注册放 `PolymorphClient`，不放 `Polymorph`。`S2CConfirmSelection.apply()` 若要改客户端状态，通过共通接口 + 客户端侧注册实现，避免共通类直接引用 GUI 类型。

**侧别隔离的真实动机（已用类集比对定论）**：对 `FishModLoader/build/forge-at-server-e2e/MITE-HDS.jar` 与客户端 `FishModLoader/libs/1.6.4-MITE.jar` 做全类名集合 `comm` 比对，结果是**两侧类集完全相同**：

```
HDS 类数      6320      客户端类数    6320
仅 HDS 有      0         仅客户端有     0
awy(GuiContainer) / atv(Minecraft)   两侧均存在
org/lwjgl/** 类                       HDS 内 602 个
```

即专用服 jar 就是合并 jar，连 LWJGL 都打进去了。**结论：侧别隔离不是为了规避 `NoClassDefFoundError`——那个风险不存在。** 它的价值只在逻辑清洁（避免服务端加载/初始化 GUI 状态、避免误在服务端跑客户端分支）。因此侧别数组写错**不会**在专用服炸类加载，只会造成无意义的初始化；这把该项从 BLOCKER 降为 MINOR，冒烟测试仍做但不是发布闸门。

---

## 5. 分阶段实施

### 阶段 A：骨架与基础设施
1. 删除 example 代码，建立新包结构与 metadata（`fml.mod.json` / `polymorph.mixins.json` 含侧别数组 / accesswidener）。
2. 改 `build.gradle` / `gradle.properties`。
3. `Polymorph` 主入口 + `PolymorphClient` 客户端入口：注册资源域、网络 reader、事件监听、配置。
4. 一个空的 `GuiContainerMixin`（TAIL 打日志）验证 mixin 生效。
5. 验收：`./gradlew build` 通过。

### 阶段 B：服务端核心 + 端到端往返
1. `RecipeCandidateFinder`：枚举候选（上限 15、当前选择必在列表内），含特殊修理路径检测（`recipe == null` → 放弃接管）。
2. `RecipeSelection`（持久选择 + 每次重新解析，见 2.2c）+ `SelectionStore`。矩阵签名可选，仅作性能优化。
3. `MITEContainerCraftingMixin`：`@Redirect` `findMatchingRecipe`，redirect 侧完整复验链（2.2b 第 9-14 项），`@Shadow private previous_crafting_result` 置 null 强制刷新。
4. `C2SSelectRecipe` **与** `S2CConfirmSelection` 一起实现（请求-确认对不拆阶段），含包侧校验链（2.2b 第 1-8 项）、`try/catch Throwable`、速率限制。
5. **`/polymorph conflicts` + `/polymorph select <n>` 命令**（从阶段 D 提前）——阶段 B 必须有触发入口，否则代码是死的、无法行为验收。这段代码阶段 D 本来也要写，不是额外成本。
   - **必须配 `CandidateSnapshot`（每玩家最近一次非空候选快照），否则该入口走不通**：`MITEContainerCrafting.onContainerClosed` 会 `clearCrafting()` 并把 `craft_matrix` 全部槽位 `dropPlayerItem`（`ContainerPlayer` 不 override，2x2 同此），而聊天框只能在无 GUI 时打开 → 能打字时矩阵必然为空。redirect 在 `!world.isRemote` 时写快照、**空候选不覆盖**，命令活矩阵优先、为空回落快照。详见 `HANDOFF.md §6.0`。
6. `Handlers.PlayerEvent.onPlayerLoggedOut` 清理。
7. 验收：`./gradlew build` + **用命令端到端跑通选择往返**（含结果槽强制刷新、连续合成不掉选择）+ 交叉审核。

### 阶段 C：客户端 UI

**前置闸门（已决定）**：阶段 B 的**实机行为验收必须先通过**才开工本阶段的代码实现。UI 建在未验证的 redirect 核心上返工成本高。任务书见 `task-phase-c.md`。

1. `ClientSelectionState`：本地枚举候选。`ClientSelectionBridge` 共通接口接线（`S2CConfirmSelection.apply()` 不得直接引用客户端类型，见 §4b 第 3 条）。
2. `SelectorRenderer`（普通静态类，非 mixin）：按钮 + 候选条（**每页 9 项 + 左右箭头分页，非滚动裁剪**）+ 高亮 + tooltip，纯代码绘制，严格遵守 GL 进出序列。结果槽坐标**动态定位**（见 §3「结果槽屏幕坐标」）。
   - **只能用 ASCII 字面量**：dev 资源缓存缺整个 `font/` 目录，CJK codepoint 会撞 256 长 `charWidth` 数组抛 AIOOBE（`build.gradle:75-82` 注释已实证）。中文文案留到阶段 D 且**无法在 dev 验收**。
3. `GuiContainerMixin` 单点 TAIL 转发 + 三方法点击吞噬闩锁（**复位放 `initGui` TAIL**）+ `@Shadow guiLeft/guiTop` 传参 + `GuiScreenMixin` 滚轮（**守卫指针在候选栏内**）。
4. 客户端收到 `S2CConfirmSelection` 后强制刷新本地结果槽；**乐观更新 + 拒绝回滚**（`recipeIndex == -1` 哨兵，见 §7 结案项）。
5. `Handlers.Connection.onClientQuit` 清理 —— 监听 `IConnectionListener`（四方法均 `default`，只 override `onClientQuit`），因参数是客户端类型 `NetClientHandler`，**注册必须放 `PolymorphClient`**。
6. **EMI 集成**（软依赖）：`EmiRecipeFillerMixin` 挂 `EmiRecipeFiller.performFill`，按输出指纹认领候选。完整规格与 5 项验收见 `08-emi-integration.md`。前置：`build.gradle` 加 EMI `compileOnly` + `localRuntime`（当前 `run/mods/` 为空，EMI 集成无法验收）。
7. 验收：`./gradlew build` + 客户端实机 + 专用服冒烟 + `08-emi-integration.md §4` 五项 EMI 验收 + 交叉审核（GL 状态泄漏、点击边界、侧别隔离）。

### 阶段 D：打磨（可选）
1. 本地化 JSON（en_US / zh_CN）。
2. 自带贴图替换纯代码绘制。
3. 右键选择输出（`mouseClicked` 已带 button 参数，低成本）。
4. 客户端配置项。

每阶段结束：`./gradlew build` + 派 `polymorph.port-reviewer`（Claude 家族）交叉审核，主代理汇总后统一落地修改。

### 测试策略：明确豁免 80% 覆盖率（已决定）

项目 `./gradlew build` 报 `:test NO-SOURCE`，与通用规则的 80% 覆盖率要求冲突。**决定：以「字节码复验 + 实机验收」替代覆盖率闸门，不搭测试框架。**

理由：本 mod 整个表面与游戏 jar 字节码耦合（`CraftingManager` / `MITEContainerCrafting` / `GuiContainer` / RIC 网络层），单测需重度 mock 这些类，极易 mock 到失真——测试通过而实际行为错，比没有测试更危险。已实施的替代保障：每条 API 断言对权威 jar `javap` 逐条复验（见 `05/06/07-*-verified.md`）、三维度交叉审核、阶段验收含实机跑通。

此豁免为本项目专属，不推广。

---

## 6. 已知风险台账

| 级别 | 风险 | 缓解 |
|---|---|---|
| BLOCKER | 包处理异常 → 单人/局域网主机（`MemoryConnection`）`ReportedException` **崩游戏**；且异常表只捕 `Exception`，抛 `Error` 无条件穿透 | `apply()`/`readPacket()` 整体 `try/catch Throwable` |
| BLOCKER | S2C 侧同理：`NetClientHandler.processReadPackets` **无异常表**，客户端异常直接穿透 | 客户端 `apply()` 同样 `catch Throwable` |
| MAJOR | 专用服上畸形包不崩服，但会 `kickPlayerFromServer("Internal server error")` + 刷 WARN 日志 | 同上，`catch Throwable` 后静默返回 |
| MAJOR | `@Redirect` 不调原版 → `repair_fail_condition` 重置丢失 → 结果槽挂上不消失的假"技能不足"提示 | handler 第一步无条件先调原版（§2.3b） |
| BLOCKER | 无速率限制 → 主线程 CPU DoS | 每玩家每 tick 限 1-2 包 + 幂等短路 |
| BLOCKER | 全局索引静默错位（排序非全序 + 插入顺序敏感），`matches()` 复验对此盲 | C2S 带输出指纹，不一致显式拒绝 |
| BLOCKER | 结果槽切换被 `haveEquivalentItemStacks` 静默跳过 | 置 `previous_crafting_result = null` |
| BLOCKER | 服务端不增量同步 `SlotCrafting`，只改服务端会两端分叉 | S2C 回传选择，客户端本地刷新 |
| BLOCKER | `Gui.drawRect` z 恒为 0 + TAIL 时 depth 已开 → 控件完全不可见 | 绘制前必须 `glDisable(GL_DEPTH_TEST)` |
| MAJOR | 只在包侧校验 → 矩阵变化后产物/消耗错配 = **刷物品** | redirect 侧每次结果槽计算都复验（安全边界在此） |
| MAJOR | 连续合成每次跳回默认项（核心体验退化） | 选择持久化 + 每次重新解析，候选非空才回落（§2.2c，对齐原 mod 实现） |
| MAJOR | 只拦 `mouseClicked` → 释放/拖拽泄漏到容器，幽灵槽位操作 | 三方法吞噬闩锁 |
| MAJOR | TAIL 时颜色/贴图绑定未定义 → 文字图标串色 | 进出各 `glColor4f(1,1,1,1)`，drawRect 后重设 blend |
| HIGH | 特殊修理路径（`recipe == null`）无法纳入候选 | 检测到即完全放弃接管（判据可靠性已验证） |
| HIGH | 手工构造 `CraftingResult` 会丢 skillsets → 绕过技能限制 | 必须用 recipe 自己的 `getCraftingResult()` |
| MEDIUM | `canInteractWith` 不验 → 玩家走远/挖掉工作台仍可远程操控 | 包侧校验第 4 项 |
| MEDIUM | 只比 windowId 不安全（小整数循环递增会撞） | 先 `instanceof MITEContainerCrafting`，windowId 仅用于丢陈旧包 |
| ~~MEDIUM~~ | ~~1.6.4 无裁剪机制，滚动列表会画出界~~ **已消解**：改分页后不存在越界（§2.3d 第 5 点） | 每页 9 项 + 左右箭头，只画当前页 |
| MAJOR | **EMI 会 cancel `onGuiClosed`**（打开 EMI 配方屏时）→ 吞噬闩锁带「已吞」状态残留 → 后续点击被静默吞掉 | 闩锁复位以 `initGui` TAIL 为准（`08-emi-integration.md §1 事实 4`） |
| MEDIUM | **EMI 在 `handleMouseInput` HEAD cancellable 注入**，指针在其面板上时先吃掉滚轮 → Polymorph 翻页失效 | 滚轮只在候选栏矩形内响应；分页箭头为主交互（`08-emi-integration.md §1 事实 3`） |
| MEDIUM | EMI 的 `ShapedRecipesMixin` / `ShapelessRecipesMixin` / `IRecipeMixin` 是否改 `matches()` **未验** —— 若改，§2.1 两端枚举一致性前提需重验 | 阶段 C 前抽验这三个 mixin 的注入类型 |
| LOW | EMI 缺席时集成层 mixin apply 失败 → 整个 mod 起不来 | 软依赖：独立 mixin config + 条件加载，`fml.mod.json` 的 `depends` **不含 emi** |
| LOW | dev 资源缓存缺整个 `font/` 目录，CJK 撞 256 长 `charWidth` 数组抛 AIOOBE | 阶段 C 纯 ASCII 字面量；`zh_CN.json` 留阶段 D 且不在 dev 验收 |
| MEDIUM | 第三方 mod 可能也注入 `findMatchingRecipe` / 改注册顺序 | `@Redirect` 限定在 `MITEContainerCrafting` 内，不改全局方法 |
| MEDIUM | 控件可能被 debuff 面板 / professions tooltip 遮挡 | 单点 TAIL + 控件位置避开这些区域（已接受的权衡） |
| LOW | touchscreen 模式下选择器无法点击 | 声明不支持 |
| LOW | 自带贴图缺失触发 `Minecraft.setErrorMessage` | 阶段 A-C 纯代码绘制，贴图延后 |
| LOW | 枚举全部配方比原版首项返回贵。实测 `CraftingManager` 内 `addRecipe`/`addShapelessRecipe` 调用点仅 109 处（含循环注册，实际条数数百量级），全表 `matches()` 成本可忽略 | 矩阵签名未变时不重算（保留即可，非必需） |

---

## 7. 未能确认（需运行期验证）

- ~~Mixin 侧别隔离在 dedicated server 上的行为~~ → **已定论，见 §4b**：HDS jar 与客户端 jar 类集完全相同（差异 0 条），侧别写错不会炸类加载。冒烟测试降级为非闸门项。
- ~~切换配方后 `SlotCrafting.crafting_result_index` 是否需要显式重置~~ → **已结案，不需要显式重置**（阶段 B 字节码逐行核实）。完整链条：
  1. 我方置 `previous_crafting_result = null`
  2. `CraftingResult.haveEquivalentItemStacks` 必然返 false。该方法 offset 0-17 对**两个**参数各有 `ifnonnull` 兜底（null → 压 `aconst_null` 再交给 `areItemStacksEqual`），传 null **不会 NPE**
  3. `MITEContainerCrafting.onCraftMatrixChanged` offset 36 `ifne 58` 因此不跳过，`SlotCrafting.setInitialItemStack` 被调用
  4. `setInitialItemStack` offset 2-5 先把 `crafting_result` 换成新的 `current_crafting_result`；offset 108-126 传给 `setCraftingResultIndex` 的 int 是 `player.getMinCraftingQuality(新 item, 新 applicable_skillsets).ordinal()`——**从新结果全新计算，不沿用旧 index**
  5. `setCraftingResultIndex` offset 29-43 再用 `MathHelper.clamp_int` 夹到 `[getMinCraftingResultIndex, getMaxCraftingResultIndex]`，两个边界均由新 `crafting_result` 现算

  故越界与品质错位均不可能发生。注意此结论**依赖** §2.4 的置 null 动作：若哪天去掉它，`setInitialItemStack` 在输出 ItemStack 相同时不会被调用，index 就会滞留。两者是绑定的。
- `drawItemStackTooltip(ItemStack,int,int,Slot)` 对 `slot == null` 是否全路径 null 安全。3 参重载确实传 `aconst_null`（已验证），但未逐行核对 4 参版本内部每次解引用。原版自身在 `theSlot == null` 时不会走到这里，null 路径可能是冷路径。
- ~~速率限制的具体阈值~~ **已定标，不再是未知项**：`CraftingManager` 内 `addRecipe`/`addShapelessRecipe` 调用点共 **109 处**（含循环注册，实际条数为数百量级）。全表 `matches()` 枚举在主线程的成本可忽略。故速率限制防的不是枚举本身，而是 `onCraftMatrixChanged` 连带开销与日志刷屏——**每玩家每 tick 2 包**足够，无需实测调参。
- MITE 技能 / 品质 / 工作台硬度不影响 `matches()`（已确认），但影响能否拾取。UI 是否应标记"技能不足"待实机确认。
- ~~拒绝路径如何通知客户端回滚乐观更新~~ → **已结案：用 `recipeIndex == -1` 作哨兵表示「清除选择」。**

  `RecipeSelectionHandler.sendCurrentSelection` 在 `current == null` 时静默 return（`:86-88`）。阶段 B 时这只是 LOW（客户端无乐观更新，redirect 每次全量复验），但 §2.3d 第 3 点采纳乐观更新后**成为真缺陷**：拒绝路径无回滚包，客户端乐观值永久粘住，UI 与服务端真值长期不一致。

  线协议可行性已 javap 复验：RIC `PacketByteBuf$1.writeVarInt` 用 `iushr`（无符号右移），`-1` 编 5 字节正常终止；`PacketByteBuf$2.readVarInt` 在 `numRead > 5` 才抛 `VarInt too big`，故恰好 5 字节可读回，`-1` **可无损往返**。C2S 侧已有 `recipeIndex < 0` 边界守卫（`RecipeSelectionHandler:34`），哨兵只用于 S2C 方向，不影响入向校验。
- 第三方 mod 是否真的存在客户端专属或服务端专属的配方注册路径。FML 事件模型不阻止（`fml.mod.json` 的 `environment` 可为 `client`/`server`），但当前无样本举证。指纹方案已覆盖该风险。

---

## 8. 熔炉裁剪的补充依据

原生 `FurnaceRecipes` 无冲突已验证（`HashMap<Integer,ItemStack>`，`addSmelting` 用 `Map.put`，`getSmeltingResult` 用 `Map.get` 单值返回）。

但 RIC 开了一条**确实可产生冲突**的旁路：`SmeltingHandler.match()` 用 `findFirst()` 遍历 `specialRecipes` 这个 `ArrayList`，多个 mod 各自注册后完全可能对同一输入都返回非 null。

即便如此，不移植熔炉仍然合理，理由比"原生无冲突"更强：

1. **无处安放选择上下文**。`getSmeltingResult(ItemStack, int)` 签名不含玩家/方块，`TileEntityFurnace` 也没有选择字段，要接管必须新增可持久化状态——而本计划明确不做持久化。
2. **两处独立 `match()` 调用必须同步选中同一条**。产物在 `FurnaceRecipesMixin`，消耗量在 `TileEntityFurnaceMixin`。只接管一处会让产物与消耗量错配，等于刷物品。
3. `registerSpecial` 默认带热量门槛，进一步压低实际重叠概率。
