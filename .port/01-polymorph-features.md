# Polymorph Plus 26.1.2 功能面与内部数据流

> 调查范围：`polymorph_plus-26.1.2/common/src/main/java`、`fabric/src/main/java`。  
> 排除：`neoforge/`、`conflict-tester/`。  
> 状态标记：**已验证**表示有当前源码或 MITE jar 证据；**未能确认**表示指定范围内没有调用链或实现证据。

## 1. Mod 解决的问题

### 1.1 核心问题

多个 mod 可能注册输入完全相同、输出不同的配方。原版配方管理器通常只返回第一条匹配项，其他输出无法正常选择。

Polymorph 的处理方式：

1. 查询输入对应的**全部匹配配方**。
2. 为每条配方计算输出。
3. 记录当前选中配方。
4. 在结果槽上方显示选择按钮。
5. 展开横向输出列表，让玩家选择目标输出。
6. 后续配方查询返回玩家或方块实体当前选中的配方，而不是固定返回第一条。

核心选择逻辑位于：

- `common/.../capability/AbstractRecipeData.java:68-122`
- `common/.../PolymorphRecipeManager.java:17-48`

当前选择失效或不存在时，自动回落到第一条匹配配方：

```java
// AbstractRecipeData.java:117-121
if (selected == null) {
  selected = firstResult;
  this.setSelectedRecipe(selected);
}
this.updateRecipesList(recipesList);
return selected;
```

UI 最多接收 15 个输出，包括当前选择，即使它落在前 15 项以外：

- `AbstractRecipeData.java:112-114`

### 1.2 用户可见行为

| 场景 | 实际体验 | 状态 |
|---|---|---|
| 工作台 3x3 | 输入存在多个合成结果时，结果槽上方出现 16×16 选择按钮。点击展开输出条；点目标物品后服务器重算结果槽。 | **已验证** |
| 玩家背包 2x2 | 与工作台相同。默认 widget 会寻找 `ResultContainer` 结果槽；`MixinCraftingMenu` 统一接管工作台合成，Fabric QuickBench 兼容 mixin 另覆盖 `InventoryMenu`。 | **已验证** |
| 熔炉、烟熏炉、高炉 | 结果槽上方出现选择器。选择存于对应 `AbstractFurnaceBlockEntity`；只检测输入槽 0。多人同时查看同一方块时共享选择。 | **已验证** |
| 锻造台 | 读取全部 smithing 匹配项，使用玩家数据选择其中一项；选择后调用 `createResult()`，广播槽变化，并发空包刷新客户端盔甲架预览。 | **已验证** |
| Crafter | 选择存于 Crafter 方块实体，所有查看该方块的玩家共享。选择后逐个调用菜单私有 `refreshRecipeResult()` 并广播槽变化；自动制作时也通过 RecipeManager 上下文返回所选配方。 | **已验证** |
| JEI 配方转移 | 客户端先暂存目标配方 ID；JEI 服务端完成物品转移后发送握手空包；客户端收到后再选择暂存 ID，避免选择早于输入槽更新。 | **已验证** |
| EMI/REI 转移 | EMI 在 `performFill` 开始时直接选择 backing recipe；REI 在自动合成按钮 lambda 开始时直接选择 display ID。 | **已验证** |

Widget 注册规则见 `common/.../client/PolymorphWidgetsImpl.java:35-71`：

- `SmithingMenu`：结果槽索引 3。
- `AbstractFurnaceMenu`：结果槽索引 2。
- `CrafterMenu`：寻找 `NonInteractiveResultSlot`。
- 其他菜单：寻找容器为 `ResultContainer` 的槽，因此覆盖工作台和玩家 2x2。

## 2. 服务端数据模型

### 2.1 `IRecipeData<E>`

文件：`common/.../api/common/capability/IRecipeData.java:33-69`

统一契约：

- 根据输入选择配方：`getRecipe(...)`
- 读取或修改当前选择。
- 保存客户端可展示的 `SortedSet<IRecipePair>`。
- 管理查看方块界面的 `ServerPlayer` 监听者。
- 向监听者广播列表。
- 提供 owner。
- 提供 `readNBT/writeNBT` 持久化入口。

`IRecipePair` 是 UI DTO：配方 ID + 输出 `ItemStack`。

### 2.2 `AbstractRecipeData<E>`

