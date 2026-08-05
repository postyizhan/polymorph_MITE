# R3 交叉审核：网络层安全 / 功能裁剪 / 阶段顺序

审核范围：`.port/PLAN.md` 第 1 节、第 2.1–2.2 节、第 5 节。GUI 渲染细节不在范围内。
所有字节码证据取自 `$(cat /tmp/mitejar.txt)`（扁平命名空间权威 jar），RIC 源码取自 `/tmp/ricsrc`。

---

## 结论摘要

| 级别 | 数量 | 条目 |
|---|---|---|
| BLOCKER | 3 | B-1 包处理异常导致整服崩溃、B-2 全局索引静默错位、B-3 校验链缺 3 项 |
| MAJOR | 4 | M-1 线程模型判断错误、M-2 无速率限制、M-3 tick 内选择缓存缺失、M-4 阶段 B 无法行为验收 |
| MINOR | 4 | N-1 熔炉裁剪理由需修正、N-2 候选上限缺失、N-3 回落规则未成文、N-4 右键选择 |
| 已确认正确 | 6 | 见"已确认"节 |

---

## 1. 网络安全（问题 1）

### BLOCKER B-1 — 一个畸形包可以崩掉专用服

`.port/PLAN.md:3 节 网络：RustedIronCore 封装`

RIC 的注入点不捕获异常：

```java
// /tmp/ricsrc/moddedmite/rustedironcore/mixin/network/NetServerHandlerMixin.java:26-34
@Inject(method = "handleCustomPayload", at = @At("RETURN"))
private void handleCustomPayload(Packet250CustomPayload payload, CallbackInfo ci) {
    ...
    Packet packet = packetSupplier.readPacket(PacketByteBuf.in(new DataInputStream(new ByteArrayInputStream(payload.data))));
    packet.apply(this.playerEntity);   // 无 try/catch
}
```

异常传播路径（字节码验证）：

```
apply() throws
 → Packet.processPacket(NetHandler)
 → TcpConnection.processReadPackets  offset 143: invokevirtual Packet.processPacket
 → NetServerHandler.networkTick      offset  31: INetworkManager.processReadPackets
 → NetworkListenThread.networkTick   offset  30: NetServerHandler.networkTick
```

`NetworkListenThread.networkTick` 的异常表恰好覆盖那次调用，并且不是 kick，是崩服：

```
    Exception table:
       from    to  target type
          29    33    36   Class java/lang/Exception
      50: invokestatic  CrashReport.makeCrashReport
      86: invokespecial ReportedException."<init>"
```

`readPacket` 从 `ByteArrayInputStream` 读，客户端只要发一个 `data` 长度不足的 payload，`readInt()` 就抛 `EOFException` → `ReportedException` → 服务器进程终止。这是一个未认证前也可能触达的远程 DoS。

修法：`C2SSelectRecipe.apply()` 与 `readPacket` 内部整体 `try { ... } catch (Throwable t) { 记日志; return; }`。不要依赖 RIC 兜底，它没有。同样处理 S2C 的 `apply()`（客户端侧异常会走 `NetClientHandler` 路径，同样不友好）。

### BLOCKER B-3 — 校验链缺 3 项，且校验时机放错

PLAN 2.2 给出的链是：
`索引范围 → recipe.matches → !isRecipeForbidden → getCraftingResult != null → !isCraftingResultForbidden`

缺失项：

**(a) 容器身份校验（不是 windowId 比较）**

`.port/PLAN.md:2.1` 的包体是 `{windowId, recipeIndex}`。仅比较 `windowId` 不安全：1.6.4 的 `EntityPlayer.currentWindowId` 是小整数循环递增，玩家先开工作台、再开箱子，id 可能撞上。

正确做法是**只信任服务端状态**：

```java
Container c = player.openContainer;
if (!(c instanceof MITEContainerCrafting)) return;     // 必需
if (c.windowId != packet.windowId) return;             // windowId 只用于丢弃陈旧包
```

