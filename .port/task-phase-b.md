# Phase B 任务：服务端核心 + 端到端往返

工作目录：`D:/code/polymorph_MITE`
包名根：`com.github.postyizhan.polymorph`

## 前置状态

Phase A 已完成并 `BUILD SUCCESSFUL`。现有文件：

```
src/main/java/com/github/postyizhan/polymorph/
  Polymorph.java              # ModInitializer，已注册资源域
  PolymorphClient.java        # ClientModInitializer，空
  mixin/MITEContainerCraftingMixin.java   # 空桩，本阶段实现
  mixin/GuiContainerMixin.java            # 有个 drawScreen TAIL 空 @Inject
  mixin/GuiScreenMixin.java               # 空桩，Phase C 再做
```

**本阶段不碰 GUI**。`GuiContainerMixin` / `GuiScreenMixin` 保持原样。

---

## GROUND TRUTH（违反即产出编译不过的代码）

编译面是**扁平命名空间**：`net.minecraft.CraftingManager` ✅，`net.minecraft.item.crafting.CraftingManager` ❌。

权威 jar 路径在 `.port/mitejar.txt`。验证方式：

```bash
export MITEJAR=$(cat .port/mitejar.txt)
javap -p -classpath "$MITEJAR" net.minecraft.CraftingManager
```

RIC jar（网络与事件 API）：

```bash
export RICJAR=/c/Users/postyizhan/.gradle/caches/modules-2/files-2.1/com.github.MinecraftIsTooEasy/RustedIronCore/1.5.0/c6098409327ab8df27e0db1f5afaca5518cfc4c0/RustedIronCore-1.5.0.jar
javap -p -classpath "$RICJAR" moddedmite.rustedironcore.api.event.Handlers
```

**不要用** `FishModLoader/build/tmp/mite-named.jar`（分层命名空间，与编译面不符）。

---

## 已验证签名（直接用，不必重查）

主代理已用 javap 逐条核实。**下面没列到的成员必须自己 javap 验证后再用。**

### MITE 侧

```java
// net.minecraft.MITEContainerCrafting extends net.minecraft.Container
public InventoryCrafting craft_matrix;
public IInventory craft_result;
public CraftingResult current_crafting_result;
private CraftingResult previous_crafting_result;      // @Shadow 目标
public void onCraftMatrixChanged(IInventory);
public boolean isRecipeForbidden(IRecipe);
public boolean isCraftingResultForbidden(CraftingResult);
public IRecipe getRecipe();
public abstract boolean canInteractWith(EntityPlayer);
public abstract int getMatrixSize();

// net.minecraft.CraftingManager
public static final CraftingManager getInstance();
public CraftingResult findMatchingRecipe(InventoryCrafting, World, EntityPlayer);   // @Redirect 目标
public java.util.List getRecipeList();               // 裸 List，遍历需 (IRecipe) 强转

// net.minecraft.IRecipe
public boolean matches(InventoryCrafting, World);     // 2 参，无 player
public CraftingResult getCraftingResult(InventoryCrafting);   // 1 参
public ItemStack getRecipeOutput();
public int getRecipeSize();

// net.minecraft.CraftingResult
public ItemStack item_stack;
private final float difficulty;                       // 私有！用 getUnmodifiedDifficulty() 读
public EnumQuality quality_override;
public final int[] applicable_skillsets;
public int consumption;
public final IRecipe recipe;                          // 特殊修理判据：recipe == null
public boolean is_experience_cost_exempt;
public float getUnmodifiedDifficulty();
public static boolean haveEquivalentItemStacks(CraftingResult, CraftingResult);

// net.minecraft.ICommand
public String getCommandName();
public String getCommandUsage(ICommandSender);
public java.util.List getCommandAliases();
public void processCommand(ICommandSender, String[]);
public boolean canCommandSenderUseCommand(ICommandSender);
public java.util.List addTabCompletionOptions(ICommandSender, String[]);
public boolean isUsernameIndex(String[], int);

// net.minecraft.CommandBase implements ICommand
public int getRequiredPermissionLevel();
public static ServerPlayer getCommandSenderAsPlayer(ICommandSender);
public static int parseIntBounded(ICommandSender, String, int, int);
```

### RIC 侧