文件：`common/.../capability/AbstractRecipeData.java:50-212`

实例状态：

```text
owner             所属 Player 或 BlockEntity
selectedRecipe    当前实际选择
loadedRecipe      从 NBT 延迟恢复的配方 ID
recipesList       排序后的 UI 输出列表
recipeCache       每实例 10 项输入缓存
listeners         UUID -> ServerPlayer
```

查询流程：

1. 调用者已提供匹配列表时直接使用；否则从 `RecipeCache` 查询，见 `:68-71`。
2. 无配方时清空 UI 列表并返回 `null`，见 `:73-76`。
3. 首次查询时将 `loadedRecipe` 解析成当前 `RecipeHolder`，随后清空延迟字段，见 `:79-82`。
4. 遍历全部配方并取得 `getResultItem()`。
5. 空输出或 `CustomRecipe` 则实际调用 `assemble()` 计算输出，见 `:87-95`。
6. 丢弃最终输出为空的配方。
7. 找到与旧选择 ID 相同的条目。
8. 构建最多 15 项的 `RecipePair` 集合。
9. 旧选择不再匹配时选择第一条。
10. 保存列表并向监听者发送 `SPacketRecipesList`。

持久化格式只有一个字段：

```nbt
SelectedRecipe: "namespace:path"
```

见 `AbstractRecipeData.java:196-211`。

### 2.3 `PlayerRecipeData`

文件：`common/.../capability/PlayerRecipeData.java:39-137`

职责：

- 玩家 2x2、工作台、锻造台等“跟玩家走”的选择状态。
- 临时记录触发查询的 `containerMenu`，避免其他后台配方查询污染当前 UI。
- 同一游戏 tick 内缓存真正选择，处理 crafting remainder 导致的重复查询。
- 选择或查询完成后向该玩家发送同步包。

生命周期：

- Fabric 通过 CCA 给每个 `Player` 附加 `PlayerRecipeDataComponent`：
  `fabric/.../PolymorphFabricComponents.java:84-87`。
- 实例与玩家实体生命周期相同。
- 查询前 `PolymorphRecipeManager.getPlayerRecipe()` 写入当前 menu，见
  `common/.../PolymorphRecipeManager.java:17-27`。
- 查询后清除 menu，见 `PlayerRecipeData.java:67-70`。
- `selectRecipe()` 清空 tick 缓存并发送 `SPacketPlayerRecipeSync`，见 `:89-104`。

### 2.4 `AbstractBlockEntityRecipeData`

文件：`common/.../capability/AbstractBlockEntityRecipeData.java:26-78`

职责：

- 为熔炉、Crafter 等方块实体提供共享选择。
- 抽象 `getInput()`。
- 当至少有一名 GUI 监听者时，检查输入从非空变为空，并主动向客户端发送空列表。

监听机制：

- 打开持久 widget 时客户端发 `CPacketBlockEntityListener(true)`。
- 服务端 `BlockEntityTicker` 将方块加入全局表并登记玩家。
- 每个服务端世界每 5 tick 调用一次 `tick()`：
  `common/.../PolymorphCommonEvents.java:31-35`。
- 关闭界面或断线时移除监听者。
- 无监听者时不再保留于 ticker 表。

### 2.5 `FurnaceRecipeData`

文件：`common/.../capability/FurnaceRecipeData.java:25-40`

- owner：`AbstractFurnaceBlockEntity`，因此覆盖熔炉、高炉、烟熏炉。
- `getInput()` 只返回槽 0。
- 使用 accessor 检查炉子内部 `items` 是否已初始化。
- 燃料槽和输出槽不参与“输入为空”判定。

Fabric 实际注册的是功能等价的 `FurnaceRecipeDataComponent`：

- `fabric/.../components/PolymorphFabricComponents.java:63-69`

### 2.6 `CrafterRecipeData`

文件：`common/.../capability/CrafterRecipeData.java:12-35`

- owner：`CrafterBlockEntity`。
- 输入为完整 Crafter items 列表。
- 用户改变选择后，遍历所有监听玩家。
- 对正在查看 `CrafterMenu` 的玩家调用私有 `refreshRecipeResult()`，再 `broadcastChanges()`。
- 这样预览槽立即反映新配方。

### 2.7 `RecipeCache`

文件：`common/.../capability/RecipeCache.java:16-144`

每个 `AbstractRecipeData` 创建一个容量 10 的缓存：