`javap` 确认两个字段都是 public、可直接读：

```
public java.util.List inventorySlots;
public int windowId;
```

**(b) `canInteractWith` 复验**

原版 `handleWindowClick` 有这层，自定义 payload 绕过了它。`ContainerWorkbench.canInteractWith` 字节码：

```
16: invokevirtual World.getBlockId:(III)I
19: getstatic     Block.workbench
25: if_icmpeq     32          // 方块还得是工作台
60: invokevirtual EntityPlayer.getDistanceSq:(DDD)D
63: ldc2_w        double 64.0d
67: ifgt          74          // 距离平方 <= 64
```

不复验的后果：玩家可以走远或把工作台挖掉，仍然远程操控该容器的配方选择。属于状态一致性漏洞，不是刷物品，但应堵。

**(c) `recipeIndex` 负数与上界**

必须 `0 <= idx < CraftingManager.getInstance().getRecipeList().size()`。`getRecipeList()` 直接返回内部 `recipes` 字段（`getfield recipes; areturn`），是活引用，size 要每次现取。若用 `readVarInt` 请注意它可解出负数。

**(d) 校验时机：包到达时校验不足以防刷物品**

这是链条设计上最容易漏的一点。矩阵在包到达之后还会变（玩家继续摆放、`SlotCrafting.onPickupFromSlot` 消耗输入后会再触发 `onCraftMatrixChanged`）。如果只在包到达时校验一次，之后矩阵变了但选择仍然生效，`@Redirect` 就会返回一个**与当前矩阵不匹配**的 `CraftingResult`：产物按 A 配方给，消耗按 B 配方扣 → 真正的刷物品。

因此**真正的防线在 `@Redirect` 里**，每次算结果槽都必须重跑
`matches → isRecipeForbidden → getCraftingResult != null → isCraftingResultForbidden`，
任一失败就清除选择并回落原版。PLAN 阶段 B.2 写了"矩阵变化时失效"，方向对，但 2.2 把校验链描述成"包到达时校验"，实现方很可能只做包侧那一次。请在计划里明确标注：**包侧校验是快速拒绝，redirect 侧校验是安全边界，两处都要有。**

**(e) `getCraftingResult` 必须由 recipe 本身产生**

不要自行 `new CraftingResult(stack, ...)`。`ShapedRecipes.getCraftingResult` 末尾恒把 `this` 作为 recipe 传入，MITE 的技能/品质/难度检查依赖 `CraftingResult.recipe` 与 skillsets 字段：

```
// SlotCrafting.canPlayerCraftItem
27: getfield  EntityPlayer.worldObj
30: invokevirtual World.areSkillsEnabled:()Z
38: getfield  crafting_result
41: invokevirtual EntityPlayer.hasSkillsForCraftingResult:(Lnet/minecraft/CraftingResult;)Z
55: getfield  crafting_result
58: getfield  CraftingResult.recipe
```

手工构造会丢字段 → 绕过技能限制。用 recipe 自己的 `getCraftingResult` 就不会。

### MAJOR M-2 — 无速率限制，CPU DoS

PLAN 全文没有速率限制设计。每个 C2S 包会触发全表枚举（`getRecipeList()` 在 MITE + mod 环境是数百到数千项，每项跑 `matches`）加一次 `onCraftMatrixChanged`。恶意客户端每 tick 发几千个包即可打满服务端主线程——注意 B-1/M-1 已证明这就是在主线程 tick 里同步执行的。

原版对同类风险有计数器（`NetServerHandler` 私有字段 `chatSpamThresholdCount`、`creativeItemCreationSpamThresholdTally`，`networkTick` 每 tick 递减，见 offset 110–141），照抄这个模式即可。

修法：每玩家每 tick 最多处理 1–2 个选择包，超出直接丢弃；相同选择值幂等短路（避免自己触发的 S2C 回环放大）。

### 完整必需校验清单