```java
// moddedmite.rustedironcore.network.Packet  (interface)
void write(PacketByteBuf);
void apply(EntityPlayer);            // 注意是 EntityPlayer，不是 ServerPlayer
ResourceLocation getChannel();

// moddedmite.rustedironcore.network.PacketByteBuf  (interface)
int readVarInt();  void writeVarInt(int);
int readInt();     void writeInt(int);
byte readByte();   void writeByte(int);
// 不要用 write(byte[],int,int)：实现忽略 off/len

// moddedmite.rustedironcore.network.PacketReader
static void registerServerPacketReader(ResourceLocation, PacketSupplier);
static void registerClientPacketReader(ResourceLocation, PacketSupplier);

// moddedmite.rustedironcore.network.PacketSupplier  (interface)
Packet readPacket(PacketByteBuf);

// moddedmite.rustedironcore.network.Network
static void sendToClient(ServerPlayer, Packet);
static void sendToServer(Packet);

// moddedmite.rustedironcore.api.event.Handlers   (注意包路径是 api.event，不是 api)
public static final CommandHandler       Command;      // EventHandler<CommandRegisterEvent>
public static final PlayerEventHandler   PlayerEvent;  // AbstractHandler<IPlayerEventListener>
public static final TickHandler          Tick;

// CommandRegisterEvent
public void register(ICommand);

// EventHandler<T> extends AbstractHandler<Consumer<T>>
public void register(Consumer<T>);      // 继承自 AbstractHandler
// 注册命令：Handlers.Command.register(ev -> ev.register(new PolymorphCommand()));

// IPlayerEventListener  (interface, 全 default 方法)
default void onPlayerLoggedOut(PlayerLoggedOutEvent);
// PlayerLoggedOutEvent 是 Record：player() 返回 ServerPlayer
```

---

## 架构（PLAN.md §2，已定稿，不要改）

客户端与服务端**各自本地枚举候选**，网络上只同步「选了哪条」。不下发候选列表。

### 关键设计决策：mixin 两侧都生效，用 `world.isRemote` 分派

`MITEContainerCraftingMixin` 在 `polymorph.mixins.json` 的公共 `mixins` 数组里，**客户端与服务端都会应用**。redirect handler 拿到的 `World` 参数可用 `world.isRemote` 区分：

- `isRemote == false` → 服务端：从 `SelectionStore` 按玩家取选择
- `isRemote == true`  → 客户端：从单槽客户端状态取选择（客户端只有一个本地玩家）

单人模式下两者同时存在（集成服的世界 `isRemote=false`，客户端世界 `isRemote=true`），分派正确。

**这样共通类完全不引用任何客户端类型**（`world.isRemote` 是布尔字段），满足侧别隔离要求。不要在共通代码里写 `Minecraft.getMinecraft()`。

### 配方标识 = 全局索引 + 输出指纹

`IRecipe` 在 MITE 里没有任何唯一 id。用 `getRecipeList()` 的索引，**必须附带输出指纹**。

原因：`RecipeSorter.compareRecipes` 不是全序，同类型同 size 返回 0，相对顺序完全由插入顺序决定；而冲突配方通常恰好同类型同 size。单靠 `matches()` 复验发现不了索引错位——冲突集合里每一条都能匹配当前矩阵，这正是冲突的定义。

指纹 = `{outItemId, outSubtype, outStackSize}`，取自 `getRecipeList().get(idx).getRecipeOutput()`。
**自己 javap `net.minecraft.ItemStack` 确认这三项的正确访问方式**（字段名还是 getter）。

---

## 要创建的文件

### `core/RecipeCandidate.java`
`{int globalIndex, IRecipe recipe, CraftingResult result}`。不可变。

### `core/RecipeCandidateFinder.java`
遍历 `CraftingManager.getInstance().getRecipeList()`，对每项依次跑：

```
matches(craft_matrix, world)
  → container.isRecipeForbidden(recipe)
  → recipe.getCraftingResult(craft_matrix)   // 结果非 null 且 item_stack 非 null
  → !container.isCraftingResultForbidden(result)
```

全过则收为候选。遍历需 `(IRecipe) list.get(i)` 强转（裸 List）。

- 候选上限 **15** 项，**但当前选择必须在列表内，即使排在 15 名之后**。
- 去重键 = `itemID + subtype + stackSize + quality_override + applicable_skillsets + getUnmodifiedDifficulty() + consumption`。**仅当全部相同才折叠**。不要只按 ItemStack 折叠——那会把「同产物但品质/技能/难度不同」的候选合并掉，而这正是 MITE 值得选的差异。
- 排序：`itemID` → `stackSize` → 品质。