```java
// AbstractRecipeData.java:60-64
this.recipeCache = new RecipeCache(10);
```

作用：

- 避免每次结果槽刷新都扫描全部配方。
- key 是每个输入槽 `count=1` 的 ItemStack 副本。
- 用 `ItemStack.isSameItemSameComponents` 比较物品和 Data Components。
- 合成输入额外比较 width/height。
- 命中项移到数组头部，形成 MRU/LRU 风格。
- RecipeManager 实例变化时清空缓存，适配 datapack reload。
- 空输入直接返回空列表。

### 2.8 持久化的实际状态

**高严重度发现：Fabric 26.1.2 实际没有持久化所选配方。**

`AbstractRecipeData` 虽实现 `readNBT/writeNBT`，但 Fabric CCA 桥接方法为空：

```java
// fabric/.../AbstractBlockEntityRecipeDataComponent.java:33-42
// ... selection state persists for the live session but
// is not serialized across world save. Tracked as KNOWN-ISSUE.
public void readData(ValueInput readView) {}
public void writeData(ValueOutput writeView) {}
```

`PlayerRecipeDataComponent.java:32-39` 同样为空。`WrappedRecipeDataComponent.java:35-42` 也为空。

因此：

- **已验证**：选择在当前实体/方块实例存活期间保留。
- **已验证**：重载世界或重建实体后丢失。
- `SelectedRecipe` NBT 代码是设计接口，不是当前 Fabric 实际持久化路径。

## 3. 网络层

Fabric 注册位置：

- 服务端 payload：`fabric/.../PolymorphFabricMod.java:53-74`
- 客户端 receiver：`fabric/.../PolymorphFabricClientMod.java:35-54`
- C2S handler 被调度到服务端主线程，S2C handler 被调度到客户端主线程。

### 3.1 包清单

| 包 | 方向 | 负载 | 触发时机 | 接收动作 |
|---|---|---|---|---|
| `CPacketPlayerRecipeSelection` | C2S | `ResourceLocation recipe` | 工作台、玩家 2x2、锻造台选择输出 | 查 ID；更新玩家选择；调用兼容模块；`slotsChanged`。若为 `ItemCombinerMenu`，额外 `createResult`、广播并发送预览刷新包。 |
| `CPacketPersistentRecipeSelection` | C2S | `ResourceLocation recipe` | 熔炉或 Crafter 选择输出 | 从当前 menu 解析方块数据；更新方块选择；调用兼容模块。 |
| `CPacketBlockEntityListener` | C2S | `boolean add` | 打开/关闭熔炉或 Crafter widget | `add=true` 登记监听与 ticker，并立即发送当前列表；`false` 从所有 ticker 条目移除玩家。 |
| `SPacketRecipesList` | S2C | optional 集合 `{recipeId, output}` + optional selected ID | 数据列表改变、打开方块 GUI、无锻造匹配时 | 更新当前 widget；widget 尚未创建则存入 `RecipesWidget.pendingData`。 |
| `SPacketPlayerRecipeSync` | S2C | 同上 | 玩家数据查询完成或用户选择配方 | 更新客户端玩家 `IPlayerRecipeData`，将 selected ID 解析为本地 RecipeHolder。 |
| `SPacketHighlightRecipe` | S2C | recipe ID | 兼容模块要求突出某配方 | 调用当前 widget 的 `highlightRecipe()`。指定范围内未发现直接发送者。 |
| `SPacketUpdatePreview` | S2C | 空 | 锻造台服务端重算后 | 若当前为 `SmithingScreen`，调用私有 `updateArmorStandPreview(slot3 item)`。 |
| `SPacketRecipeHandshake` | S2C | 空 | JEI 服务端配方转移处理完毕 | 读取客户端暂存的 JEI 配方 ID，调用当前 widget 选择，再清除暂存值。 |

客户端包动作集中在：

- `common/.../network/server/ClientPacketHandler.java:39-99`

### 3.2 `SPacketRecipeHandshake` 完整流程

1. JEI 客户端调用 `RecipeTransferUtil.transferRecipe`。
2. `MixinRecipeTransferUtil` 在方法 HEAD 读取 `RecipeHolder.id()`，保存到静态 `RecipeTransfer.transfer`：
   `common/.../mixin/integration/jei/MixinRecipeTransferUtil.java:18-30`。