按执行顺序：

**包侧（快速拒绝）**
1. 整体 `try/catch Throwable`，异常绝不外泄（B-1）
2. 读取前检查可读字节数，或依赖 catch
3. `player.openContainer instanceof MITEContainerCrafting`
4. `openContainer.windowId == packet.windowId`
5. `openContainer.canInteractWith(player)`
6. `0 <= recipeIndex < getRecipeList().size()`
7. 每 tick 速率上限（M-2）
8. 幂等短路：`recipeIndex == 当前选择` 则不做任何事
9. 配方输出指纹与客户端一致（B-2 的修法）
10. `recipe.matches(container.craft_matrix, player.worldObj)` — 用服务端玩家与服务端 world
11. `!container.isRecipeForbidden(recipe)`
12. `result = recipe.getCraftingResult(craft_matrix, player)`，`result != null && result.item_stack != null`
13. `!container.isCraftingResultForbidden(result)`

**redirect 侧（安全边界，每次结果槽计算）**
14. 重跑 10–13，任一失败 → 清除选择 → 交还原版 `findMatchingRecipe`
15. 原版 `findMatchingRecipe` 返回 `recipe == null`（MITE 特殊修理）时无条件放弃接管（PLAN 2.3 已有，正确）

**不需要校验的（已确认）**
- 技能 / 品质 / 经验 / 工作台等级：这些在**取出**时执行（`SlotCrafting.canPlayerCraftItem`、`checkCraftingResultIndex`、`getMaxCraftingResultIndex`），不在 `findMatchingRecipe` 路径上。选择器只改"哪条配方"，不改 `crafting_result_index`，因此无法绕过。前提是遵守 (e)。

---

## 2. 线程安全（问题 2）

### MAJOR M-1 — PLAN 的线程判断是错的，`apply()` 恒在服务端主线程

`.port/PLAN.md:3 节` 写"`Packet.apply(EntityPlayer)` 在网络线程执行，无主线程调度"，`6 节` MEDIUM 风险条 "容器修改排队到 tick"，`7 节` 未确认项 "`Packet.apply` 所在线程是否恒为网络线程"。**这三处都应删除或改写。**

字节码证据链：

1. `Packet.canProcessAsync()` 默认返回 false：
```
  public boolean canProcessAsync();
       0: iconst_0
       1: ireturn
```

2. `Packet250CustomPayload` **不 override** 它（`javap -p` 方法表只有 `readPacketData / writePacketData / processPacket / getPacketSize`），所以恒 false。对照：`Packet0KeepAlive` 确实 override 了。

3. `TcpConnection.readPacket` 因此永远走入队分支，读线程不分发：
```
102: invokevirtual Packet.canProcessAsync:()Z
106: ifeq          135
...
135: getfield      readPackets:Ljava/util/Queue;
140: invokeinterface java/util/Queue.add          // 只入队
```

4. 真正分发在 `TcpConnection.processReadPackets` offset 143 `Packet.processPacket`。

5. 该方法由主线程调用链驱动：
```
MinecraftServer.tick()                        offset 209 → updateTimeLightAndEntities()
MinecraftServer.updateTimeLightAndEntities()  offset 279 → NetworkListenThread.networkTick()
NetworkListenThread.networkTick()             offset  30 → NetServerHandler.networkTick()
NetServerHandler.networkTick()                offset  31 → INetworkManager.processReadPackets()
```

单机同理：`MemoryConnection.processOrCachePacket` offset 13 检查 `canProcessAsync()`，false → offset 45 `readPacketCache.add`，由 `processReadPackets` 在主线程消费。

客户端方向也安全：`NetClientHandler.canProcessPacketsAsync()` 有条件判断，但 `Packet250.canProcessAsync()` 恒 false 使短路发生在第一个条件，S2C 必定走队列 → `Minecraft` 主线程。