### `core/RecipeSelection.java`
`{int globalIndex, int outItemId, int outSubtype, int outStackSize}`。不可变。

### `core/SelectionStore.java`
两个后端，静态方法对外：

- 服务端：`Map<String, RecipeSelection>`，**按玩家用户名字符串做键**（不要持有 `ServerPlayer` 强引用，会泄漏）。自己 javap 确认取用户名的正确方式。
- 客户端：单个 `RecipeSelection` 字段。

对外 API 形如 `get(EntityPlayer, boolean isRemote)` / `set(...)` / `clear(...)`。

**选择的生命周期（关键，容易写反）**：

1. 选择**按身份持久存储，不随矩阵变化清除**。
2. 每次结果槽计算都**重新解析**：枚举候选 → 在候选集内按 `globalIndex` + 输出指纹认回 → 命中则用它。
3. 两种失配**区别对待**：
   - 候选集**非空**但选中项不在其中 → 回落首项**并写回**存储。
   - 候选集**为空**（矩阵不成任何配方）→ **什么都不做，保留存储原样**。

第 3 点写反的后果：玩家把输入耗尽、界面空掉、再重新摆满同样材料，选择就丢了。正确实现下选择会粘着。

不要引入「矩阵签名 + 宽限期」机制。不需要。

### `mixin/MITEContainerCraftingMixin.java`
`@Redirect` `MITEContainerCrafting.onCraftMatrixChanged` 里对 `CraftingManager.findMatchingRecipe` 的调用。
该调用在 `onCraftMatrixChanged` 中**只出现一次**；`ContainerWorkbench` / `ContainerPlayer` 均未 override `onCraftMatrixChanged`，父类 mixin 对两个子类都生效。

`@Shadow private CraftingResult previous_crafting_result;`

**handler 第一步固定为无条件先调一次原版 `findMatchingRecipe`**，然后才决定是否替换其返回值。三个理由：

1. 原版入口 offset 0-19 无条件执行 `player.openContainer.repair_fail_condition = 0`。不调原版 → 重置丢失 → 上次特殊修理留下的非零值滞留 → 之后普通合成的结果槽挂着一条**不会消失的假「技能不足」提示**（`GuiContainer` 有两处读该字段做 tooltip）。
2. 拿特殊修理判据：原版返回的 `result.recipe == null` 表示走了特殊修理路径（同物品耐久合并 / 丝线修皮甲），**无条件放弃接管**，直接返回原版结果。普通配方永不产生 `recipe == null`（`ShapedRecipes`/`ShapelessRecipes.getCraftingResult` 字节码恒把 `this` 传入 `CraftingResult` 构造器）。
3. 拿回落用的默认结果。

**redirect 侧完整复验链（这里才是安全边界）**：每次结果槽计算都要跑，因为矩阵在包到达后还会变。

```
9.  recipe.matches(craft_matrix, world)
10. !container.isRecipeForbidden(recipe)
11. result = recipe.getCraftingResult(craft_matrix);  result != null && result.item_stack != null
12. !container.isCraftingResultForbidden(result)
13. 任一失败 → 交还原版返回值。但【不清除持久选择】（见 SelectionStore 第 3 点）
14. 原版返回 result.recipe == null → 无条件放弃接管
```

只在包到达时校验一次是不够的：产物按 A 配方给、消耗按 B 配方扣 = **刷物品**。

**必须用 recipe 自己的 `getCraftingResult()`，绝不手工 `new CraftingResult(...)`**。MITE 的技能/品质检查依赖 `CraftingResult.recipe` 与 `applicable_skillsets`（`SlotCrafting.canPlayerCraftItem` 读这两项），手工构造会丢字段 → 绕过技能限制。

**强制刷新结果槽**：选择变更时把 `previous_crafting_result` 置 `null`。因为 `onCraftMatrixChanged` 只在 `haveEquivalentItemStacks(new, previous) == false` 时才刷新结果槽，而该方法**只比输出 ItemStack、不比配方身份**——两个输出相同、配方不同的候选之间切换会被静默跳过。

### `network/PolymorphPackets.java`
channel 常量（`ResourceLocation`）+ 两侧 reader 注册。
不要用 FML 的 `PacketRegisterEvent`（自动 ID 从 134 递增，两端加载顺序不同会错位，已 deprecated）。

### `network/C2SSelectRecipe.java`
载荷：`{windowId, recipeIndex, outItemId, outSubtype, outStackSize}`，全部 varint。