3. JEI 正常发送自己的配方转移包。
4. 服务端 `PacketRecipeTransfer.process` 完成后，`MixinPacketRecipeTransfer` 在 TAIL 发送空的 `SPacketRecipeHandshake`：
   `common/.../mixin/integration/jei/MixinPacketRecipeTransfer.java:14-20`。
5. 客户端主线程收到握手。
6. `ClientPacketHandler.handle()` 获取当前 widget 和暂存 ID。
7. 两者均存在时调用 `widget.selectRecipe(id)`，产生正常 Polymorph C2S 选择包。
8. `RecipeTransfer.enqueueTransfer(null)` 清除暂存。

握手不是登录协议，也不交换版本；它只是 JEI 转移完成确认。

## 4. 客户端 UI

### 4.1 `RecipesWidget`

文件：`common/.../client/RecipesWidget.java:35-85`

全局当前界面控制器：

- `widget`：当前容器的具体 widget。
- `lastScreen`：避免同一 screen 重复创建。
- `pendingData`：网络列表早于 screen 初始化到达时暂存。

创建 Persistent widget 时发送 listener add；清理时发送 listener remove。

### 4.2 `AbstractRecipesWidget`

文件：`common/.../api/client/base/AbstractRecipesWidget.java:34-162`

相对结果槽坐标：

```text
打开按钮：
x = screenLeft + resultSlot.x
y = screenTop  + resultSlot.y - 22
尺寸 16×16

输出选择条锚点：
x = screenLeft + resultSlot.x - 4
y = screenTop  + resultSlot.y - 48
```

来源：

- `BUTTON_X_OFFSET=0`
- `BUTTON_Y_OFFSET=-22`
- `WIDGET_X_OFFSET=-4`
- `WIDGET_Y_OFFSET=-26`
- 选择条 y 是 `resultSlot.y - 22 - 26`

行为：

- 可选配方数量大于 1 才显示打开按钮。
- 打开按钮切换 `selectionWidget.active`。
- 选择输出后关闭面板。
- 面板打开时点击外部会关闭，并吞掉该点击。
- 只有面板打开时才转交滚轮事件。
- 所选输出使用 `CURRENT_OUTPUT` 贴图组，其他使用 `OUTPUT` 贴图组。

### 4.3 `SelectionWidget`

文件：`common/.../widgets/children/SelectionWidget.java:37-280`

布局：

- 每个输出按钮 25×25。
- 最多同时显示 9 项。
- 横向居中于锚点。
- 偶数项时额外右移 13 像素以实现半格居中。
- 超过 9 项显示左右 5×25 像素箭头。
- 箭头与按钮间距 1 像素。
- 不可滚动方向以半透明白色绘制。

滚动：

- `maxScroll = size - 9`。
- 滚轮或左右箭头每次移动一个配方。
- 当前实现 `scrollY > 0` 会令 `scrollOffset++`，即向列表后部移动。
- 新列表到达时滚动位置归零。
- 隐藏项移至极小坐标并置 `visible=false`。

交互：

- hover 时记录按钮并在 z=501 显示物品 tooltip。
- 左键和右键均可选择输出，见 `OutputWidget.java:91-94`。
- 点击输出执行回调 `onSelect(recipeId)`。
- 服务端选中项以另一套贴图高亮。

### 4.4 `OutputWidget`

文件：`common/.../widgets/children/OutputWidget.java:33-95`

- 25×25。
- 物品在按钮内偏移 `(4,4)` 绘制。
- 绘制数量/耐久装饰。
- 普通/当前选择各有 normal 与 focused 贴图。
- item z=700，按钮背景 z=600。
- 保存配方 ID，点击时不依赖输出物品反查配方。

### 4.5 `OpenSelectionButton`

文件：`common/.../widgets/children/OpenSelectionButton.java:28-55`

- `ImageButton`，16×16。
- 每帧根据容器 `leftPos/topPos` 重算绝对坐标，因此 GUI resize 后仍跟随结果槽。
- 当前 onPress 只切换选择条开关。

### 4.6 `TutorialOverlay` 与固定面板配置

文件：`common/.../client/TutorialOverlay.java:17-123`

设计了四步首次使用教程：

1. `conflict`：按钮右侧，提示点击箭头。
2. `select`：选择条打开后，提示点击输出。
3. `pin`：提示右键箭头固定。
4. `scroll`：可滚动时提示滚轮或侧箭头。