**确定答案：`handleCustomPayload` 及其中的 `packet.apply(playerEntity)` 恒在服务端主线程 tick 内执行（专用服与单机皆然）。直接修改容器状态是安全的，不需要排队到 tick。**

必要的缓解只剩两条，且都不是线程问题：
- B-1 的异常兜底（同一条调用链使异常等于崩服）
- M-2 的速率限制（同一条调用链使 DoS 直接打主线程）

顺带：`NetServerHandler.canProcessPacketsAsync()` 是 `iconst_1; ireturn`（true），这解释了 PLAN 为何误判。它只在 `Packet.canProcessAsync()` 也为 true 时才生效，而 250 号包不满足。

---

## 3. 熔炉裁剪（问题 3）

### 原生无冲突 — 已确认

```
  private java.util.Map smeltingList;
  // <init>  5: new java/util/HashMap
  // addSmelting
       9: invokeinterface java/util/Map.put:(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
  // getSmeltingResult
      24: invokeinterface java/util/Map.get:(Ljava/lang/Object;)Ljava/lang/Object;
      29: checkcast     net/minecraft/ItemStack
```

key 是 `Integer.valueOf(itemID)`，同一 itemID 只能有一个结果，后注册覆盖先注册。PLAN 1 节的判断成立。

### MINOR N-1 — 但"原生无冲突可言"作为裁剪理由不完整

RIC 确实开了一条可产生冲突的旁路：

```java
// /tmp/ricsrc/.../SmeltingHandler.java:20-26
public Optional<SmeltingResult> match(ItemStack input_item_stack, int heat_level) {
    return specialRecipes.stream()
            .map(sr -> sr.getSmeltingResult(input_item_stack, heat_level))
            .filter(Objects::nonNull).filter(x -> x.result != null)
            .findFirst();          // 多条命中时只取第一条
}
```

`specialRecipes` 是 `ArrayList`，多个 mod 各自 `registerSpecial` 后完全可能对同一输入都返回非 null。**第三方 mod 能造出熔炼冲突，这是已确认而非"理论上"。**

即便如此，不移植熔炉仍然合理，理由比 PLAN 现在写的更强：

1. **无处安放选择上下文。** `FurnaceRecipes.getSmeltingResult(ItemStack, int)` 签名不含玩家/方块，`TileEntityFurnace` 也没有选择字段，要接管必须新增可持久化状态 —— 而 PLAN 1 节明确不做持久化。
2. **两处独立 `match()` 调用必须同步选中同一条。** 产物在 `FurnaceRecipesMixin:19`，消耗量在 `TileEntityFurnaceMixin:64`：
```java
return Handlers.Smelting.match(getInputItemStack(), heat_level)
        .map(SmeltingHandler.SmeltingResult::consumption).orElse(constant);
```
   只接管一处会让产物与消耗量错配，等于刷物品。
3. **`registerSpecial` 默认带热量门槛**（`SmeltingRecipeRegisterEvent:41-46` 会先判 `heat_level < getHeatLevelRequired`），进一步压低实际重叠概率。

修法：把 PLAN 1 节裁剪表的依据改为"原生 Map 无冲突；RIC special recipe 旁路确有冲突可能，但选择状态无处安放且需同时接管产物与消耗两条路径，成本远高于工作台"，并把 7 节那条未确认项改为已确认。

---

## 4. 配方标识（问题 4）

### BLOCKER B-2 — 全局索引存在静默错位，且 `matches()` 复验在结构上无法发现

`.port/PLAN.md:2.2` 的推理有一处结构性缺陷：

> 服务端**必须重新校验**，不信任客户端：索引在范围内、`recipe.matches(...)` ...

`matches()` 复验只能证明"索引指向的配方能匹配当前矩阵"。而**冲突集合里的每一条都能匹配当前矩阵**——这正是冲突的定义。索引错位到同一冲突集合内的另一条时，复验会全部通过，服务端"合法地"给出玩家没选的产物。复验对这个具体故障模式是盲的。