**`apply()` 与 `readPacket()` 必须整体 `try { ... } catch (Throwable t) { 记日志; return; }`**。

这是 BLOCKER 级要求，不是建议。`Packet.apply()` 恒在服务端主线程 tick 内执行（`canProcessAsync()` 字节码 `iconst_0; ireturn`，`Packet250CustomPayload` 未 override）。RIC 的 `NetServerHandlerMixin.handleCustomPayload` **异常表条目数为 0**，裸调 `readPacket()` 与 `apply()`。异常上抛到 `NetworkListenThread.networkTick` 后分两条路：

```
netManager instanceof MemoryConnection   // 单人 / 局域网主机
    → CrashReport → ReportedException → 崩游戏     ← 最常见的游玩形态
else                                     // 专用服
    → kickPlayerFromServer("Internal server error") + 刷 WARN 日志
```

且那层只捕 `Exception` 不捕 `Throwable`，抛 `Error` 无条件穿透。所以 catch 的是 `Throwable`。

**包侧校验链（快速拒绝）**，顺序照抄：

```
1. 整体 try/catch Throwable
2. player.openContainer instanceof MITEContainerCrafting
   （不能只比 windowId：currentWindowId 是小整数循环递增，会撞）
3. openContainer.windowId == packet.windowId   （仅用于丢弃陈旧包）
4. openContainer.canInteractWith(player)
   （自定义 payload 绕过了原版 handleWindowClick 的这层校验；
     不验则玩家走远或挖掉工作台后仍可远程操控）
5. 0 <= recipeIndex < getRecipeList().size()   （size 每次现取；readVarInt 可解出负数）
6. 每玩家每 tick 最多处理 2 个选择包，超出丢弃（挡主线程 CPU DoS）
7. 幂等短路：recipeIndex == 当前选择 → 直接返回
8. 输出指纹与 getRecipeList().get(idx).getRecipeOutput() 一致，否则拒绝并回发刷新包
```

校验通过 → 更新 `SelectionStore` → `previous_crafting_result = null` → 触发 `onCraftMatrixChanged` 刷新结果槽 → 回发 `S2CConfirmSelection`。

### `network/S2CConfirmSelection.java`
同样载荷。客户端 `apply()` 更新客户端单槽选择 + 强制刷新本地结果槽。
**同样整体 `catch Throwable`**：`NetClientHandler.processReadPackets` 自身无异常表，客户端异常直接穿透。

### `command/PolymorphCommand.java`
`extends CommandBase`。这是本阶段**唯一的触发入口**，没有它整个阶段的代码是死的、无法验收。

- `/polymorph conflicts` — 列出当前打开容器的候选，带序号、产物、品质、难度
- `/polymorph select <n>` — 选第 n 条，走与 C2S 包完全相同的校验与更新路径（复用同一份逻辑，不要复制一份）

权限：`getRequiredPermissionLevel()` 返回 0，普通玩家可用（这是玩家功能，不是管理命令）。

### `Polymorph.java` 补充
注册：网络 reader（服务端侧）、`Handlers.Command`、`Handlers.PlayerEvent`（`onPlayerLoggedOut` 清 `SelectionStore` 对应玩家条目）。

### `PolymorphClient.java` 补充
注册客户端网络 reader。`Handlers.Connection.onClientQuit` 清客户端状态放 Phase C，本阶段可先不做。

---

## 不要做的事

- 不碰 `GuiContainerMixin` / `GuiScreenMixin`
- 不做熔炉、锻造台、Crafter
- 不做选择状态持久化到存档（原 Fabric 版 `readData/writeData` 是空实现，跟随原行为）
- 不做公开扩展 API / widget factory 注册（YAGNI）
- 不加需求之外的功能
- 不修改 `FishModLoader/`、`polymorph_plus-26.1.2/`、`retroEMI-MITE-master/`（只读参考）

---

## 验收

```bash
cd /d/code/polymorph_MITE && ./gradlew build --console=plain 2>&1 | tail -30
```

**标准**：`BUILD SUCCESSFUL`。编译不过就修到过。

## 完成后报告（简体中文）

1. build 结果
2. 创建/修改的文件清单
3. 你自己额外 javap 验证过的成员（列出类名+成员名），特别是 `ItemStack` 的指纹三项与取玩家名的方式
4. 2.2b 十四项校验的落地位置（哪个文件哪个方法）
5. 未完成项与技术权衡
6. 你认为存在风险但按计划照做了的地方