气泡：

- 最大文字宽 150。
- padding 4。
- 背景 `0xEE101010`。
- 黄色 1px 边框 `0xFFFFD000`。
- 白字。
- 每步 8 秒自动推进。

**高严重度发现：教程和 pin 功能当前没有接入 UI。**

全范围搜索只有类本身和配置 getter/setter；`AbstractRecipesWidget`、`SelectionWidget`、`OpenSelectionButton` 均未调用 `TutorialOverlay` 或 `PolymorphClientConfig.isPinSelector()`。因此：

- 教程实际不会渲染。
- 右键打开按钮不会固定面板，只执行与左键相同的 toggle。
- “点击外部保持固定”未实现。
- `en_us.json` 中“More than 7 conflicts”与代码 `MAX_VISIBLE=9` 不一致。

### 4.7 贴图资源

全部位于 `common/src/main/resources/assets`：

| 路径 | 尺寸 |
|---|---:|
| `assets/polymorph_plus/textures/gui/sprites/current_output.png` | 25×25 |
| `assets/polymorph_plus/textures/gui/sprites/current_output_highlighted.png` | 25×25 |
| `assets/polymorph_plus/textures/gui/sprites/output_button.png` | 25×25 |
| `assets/polymorph_plus/textures/gui/sprites/output_button_highlighted.png` | 25×25 |
| `assets/polymorph_plus/textures/gui/sprites/selector_button.png` | 16×16 |
| `assets/polymorph_plus/textures/gui/sprites/selector_button_highlighted.png` | 16×16 |
| `assets/polymorph_plus/polymorph_plus_icon.png` | 读取范围内的额外 PNG；mod 图标，不参与选择器 UI |

尺寸通过 `file <png>` 验证。前六张分别匹配 `OUTPUT`、`CURRENT_OUTPUT`、`SELECTOR` 的 normal/focused 状态。

## 5. Mixin

### 5.1 Common core

| Mixin | 目标/方法/注入点 | 行为与原因 |
|---|---|---|
| `AccessorAbstractFurnaceBlockEntity` | `AbstractFurnaceBlockEntity.items` accessor | 判断炉子物品列表是否初始化，供 `FurnaceRecipeData.getInput()` 使用。 |
| `AccessorCrafterMenu` | `CrafterMenu.refreshRecipeResult()` invoker | 用户选择 Crafter 配方后强制重算预览。 |
| `AccessorRecipeManager` | `RecipeManager.recipes` accessor | 暴露 `RecipeMap`。指定范围内未发现使用点。 |
| `AccessorSmithingScreen` | `SmithingScreen.updateArmorStandPreview(ItemStack)` invoker | 收到预览刷新包后更新客户端模型。 |
| `MixinCraftingMenu` | `CraftingMenu.slotChangedCraftingGrid`；Redirect `RecipeManager.getRecipeFor(..., lastRecipe)` | 将原版“取单个配方”替换为 `getPlayerRecipe`，覆盖工作台合成结果计算。`MixinCraftingMenu.java:42-54`。 |
| `MixinCrafterMenu` | `refreshRecipeResult` HEAD/TAIL | 调用期间把 Crafter BE 写入 RecipeManager context，结束后清空。使 Crafter GUI 查询能被 `MixinRecipeManager` 识别。 |
| `MixinLevelChunk` | `BoundTickingBlockEntity.tick`；在 BE ticker 调用前/后 | 方块实体 tick 期间设置/清除 RecipeManager context。覆盖熔炉实际生产和 Crafter BE tick。 |
| `MixinServerLevel` | `tickBlock`；`BlockState.tick` 前/后 | scheduled/random block tick 期间设置当前位置方块实体上下文，补足不经过 BE ticker 的查询路径。 |
| `MixinRecipeManager` | 两个 `getRecipeFor` overload，HEAD cancellable，priority 900 | 当 context 是有 Polymorph 数据的 BE 时，改由 Polymorph 选择；成功时取消原方法并返回所选项。 |
| `MixinRecipeCache` | 原版 `RecipeCache.get`，调用 `validateRecipeManager` 后 | 强制调用 `compute()`，绕过原版“输入相同直接返回缓存第一项”；否则改变 Polymorph 选择后 Crafter 仍可能得到旧结果。 |
| `MixinSmithingMenu` | `createResult` 两个 `@ModifyVariable` | 保存完整匹配列表；空列表时清客户端 UI；随后把原版选中的条目替换为玩家选择。 |
| `MixinPolymorphApi` | `PolymorphApi.getInstance` HEAD cancellable，`remap=false` | 返回 common 实现单例。 |
| `MixinPolymorphWidgets` | `PolymorphWidgets.getInstance` HEAD cancellable，`remap=false` | 返回客户端 widget 实现单例。 |