顺序不一致的具体成因：

**(a) 排序不是全序**

`RecipeSorter.compareRecipes` 只比较三件事：shapeless/shaped 分类、`getRecipeSize()`、以及后续比较：

```
   0: instanceof ShapelessRecipes ... 14: iconst_1   ireturn
  16: instanceof ShapelessRecipes ... 30: iconst_m1  ireturn
  32: invokeinterface IRecipe.getRecipeSize:()I
  39: invokeinterface IRecipe.getRecipeSize:()I
  44: if_icmpge 49 → 47: iconst_m1
```

同类型 + 同 `recipeSize` 的两条配方比较结果为 0。`Collections.sort` 是稳定排序，它们的相对顺序**完全由插入顺序决定**。而冲突配方（输入相同）通常恰好同类型同 size —— 也就是说，最需要稳定顺序的那一组，顺序最脆弱。

**(b) 插入顺序取决于 mod 加载顺序与事件监听器注册顺序**

FML 在 `CraftingManager.<init>` 里 @Redirect 插入事件驱动的注册：

```java
// FishModLoader/src/main/java/net/xiaoyu233/fml/reload/transform/registry/ItemBlockRecipeRegistryMixin.java:24-46
@Redirect(method = "<init>", at = @At(value="INVOKE", target="Lnet/minecraft/RecipesMITE;addCraftingRecipes(...)V"))
private void injectRegisterRecipes(CraftingManager crafters) {
    RecipeRegistryEvent event = new RecipeRegistryEvent();
    MITEEvents.MITE_EVENT_BUS.post(event);
    RecipesMITE.addCraftingRecipes(crafters);
    for (RecipesArgs args : event.getShapedRecipes()) { ... addRecipe ... }
    for (RecipesArgs args : event.getShapelessRecipe()) { ... addShapelessRecipe ... }
}
```

RIC 在同一构造器里再 post 一次 `CraftingRecipeRegisterEvent`（`/tmp/ricsrc/.../mixin/util/CraftingManagerMixin.java:35-41`）。

更糟的是第二个 @Redirect，它在**排序之前增删配方**：

```java
// 同文件:49-73
@Redirect(method = "<init>", at = @At(value="INVOKE", target="Ljava/util/Collections;sort(...)V"))
private void injectApplyModifier(List<IRecipe> list, Comparator<IRecipe> comparator){
    ... list.remove(iRecipe); addRecipe(...) / addShapelessRecipe(...) ...
    Collections.sort(list, comparator);
}
```

`RecipeModifyEvent` 的 remove + re-add 会把配方移到列表尾部，再由不完全的比较器稳定排序 —— 最终顺序对监听器执行顺序极度敏感。

**(c) 客户端专属 / 服务端专属注册路径**

`CraftingManager` 是 `private static final instance` 单例，两端各建一份。RIC 自身 `fml.mod.json` 是 `"environment": "*"`，两端一致；但第三方 mod 可以声明 `client` / `server`，或在 `@Environment(EnvType.CLIENT)` 的初始化里注册配方。此时两端 list **长度**都不同。我在当前工作区没有第三方 mod 样本，无法举出实例（见待确认区），但 FML 的事件模型不阻止这件事，风险是结构性的。

### 建议修法（推荐 A，A 优于 B）

**A. C2S 包带上配方输出指纹（推荐）**

包体从 `{windowId, recipeIndex}` 改为 `{windowId, recipeIndex, outItemId, outSubtype, outStackSize}`（多 3 个 varint，约 3–6 字节）。服务端在校验链第 9 步比对 `getRecipeList().get(idx).getRecipeOutput()` 的这三项，不一致直接拒绝并回发一个 S2C 让客户端刷新/禁用。

优点：把静默错位变成显式拒绝；不需要握手时机管理；对运行期 reload 也稳；实现量极小。