### 5.2 `MixinRecipeManager` 如何接管查找

关键路径：

```text
方块 tick / Crafter preview 开始
  -> IRecipeContext.context = 当前 BlockEntity
  -> 原版代码调用 RecipeManager.getRecipeFor(...)
  -> MixinRecipeManager HEAD 检查 context
  -> 获取该 BE 的 IRecipeData
  -> PolymorphRecipeManager.getBlockEntityRecipe(...)
  -> AbstractRecipeData.getRecipe(...)
  -> 扫描所有匹配配方并返回 selectedRecipe
  -> cb.setReturnValue(Optional.of(recipe))
  -> 原版 getRecipeFor 被取消
  -> tick / preview 结束后 context = null
```

注入只在：

- context 是 `BlockEntity`
- 该方块存在 Polymorph recipe data
- Polymorph 找到非空配方

三个条件都成立时取消原方法。否则原版继续执行。见：

- `common/.../mixin/core/MixinRecipeManager.java:39-95`

两个 overload 都必须拦截：

- 4 参数 overload：一般配方路径。
- 3 参数 overload：MC 26.x Crafter 的 `CrafterBlock.getPotentialResults -> RecipeCache.compute` 路径，源码注释见 `:64-70`。

这是一种全局可变 context，非 `ThreadLocal`。代码依靠服务端配方查询主要在主线程且严格 HEAD/TAIL 配对；异常中断时没有 `finally` 清理，是残余风险。

### 5.3 Fabric core 与兼容 mixin

| Mixin | 目标/注入点 | 行为 |
|---|---|---|
| `AccessorAbstractContainerScreen` | `AbstractContainerScreen.leftPos/topPos` accessor | Fabric 平台层取得 GUI 原点。 |
| `MixinServerPlayer` | `ServerPlayer.openMenu` RETURN | 菜单成功打开后调用 `PolymorphCommonEvents.openContainer`，供兼容模块处理。 |
| QuickBench `MixinCraftingMenu` | `CraftingMenu.slotsChanged` HEAD/RETURN，priority 2000 | 服务端调用期间把 player 放入静态 `PlayerHolder`，结束后清除。 |
| QuickBench `MixinInventoryMenu` | `InventoryMenu.slotsChanged` HEAD/RETURN | 同上，覆盖玩家 2x2。 |
| QuickBench `MixinQuickBench` | 目标 `tfar.fastbench.MixinHooks` | 类存在，但所有注入代码已注释；当前不产生行为。 |
| REI `MixinInternalWidgets` | `lambda$createAutoCraftingButtonWidget$0` HEAD，`remap=false` | 自动合成前取 display ID 并调用 `RecipeTransfer.selectRecipe`。 |

`fabric/.../mixin/PlayerHolder.java` 是兼容辅助静态容器，不是 mixin。

### 5.4 Common integration mixin

虽然不在 `common/mixin/core`，但属于指定 common 范围：

- JEI `MixinRecipeTransferUtil`：客户端转移开始时暂存配方 ID。
- JEI `MixinPacketRecipeTransfer`：服务端转移结束时发 handshake。
- EMI `MixinEmiRecipeFiller`：`performFill` HEAD 直接选择 backing recipe。

## 6. 配置与命令

### 6.1 `PolymorphClientConfig`

文件：`common/.../client/PolymorphClientConfig.java:16-87`

路径：

```text
<gameDir>/config/polymorph_plus_client.json
```

字段：

| 字段 | 默认值 | 意图 | 实际接入 |
|---|---:|---|---|
| `pinSelector` | `false` | 固定选择面板 | **未接入** |
| `tutorialStep` | `0` | 0..4 的教程进度；4 表示完成 | `TutorialOverlay` 可读写，但 overlay 本身**未接入渲染** |

加载/保存异常全部静默忽略。保存时覆写整个 JSON。

### 6.2 `PolymorphCommands`

文件：`common/.../server/PolymorphCommands.java:54-162`

命令：

```text
/polymorph conflicts
```

要求权限等级 2。

行为：

1. 异步扫描 crafting、smelting、blasting、smoking、smithing。
2. 使用 wrapper 比较配方输入是否冲突。
3. 跳过 `CustomRecipe`，但在报告末列出。
4. 每类输出冲突组。
5. 有冲突时写：
   `<gameDir>/logs/polymorph-conflicts.log`
6. 向命令源广播开始和完成消息。

注意：本地化文案说 `logs/conflicts.log`，实际代码写 `logs/polymorph-conflicts.log`，见命令 `:81` 与语言文件第 3 行。

## 7. `en_us.json` 全部本地化

文件：`common/src/main/resources/assets/polymorph_plus/lang/en_us.json`

| Key | 文案 |
|---|---|
| `commands.polymorph.conflicts.starting` | `Searching for recipe conflicts...` |
| `commands.polymorph.conflicts.success` | `Found %d potential conflicts. Check logs/conflicts.log for more details.` |
| `polymorph.networking.failed` | `Polymorph Networking Failure: %s` |
| `polymorph_plus.tutorial.conflict` | `Recipe conflict! Click the arrow to choose.` |
| `polymorph_plus.tutorial.select` | `Click an output to switch the recipe.` |
| `polymorph_plus.tutorial.pin` | `Tip: right-click the arrow to pin the panel open.` |
| `polymorph_plus.tutorial.scroll` | `More than 7 conflicts! Scroll or click the side arrows to browse them.` |

## 8. 1.21/26.x 平台特有代码：移植时可丢弃或替换

### 8.1 可直接丢弃

- Fabric CCA：
  `fabric/.../common/components/*`
  中的 `ComponentKey`、`ComponentRegistry`、`BlockComponentInitializer`、`EntityComponentInitializer`、`ValueInput/ValueOutput`。
  MITE 端可直接在玩家/TileEntity mixin 字段或弱映射中持有数据。
- `CustomPacketPayload`、`StreamCodec`、`ByteBufCodecs`、`PayloadTypeRegistry`。
  FishModLoader 应改成其自定义包通道。
- `DataComponent` 比较语义：
  `ItemStack.isSameItemSameComponents`。
  1.6.4 应换成 item ID、damage、NBT 的等价比较。
- `HolderLookup.Provider`、`RegistryAccess`、`RecipeHolder`、`RecipeInput`、`RecipeMap`。
  1.6.4 直接使用 `IRecipe`、`InventoryCrafting`、配方列表和字符串/自建 ID。
- `ResourceLocation.fromNamespaceAndPath`、26.x `Identifier` 重命名差异。
- `Crafter` 全部代码。MITE jar 中没有 Crafter 类。
- `SmithingMenu/SmithingScreen` 全部代码。MITE jar 中没有 Smithing 类。
- JEI、EMI、REI、QuickBench 26.x 兼容 mixin，除非 MITE 环境另有对应 mod。

### 8.2 应保留语义但重写实现

- “输入 -> 所有匹配配方 -> 当前选择”数据模型。
- 玩家选择和 TileEntity 选择分离。
- 工作台/玩家 2x2 的结果槽刷新拦截。
- 熔炉结果选择。
- C2S 选择包与 S2C 列表同步。
- 选择按钮、输出条、当前项高亮。
- 输入缓存，可按 1.6.4 ItemStack 语义实现。
- 方块 GUI listener，用于打开时初始同步和输入清空时清 UI。
- `SelectedRecipe` 持久化时应自建稳定 recipe ID；1.6.4 `IRecipe` 没有现代 registry ID。

## 9. MITE 1.6.4 Ground Truth

### 9.1 工作台与玩家 2x2

**已验证**：MITE 的两个容器均继承 `MITEContainerCrafting`，是首要移植注入点。

命令：

```text
javap -p -classpath D:/code/polymorph_MITE/FishModLoader/build/tmp/mite-named.jar net.minecraft.inventory.ContainerWorkbench
javap -p -classpath D:/code/polymorph_MITE/FishModLoader/build/tmp/mite-named.jar net.minecraft.inventory.ContainerPlayer
```

原始片段：