PLAN 2.2 现在的理由是"指纹只在需要跨存档持久化时才有价值，而我们不持久化"。**这个理由不成立**：指纹在此处的价值是**跨端一致性校验**，与持久化毫无关系。请修正该段。

**B. 握手同步长度 + 校验和（可与 A 叠加）**

登录后服务端下发 `recipeCount` + 顺序敏感校验和（逐项折叠 `getRecipeOutput()` 的 itemID/subtype/stackSize + `getRecipeSize()` + shaped/shapeless 标记，FNV-1a 到 long）。不一致则对该玩家整体禁用功能：客户端不画选择器，服务端拒绝所有 C2S，并给一次聊天提示。

B 的缺点是需要选一个可靠时机（`Handlers.Connection.onClientLoggedIn` 已存在于 RIC，见 `NetClientHandlerMixin:44-47`），且只能整体开关、不能逐包定位。A 更精确，B 更早暴露问题。两者叠加最好，若只做一个就做 A。

---

## 5. 阶段顺序与遗漏（问题 5）

### MAJOR M-4 — 阶段 B 没有行为验收手段

`.port/PLAN.md:5 阶段 B` 验收标准是"编译通过 + 交叉审核"。这不是验收，是评审。阶段 B 引入了三处只能靠运行才能证伪的逻辑：

- `previous_crafting_result = null` 是否真的绕过 `haveEquivalentItemStacks` 短路
- 校验链在真实矩阵上是否误拒
- 特殊修理路径检测是否误判

而阶段 B 结束时没有任何触发选择的入口，这些代码是死的。

修法：把阶段 D.3 的 `/polymorph conflicts` 提前到阶段 B，并加一个 `/polymorph select <n>`。这样阶段 B 就能端到端验证服务端链路（含结果槽强制刷新），而且这段代码在阶段 D 本来也要写，不是额外成本，反而消除返工。

### MAJOR — 请求/确认对被拆到两个阶段

`阶段 B.4` 只做 `C2SSelectRecipe`，`阶段 C.4` 才做 `S2CConfirmSelection`。但 2.1 的网络模型是请求-确认对，`SelectionStore` 的通知路径在 B 阶段没有消费者，到 C 阶段要回头改。

修法：C2S + S2C 一起落在阶段 B，配合上面的命令入口即可完整验收往返。

### 依赖倒置检查

A→B→C→D 主体顺序没有倒置。`MITEContainerCraftingMixin` 在阶段 B 就上线且会立即改变行为，但在无选择时回落原版第一项，语义等价，可接受。除上面两点外无其他倒置。

### 对照 `01-polymorph-features.md` 的遗漏

**MAJOR M-3 — 同一 tick 内的选择缓存缺失（用户可感知的核心体验退化）**

`01-polymorph-features.md:2.3`：

> 同一游戏 tick 内缓存真正选择，处理 crafting remainder 导致的重复查询。

MITE 侧的对应路径存在：`SlotCrafting.onPickupFromSlot` → 输入被消耗 → `MITEContainerCrafting.onCraftMatrixChanged` 重新查找（`onUpdate` offset 13 也会再调一次）。此时矩阵已变，B-3(d) 要求的 redirect 侧复验会判定选中配方不再 `matches` → 清除选择 → 回落第一项。

后果：**连续合成冲突配方时，每合成一次就跳回默认项，玩家必须重新点选。** 原 mod 用 tick 级缓存解决这个问题，PLAN 完全没有对应设计。

修法：`RecipeSelection` 记录 `lastValidTick` 与"上次成功匹配的配方索引"。矩阵签名变化但仍匹配同一条配方时保留选择；矩阵签名变为不再匹配选中配方时，不立即清除，而是保留一个宽限（如同 tick 内、或矩阵回到可匹配状态时恢复）。至少要保证"取出一次产物、输入未耗尽"的常见场景不丢选择。这条需要在阶段 B 就设计进 `SelectionStore`，事后补会牵动 redirect 逻辑。

**MINOR N-2 — 候选列表上限缺失**

`01-polymorph-features.md:1.1`：UI 最多接收 15 个输出，且**当前选择即使排在 15 名之后也必须包含在内**（`AbstractRecipeData.java:112-114`）。PLAN 全文没有上限概念。全表枚举在 mod 多的环境下可能产出很多候选，UI 也没有无限空间。建议显式定上限（15 或按 UI 容量），并保证当前选择必在列表内。

**MINOR N-3 — 回落规则未成文**

`01-polymorph-features.md:1.1`（`AbstractRecipeData.java:117-121`）：选择失效时回落第一条并**立即写回**选择状态。PLAN 2.1 只在描述失败态时提到"客户端会回落到本地第一个匹配项"，没有把它写成服务端的显式规则。与 M-3 一起决定用户体验，建议成文。

**MINOR N-4 — 右键选择输出**

`01-polymorph-features.md:4.3`（`OutputWidget.java:91-94`）左右键都能选择。1.6.4 `GuiContainer.mouseClicked(III)V` 带 button 参数，可支持。低成本，属阶段 C/D。

**矩阵签名缓存**

PLAN 6 节把它列为 LOW 风险的缓解手段，但阶段 5 里没有对应实现步骤。它同时是 M-3 的实现基础，建议在阶段 B 明确列为一个步骤而不是留在风险台账里。

**正确裁剪（无需补）**

`SPacketHighlightRecipe`（原 mod 内无发送者）、`SPacketUpdatePreview`（锻造台专用）、`SPacketRecipeHandshake`（JEI 专用）、`SPacketRecipesList` / `CPacketBlockEntityListener` / `BlockEntityTicker`（客户端自行枚举后不需要）、`TutorialOverlay` / `pinSelector`（原 mod 死代码）—— 全部裁剪正确。

---

## 已确认正确的部分

1. **熔炉原生无冲突** — `smeltingList` 为 `HashMap<Integer,ItemStack>`，`addSmelting` 用 `Map.put`，`getSmeltingResult` 用 `Map.get` 单值返回。字节码已验。
2. **技能 / 品质 / 工作台等级不影响 `matches()`，选择器无法绕过它们** — 这些检查位于 `SlotCrafting.canPlayerCraftItem`（读 `World.areSkillsEnabled`、`hasSkillsForCraftingResult`、`CraftingResult.recipe`、`EntityPlayer.experience`）与 `checkCraftingResultIndex` / `getMaxCraftingResultIndex`，全部在取出阶段，不在 `findMatchingRecipe` 路径。前提是遵守 B-3(e)。
3. **`isRecipeForbidden` / `isCraftingResultForbidden` 两端无分歧** — `MITEContainerCrafting.isRecipeForbidden` 只读 `World.areCoinsEnabled()`；`isCraftingResultForbidden` 只读 `ItemMap.isBeingExtended` + `isAnotherMapIdAvailable`；`ContainerWorkbench.isRecipeForbidden` 额外读静态 `DedicatedServer.tournament_type`。均已在字节码中确认。
4. **`previous_crafting_result` 短路问题真实存在，置 null 是正确解法** — `onCraftMatrixChanged` offset 33 `haveEquivalentItemStacks(current, previous)`，`ifne 58` 直接跳过 `clearCrafting` + `setInitialItemStack`。
5. **`@Redirect` 目标唯一** — `MITEContainerCrafting.onCraftMatrixChanged` 里 `CraftingManager.findMatchingRecipe` 只出现在 offset 19 一处；`ContainerWorkbench` / `ContainerPlayer` 的 `javap` 方法表都没有 `onCraftMatrixChanged`，只 override 了 `isRecipeForbidden`。
6. **不用 FML `PacketRegisterEvent`、改用 RIC channel 字符串路由** — 正确。RIC 用 `Map<String, PacketSupplier>` 按 channel 字符串查（`PacketReader.java:9-20`），无 ID 分配顺序问题。另注意 `Packet250CustomPayload` 构造器与 `readPacketData` 都硬限 32767 字节（字节码 `sipush 32767`），我们的包远低于此，长度安全由平台保证；但 B-1 的短读异常仍需自行兜底。