```text
public class net.minecraft.inventory.ContainerWorkbench extends net.minecraft.mite.MITEContainerCrafting {
  public int getMatrixSize();
  public void createSlots();
  public boolean isRecipeForbidden(net.minecraft.item.crafting.IRecipe);
}
```

```text
public class net.minecraft.inventory.ContainerPlayer extends net.minecraft.mite.MITEContainerCrafting {
  public int getMatrixSize();
  public void createSlots();
  public boolean isRecipeForbidden(net.minecraft.item.crafting.IRecipe);
}
```

### 9.2 合成管理器

**已验证**：MITE 已将返回类型改为 `CraftingResult`，且显式接收玩家；不能照搬现代 `RecipeManager` mixin。

```text
public net.minecraft.item.crafting.CraftingResult findMatchingRecipe(
  net.minecraft.inventory.InventoryCrafting,
  net.minecraft.world.World,
  net.minecraft.entity.player.EntityPlayer);
public java.util.List getRecipeList();
```

这意味着移植应在 `CraftingManager.findMatchingRecipe` 或 `MITEContainerCrafting` 的结果刷新路径接入，并从 `CraftingResult` 中保留 MITE 技能、品质或限制语义。不能只返回一个现代式 `IRecipe`。

### 9.3 熔炉

**已验证**：

```text
public net.minecraft.item.ItemStack getSmeltingResult(net.minecraft.item.ItemStack, int);
public java.util.Map getSmeltingList();
public boolean doesSmeltingRecipeExistFor(net.minecraft.item.ItemStack);
```

MITE 熔炉映射是 `Map`，并且 `getSmeltingResult` 多一个 `int` 参数。移植时需查清该整数语义后再定义冲突 key；当前报告**未能确认**它是 heat、metadata 还是其他 MITE 参数。

### 9.4 锻造台与 Crafter

命令：

```text
unzip -l .../mite-named.jar | grep -Ei 'Smithing|Crafter'
```

仅出现无关 `MinecraftError.class`。

结论：

- **已验证**：MITE jar 没有现代 Smithing/Crafter 类。
- 这两部分移植可直接删除，不应创建无原版入口的兼容层。

## 10. Review Findings

- **高严重度**：`fabric/.../AbstractBlockEntityRecipeDataComponent.java:33-42`、`PlayerRecipeDataComponent.java:32-39` 持久化为空。当前 Fabric 版选择不会跨世界加载保留。
- **高严重度**：`PolymorphClientConfig.pinSelector` 和整个 `TutorialOverlay` 无调用点。语言文案描述的右键固定与教程不是当前可见行为。
- **中严重度**：`MixinRecipeManager.polymorph$context` 是 RecipeManager 上的普通共享字段，不是 `ThreadLocal`，且清理不在 `finally`。异步/嵌套查询可能串 context。
- **中严重度**：`CPacketPlayerRecipeSelection` 和 `CPacketPersistentRecipeSelection` 只验证配方 ID 存在，未验证该 ID 是否属于当前输入的候选列表。恶意客户端可请求任意已注册配方；后续菜单刷新可能回落，但边界不严谨。
- **低严重度**：成功消息写 `logs/conflicts.log`，实际写 `logs/polymorph-conflicts.log`。
- **低严重度**：教程文案写“More than 7 conflicts”，代码同时可见 9 项。
- **低严重度**：`AccessorRecipeManager` 在指定范围内未使用。
- **信息**：QuickBench `MixinQuickBench` 所有逻辑被注释，实际兼容依赖两个 menu mixin 和静态 `PlayerHolder`。

## 11. 重建所需的最小数据流

```text
输入槽变化
  -> 枚举全部匹配配方
  -> 计算每条非空输出
  -> 若旧选择仍匹配则保留，否则选第一条
  -> 保存 [recipeId, output] 列表
  -> 服务端结果槽使用 selectedRecipe
  -> S2C 同步列表和 selectedRecipe ID
  -> 客户端仅在候选数 > 1 时显示按钮
  -> 玩家选择输出
  -> C2S recipe ID
  -> 服务端验证、更新 owner 数据、重算结果槽
  -> S2C 同步高亮/列表
```

MITE 端应以 `CraftingManager.getRecipeList()` 枚举候选，以 `CraftingResult` 为最终结果载体；现代 CCA、Registry、DataComponent、RecipeHolder 和 Crafter/Smithing 路径均不应进入核心设计。