---

## 待确认区（无证据的怀疑，不计入分级）

1. **第三方 MITE mod 是否真的存在客户端专属或服务端专属的配方注册路径。** FML 的事件模型不阻止这件事（`RecipeRegistryEvent` 由各 mod 自行注册监听器，`fml.mod.json` 的 `environment` 可为 `client`/`server`），但当前工作区没有第三方 mod 样本可举证。B-2 的分级依据是 (a) 排序非全序 + (b) 插入顺序敏感这两条已证实的机制，不依赖这一条。
2. **Mixin 侧别隔离在 dedicated server 上的实际行为**（PLAN 7 节已列）。我没有运行环境，无法验证 FML 是否按 `fml.mod.json` / mixins.json 的 side 声明跳过客户端 mixin。
3. **切换配方后 `SlotCrafting.crafting_result_index` 是否需要显式重置。** `setInitialItemStack` 在 offset 41 调用私有 `setCraftingResultIndex(I, EntityPlayer)`，看起来会重设，但我没有读完整方法体与 `getMinCraftingResultIndex` / `checkCraftingResultIndex` 的完整逻辑。若不重设，切换到品质范围不同的配方可能出现 index 越界或品质错位。建议阶段 B 实机确认。
4. **`RecipeModifyEvent` 的 remove-then-readd 是否在实践中被 mod 使用。** 代码路径存在（`ItemBlockRecipeRegistryMixin:49-73`），但我没有确认哪个 mod 实际用它。若无人使用，B-2 的严重度可下调，但修法（指纹）成本极低，建议仍然实施。
5. **速率限制的具体阈值。** 我给的"每 tick 1–2 个"是类比原版 spam counter 的估计值，没有性能测量支撑。实际阈值应在阶段 B 用 `getRecipeList().size()` 的真实规模测过再定。

---

## 需要修改 PLAN.md 的具体位置

| 位置 | 现状 | 应改为 |
|---|---|---|
| `3 节` "**注意**：`Packet.apply(EntityPlayer)` 在网络线程执行" | 错误 | 恒在主线程 tick 内执行（附本报告 M-1 证据链）；改为提示"必须 try/catch，否则崩服" |
| `6 节` MEDIUM "网络包在网络线程执行" 一行 | 错误 | 删除；替换为 BLOCKER "包处理异常 → `ReportedException` 崩服" |
| `7 节` "`Packet.apply` 所在线程是否恒为网络线程" | 已确认 | 从未确认区移除 |
| `2.2` "不引入内容指纹方案。指纹只在需要跨存档持久化时才有价值" | 理由不成立 | 引入输出指纹用于跨端一致性校验（B-2 修法 A） |
| `2.2` 校验链 | 缺 3 项、时机描述含歧义 | 用本报告"完整必需校验清单"替换，并明确标注 redirect 侧才是安全边界 |
| `1 节` 熔炉裁剪依据 | "原生无冲突可言" | 补 RIC special recipe 旁路已确认可冲突，但接管成本过高（N-1） |
| `7 节` "第三方 mod 是否通过 RIC Handlers.Smelting 注册多个特殊熔炼配方" | "理论上" | 已确认机制存在，从未确认区移到裁剪依据 |
| `5 阶段 B` | 无行为验收；C2S/S2C 拆两阶段 | 提前 `/polymorph conflicts` + `select`；C2S/S2C 合并到 B；新增 tick 级选择缓存步骤（M-3） |
| `5 阶段 B.2` | "矩阵变化时失效" | 明确宽限规则，避免连续合成掉选择（M-3） |
| `2.1` 候选枚举 | 无上限 | 定候选上限并保证当前选择在列表内（N-2）；成文回落规则（N-3） |
