# 交接文档：Polymorph → MITE 1.6.4 移植

本文件写给下一个接手的对话。规格以 `PLAN.md` 为准，本文件只记录**当前进度、已验证事实、以及踩过的坑**。

---

## 0. 一句话状态

阶段 A、B、C **主干均已实机跑通**。A、B 验收于 2026-08-09（原话「测试可用」；§6.1 三项观察未逐项回报，其中第 3 项品质正确性是 `PLAN.md §7` 结论的唯一实机背书，后续若怀疑该结论可重验此项）。C（客户端 UI + EMI 集成）验收于 **2026-08-10**（同样原话「测试可用」，EMI 在场），经三轮实机才过 —— 两处只有实机才暴露的缺陷见 §10.4、§10.5。

⚠️ **C 的验收并不完整**，逐项状态见 `task-phase-c.md §5` 与 `08-emi-integration.md §4`。仍缺：**专用服冒烟未跑**（客户端 JVM 两侧类都在，验不了侧别隔离 —— 这是仍可能藏运行期崩溃的主要口子）、三维度交叉审核未做、EMI 第 2/4/5 项未单独验。

**本轮（EMI 兼容审核）新增**：补齐了此前完全缺失的 retroEMI 兼容规格 → `08-emi-integration.md`。EMI 的四项兼容面已对**发布产物** javap 实证：不改配方表（全局索引方案安全 ✅）、绘制层级安全 ✅、滚轮注入点冲突（已定处置）⚠️、`onGuiClosed` 会被 cancel（已定处置）⚠️。`build.gradle` 已接线 EMI 依赖并复验构建通过。详见 §9。

---

## 1. Ground Truth（违反即产出编译不过的代码）

编译面是**扁平命名空间**：

```
net.minecraft.CraftingManager               ✅
net.minecraft.MITEContainerCrafting         ✅
net.minecraft.item.crafting.CraftingManager  ❌ 不存在于编译面
net.minecraft.mite.MITEContainerCrafting     ❌ 同上
```

唯一权威 jar 路径存于 `.port/mitejar.txt`（单行绝对路径，**本机专属**，换机器需重新生成）。RIC jar 路径存于 `.port/ricjar.txt`。

```bash
javap -p -c -classpath "$(cat .port/mitejar.txt)" net.minecraft.CraftingManager
javap -p    -classpath "$(cat .port/ricjar.txt)"  moddedmite.rustedironcore.api.event.Handlers
```

**绝不要用** `FishModLoader/build/tmp/mite-named.jar`——它是分层命名空间，与编译面不符。历史上三个 pi agent 定义全都指向它，已修正。

---

## 2. 已完成并独立验证

### 阶段 A（骨架）
- `gradle.properties`：`maven_group=com.github.postyizhan`、`archives_base_name=polymorph`
- `build.gradle`：`accessWidenerPath` 与 `mods` 块均已改名
- `modid.*` 与 `com.example/**` 零残留
- `polymorph.mixins.json` 侧别数组（`mixins` 放共通、`client` 放两个 GUI mixin）与 `fml.mod.json` 入口点分侧，均与 PLAN.md §4b 一致
- 三条 accesswidener 条目**已对权威 jar 逐条验证**：
  - `GuiContainer.itemRenderer` 实为 `protected static RenderItem`（静态，阶段 C 按静态字段访问即可）
  - `GuiScreen.fontRenderer` 实为 `protected FontRenderer`
  - `drawItemStackTooltip` 正确指向 **3 参**重载；4 参重载含 MITE 合成专用逻辑（会强转 `SlotCrafting`），勿用

### 阶段 B（服务端核心 + 端到端往返）
15 个文件：

```
core/RecipeCandidate.java  RecipeCandidateFinder.java  RecipeSelection.java
core/SelectionStore.java   CraftingContainerAccess.java
network/C2SSelectRecipe.java  S2CConfirmSelection.java
network/PolymorphPackets.java  RecipeSelectionHandler.java
command/PolymorphCommand.java
mixin/MITEContainerCraftingMixin.java
Polymorph.java  PolymorphClient.java
（GuiContainerMixin / GuiScreenMixin 仍为阶段 C 空桩）
```

`./gradlew clean build` → BUILD SUCCESSFUL，`:clean` 与 `:compileJava` 均实际执行（非缓存）。

---

## 3. 审核结果

| 维度 | 状态 | 结论 |
|---|---|---|
| API 幻觉 + Mixin 正确性 | ✅ 完成 | 零问题 |
| 行为等价（对源 mod） | ✅ 完成 | 无 BLOCKER、无 MAJOR、1 个 MINOR（已裁定不改，见 §5） |
| 网络包安全边界 | ✅ 完成 | 无 BLOCKER、无 MAJOR。1 处真实缺陷已修，2 项前轮误判已修正，详见 §3.1 |

### 已验证通过的关键点
- `@Redirect` 目标描述符与 `MITEContainerCrafting.onCraftMatrixChanged` 字节码常量池 `#72` 精确匹配；该方法内 `findMatchingRecipe` 调用点**唯一**，无需 `ordinal`
- `@Shadow private CraftingResult previous_crafting_result` 字段名/类型/可见性一致
- handler 第一步**无条件先调原版**，保住了 `repair_fail_condition` 重置副作用（PLAN.md §2.3b）
- 修理路径判据可靠：MITE 修理分支构造 `CraftingResult` 时确实传 `aconst_null` 作 recipe
- 全程用 `recipe.getCraftingResult(matrix)`，**无手工 `new CraftingResult(...)`**，`applicable_skillsets` 完整保留 → 技能限制未被绕过
- PLAN.md §2.2c 三条、§2.2d 上限与回落、§2.3d 去重键（含 `getUnmodifiedDifficulty()`）全部命中

### 3.1 网络包安全审核结果（本轮补做）

§2.2b 第 1–8 项逐项命中，无一缺失：

| 检查项 | 位置 | 结论 |
|---|---|---|
| 整体 `try/catch Throwable` | 两个包类共 4 处 | ✅ 已就位，见下方「承重结构」 |
| `instanceof MITEContainerCrafting` 先于 windowId | `RecipeSelectionHandler.java:26-29` | ✅ 顺序正确 |
| `canInteractWith(player)` | `:29` | ✅ |
| 索引双端边界（含负数 varint） | `:34` | ✅ |
| 每 tick 速率上限 | `:37-39, 70-82` | ✅ 且位于变更操作之前 |
| 幂等短路 | `:41-47` | ✅ |
| 输出指纹一致 | `:50-55` | ✅ 防伪造的实际闸门 |
| `clearRateState` 接线 | `Polymorph.java:27`（`onPlayerLoggedOut`）| ✅ 无泄漏 |

**四处 `catch (Throwable)` 是承重结构，勿删。** 已在代码内加注释固化理由。字节码证据：RIC 的 `NetServerHandlerMixin.handleCustomPayload` **异常表条目数 = 0**（offset 56 `readPacket` → 69 `apply`，裸调用，`74: return` 收尾），客户端侧 `NetClientHandlerMixin` 同构。任何 Throwable 原样上抛。交接文档原先把这条记为 BLOCKER 风险——**前提为真，但缓解已就位**，故它是「已正确处理」而非缺陷。

**线程模型已实证闭环**（原 PLAN.md §171/§307 声称「已确认」，本轮独立复核为真）：`Packet.canProcessAsync()` 字节码为 `iconst_0; ireturn`，且 `Packet250CustomPayload` **未 override**（javap 方法表计数 0）→ 恒走入队分支，分发在主线程 `processReadPackets`。**`HashMap` 无需并发保护，直接改容器状态安全。**

#### 已修（1 处真实缺陷）

`RecipeCandidateFinder.find()` 缺 `getRecipeOutput()` 非空守卫。`IRecipe.getRecipeOutput()` 无非空契约（`ShapedRecipes` 直接 `areturn` 字段），而 `find()` 的过滤条件查的是 `getCraftingResult().item_stack`——**两个不同字段**。`recipeOutput` 为 null 但 `getCraftingResult()` 正常的第三方 `IRecipe` 会进候选集，随后 `selectionOf()` 解引用 null → NPE，且发生在 **mixin redirect 内（该路径无 try/catch）**，会上抛进 `onCraftMatrixChanged`。已在循环首部加 `continue` 守卫。此类配方本就无法用指纹表达，排除它不损失可选性。

#### 修正前轮两处误判（均为审核者自身的错，非代码问题）

1. **「客户端可选中全表任意索引」不可利用。** redirect 从活矩阵重新推导候选，仅当 `matches()` 在候选集内认回时才采纳，否则回落 `candidates.get(0)`；随后 `recipe.matches` → `isRecipeForbidden` → `getCraftingResult` → `isCraftingResultForbidden` 全链复验。刷物品与绕过技能限制均不可达。存储侧接受任意索引无害。
2. **DoS 一项由 MEDIUM 下调、不改限速。** PLAN.md §605 的判断更准：`find()` 里 `getCraftingResult` 只对**已匹配**的少数配方执行，几百条配方的 `matches()` 全表扫描在主线程成本可忽略。前轮「40 次全量扫描/秒」把成本说重了。限速 2/tick 防的本就是 `onCraftMatrixChanged` 连带开销，它已在防。

#### ~~未修，留给阶段 C 决定~~ → 本轮已定案

`sendCurrentSelection` 在 `current == null` 时静默 return（`:86-88`），指纹不匹配的客户端拿不到纠正包，UI 可能与服务端真值长期不一致。

**定案：用 `recipeIndex == -1` 作哨兵表示「清除选择」。** 阶段 B 时这是 LOW（客户端无乐观更新，redirect 每次全量复验），但 PLAN.md §2.3d 第 3 点采纳乐观更新后**升级为真缺陷**：拒绝路径无回滚包，客户端乐观值永久粘住。

线协议可行性已 javap 复验：RIC `PacketByteBuf$1.writeVarInt` 用 `iushr`，`-1` 编 5 字节正常终止；`$2.readVarInt` 在 `numRead > 5` 才抛，恰好 5 字节可读回 → `-1` **可无损往返**。C2S 侧已有 `recipeIndex < 0` 守卫（`RecipeSelectionHandler:34`），哨兵仅用于 S2C 方向。实现随阶段 C 落地。

#### 已作废

「身份键改用 UUID」不可行。`EntityPlayer` 只有 `protected final String username`，无 UUID / GameProfile（javap 确认）。**1.6.4 无稳定 UUID**，用名字是唯一选择。offline-mode 下重连冒名者会继承前一玩家的选择，影响被 redirect 复验封顶（最坏是预选了另一条合法配方）。

#### 顺带修的

- `PolymorphCommand.java:51` 魔数 `14` → `RecipeCandidateFinder.MAX_CANDIDATES - 1`（数值等价，消除漂移风险）

#### ~~已知缺口~~ → 本轮已定案：明确豁免

项目零测试（`./gradlew build` 报 `:test NO-SOURCE`），与通用规则的 80% 覆盖率要求冲突。

**定案：明确豁免，不搭测试框架**，以「字节码复验 + 实机验收」替代覆盖率闸门（已写进 PLAN.md §5）。理由：整个表面与游戏 jar 字节码耦合，单测需重度 mock `CraftingManager` / `MITEContainerCrafting`，极易 mock 到失真——测试通过而实际行为错，比没有测试更危险。替代保障是每条 API 断言对权威 jar 逐条 javap 复验 + 三维度交叉审核 + 阶段验收含实机跑通。此豁免为本项目专属。

---

## 4. PLAN.md §7 已结案的一项

**「切换配方后 `SlotCrafting.crafting_result_index` 是否需要显式重置」→ 不需要。** 字节码证据链：

1. 置 `previous_crafting_result = null`
2. → `CraftingResult.haveEquivalentItemStacks` 返 false（该方法 offset 0-17 有双向 `ifnonnull` 兜底，**传 null 不 NPE**）
3. → `onCraftMatrixChanged` offset 36 的 `ifne` 不跳转，`SlotCrafting.setInitialItemStack` 被调用
4. → 其 offset 2-5 把 `crafting_result` 换成新结果；offset 108-126 传入 `player.getMinCraftingQuality(新item, 新applicable_skillsets).ordinal()` 给 `setCraftingResultIndex`
5. → `setCraftingResultIndex` offset 29-43 再用 `MathHelper.clamp_int` 夹到 `[getMinCraftingResultIndex, getMaxCraftingResultIndex]`（边界均由新结果现算）

三重保障，越界与品质错位均不可能。**我方代码零处引用 `crafting_result_index` / `setInitialItemStack`，这是正确的。**

---

## 5. 明确决定与已知缺口

### 已裁定不改：候选截断顺序
源 mod 在**原始遍历顺序**中保前 15 项、以原始首项回落；本移植**先排序再截前 15**、以排序首项回落。

不改的理由：PLAN.md §2.3d 本就因 1.6.4 配方无 namespace 而放弃了源 mod 的排序策略；§2.2 已论证配方注册顺序**非全序且脆弱**（`RecipeSorter.compareRecipes` 同类型同 size 返 0，相对顺序全凭插入顺序）。排序后截断反而确定性更强。仅在冲突数 > 15 时可见差异，实际极罕见。

### 已知缺口（阶段 C 补）
`SelectionStore.clearClient()` **有定义、零调用点**；`Handlers.Connection` 未接线。这与 `task-phase-b.md` 的规定一致（明写「放 Phase C」），**不是 writer 擅自省略**。

后果：跨服切换时 `clientSelection` 会带旧 `globalIndex` + 指纹过去，可能巧合命中新服某候选而静默选中。但 redirect 侧每次全量复验（`matches` → `isRecipeForbidden` → `getCraftingResult` → `isCraftingResultForbidden`），**不构成安全问题**，属 MINOR。

### 两个独立审核共同指出的冗余（NIT，无害）
选中配方的 `matches` / `getCraftingResult` 各被多调一次（`RecipeCandidateFinder` 里已跑过一遍）。原版 `ShapedRecipes`/`ShapelessRecipes` 实现确定性，无副作用。仅当第三方 `IRecipe` 带随机或副作用时才有隐患，当前无此样本。

---

## 6. 尚未做的验收（必须交给人）

PLAN.md §5 阶段 B 验收除编译外还要求**实机端到端跑通选择往返**，我无法执行。

### 6.0 曾经的死路：验收入口不通（已修）

**PLAN.md §541 称命令是「阶段 B 唯一触发入口」，但它原本走不通。** 三轮交叉审核都没发现，因为审核的是代码正确性，无人推演操作流程。

字节码证据：`MITEContainerCrafting.onContainerClosed`（`ContainerPlayer` **不 override**，2x2 同此）
- offset 4：`EntityPlayer.clearCrafting()`
- offset 29-54：遍历 `craft_matrix` 全部槽位 → `getStackInSlotOnClosing` → **`dropPlayerItem`**

即**关界面瞬间矩阵必然为空**；而聊天框只能在无 GUI 时打开。关掉工作台后 `openContainer` 退回 `ContainerPlayer`（确实 `extends MITEContainerCrafting`，`instanceof` 会过），但那是同样已清空的 2x2。故 `/polymorph conflicts` 恒报「无冲突」，`/polymorph select` 恒因候选集为空而失败。

**修法**：新增 `core/CandidateSnapshot.java`（每玩家最近一次**非空**候选快照）。
- redirect 在 `!world.isRemote` 分支写快照（客户端也跑该方法，单人模式同 JVM，两端都写会互相污染）
- **空候选不覆盖快照** —— 这一条是承重的：`onContainerClosed` 里 `setInventorySlotContents` 会再触发一次 `onCraftMatrixChanged`，若允许覆盖，刚关界面快照就没了
- 命令走 `resolveCandidates`：活矩阵优先，为空则回落快照
- `onPlayerLoggedOut` 里清理，与 `SelectionStore.clear` / `clearRateState` 同处

`select` 仍走 `RecipeSelectionHandler.select`，**安全校验链一条未减**（指纹复验查的是配方表而非活矩阵，空矩阵下正常通过）。

### 6.1 验收流程

```bash
./gradlew runClient    # 或 runServer
```

建议开创造模式（第 2 步材料会掉地上，稀有材料反复验很麻烦）：

1. 开工作台，摆出**有冲突**的材料（同一组输入匹配多条配方）
2. 关界面 —— 材料掉地上是**预期行为**，不是 bug
3. `/polymorph conflicts` → 应列出第 1 步的候选（读的是快照）
4. `/polymorph select <n>` → 切换选择
5. 重新开工作台，**摆回同样的材料** → 观察结果槽是否为第 4 步选中的那条

第 5 步同时验了 PLAN.md §2.2c 的「选择持久化 + 每次重新解析」——这正是原本最难验的一条。

命令权限已验证为 **0**（`CommandBase.canCommandSenderUseCommand` 字节码确认会把 `getRequiredPermissionLevel()` 返回值传给 `ICommandSender.canCommandSenderUseCommand(int, String)`），不会被 OP/作弊开关卡住。

需重点观察三件事：
1. 切换后**结果槽是否真的刷新**（验 §2.4 的 `previous_crafting_result = null` 机制）
2. **连续合成同一冲突配方，选择是否粘住**（验 §2.2c：候选集非空才回落、耗尽输入不丢选择）
3. 切到品质范围不同的配方后，取出物品的品质是否正确（验 §4 的结论）

**在此之前，阶段 B 只能算「编译验收通过、行为验收未做」。**

---

## 7. 子代理调度：踩过的坑

### 坑 1：agent 定义曾指向错误的 jar
三个定义（`polymorph.port-writer` / `port-scout` / `port-reviewer`）原本都让子代理用 `mite-named.jar` 做 javap 验证，`port-scout` 甚至把 `net.minecraft.item.crafting.CraftingManager` 写成正例——那正是 PLAN.md §0 的 ❌ 反例。**已全部改指 `.port/mitejar.txt`。**

### 坑 2：模型渠道死掉导致 9 次子代理全灭
定义的 `model` 首选 `super-gpt/*` 与 `super/claude-opus-5`，实测尝试记录：403、403、超时、连接错误，**从未走到可用渠道**。已改为：

- writer / scout：`tken/gpt-5.6-sol` 首选
- reviewer：`anthropic/claude-opus-5` 首选

**重要限制**：pi 在**启动时**把 agent 定义快照进内存。改盘上的定义**只对之后新启动的 pi 进程生效**，对正在运行的无效。

### 坑 3：pi 会自己再派一层子代理
`pi-subagents` 扩展是 ambient 加载的，顶层 pi 拿到 `subagent` 工具后会当 orchestrator 往下再派，而**嵌套层从 agent 定义 frontmatter 解析模型，顶层 `--model` 管不到它**。这是坑 2 反复发作的放大器。

**解法**：加 `-xt subagent` 显式剥掉该工具。

### 可用的调度命令

```bash
# writer（实现）
pi -p -a -xt subagent \
   --model tken/gpt-5.6-sol --thinking high \
   --append-system-prompt ~/.pi/agent/agents/polymorph.port-writer.md \
   "按 D:/code/polymorph_MITE/.port/task-phase-c.md 实现阶段 C"

# 只读审核
pi -p -a -xt subagent \
   --model tken/gpt-5.6-sol --thinking high \
   --append-system-prompt <审核提示文件> \
   "<审核任务>"
```

注意：
- `-p` 模式**输出缓冲到进程结束**。若 stdout 重定向失败，结果仍可从 session jsonl 取最后一条 assistant 文本：
  `~/.pi/agent/sessions/--D--code-polymorph_MITE--/<最新>.jsonl`
- Node 是 Windows 二进制，会把 `/tmp` 解析成 `D:\tmp`。给 Node 传路径时勿用 Git Bash 的 `/tmp`，改走 stdin。
- 跑 pi 期间**不要并发跑 gradle**，会撞文件锁。

### ClaudeCode 自己的子代理
Claude 家族审核也可用 ClaudeCode 内置子代理（用户已授权）。本轮三个并行派出，**两个死于基础设施故障**（一个 `thinking.length` 内部错误、一个 524 网关超时），成本较高。跨模型族刷 GPT 同源盲区确有价值，但要预算失败重派。

---

## 8. 下一步建议顺序

1. ~~补网络包安全审核~~ **已完成，见 §3.1。** 三个维度全部清零，1 处真实缺陷已修，编译已复验（`:compileJava` 实际执行，非缓存）
2. ~~补 EMI 兼容规格~~ **已完成，见 §9 与 `08-emi-integration.md`。**
3. ~~实机行为验收~~ **已完成（2026-08-09，用户跑通）。** 阶段 C 闸门已清。修复过的验收入口（§6.0 的 `CandidateSnapshot`）实证有效
4. ~~开工阶段 C~~ **代码已全部落地（2026-08-10），编译通过、产物已核，见 §10.3。**
5. ~~阶段 C 实机验收~~ **主干已通过（2026-08-10，用户跑通）。** 三轮才过，缺陷见 §10.4、§10.5
6. **← 当前位置**：补 C 的剩余验收项。按性价比排序：**专用服冒烟**（唯一可能藏运行期崩溃的口子）→ 三维度交叉审核 → EMI 第 2/4/5 项
7. 阶段 D（可选打磨）：本地化 JSON、~~自带贴图~~（**已提前完成，见 §11**）、右键选择输出、客户端配置项（`PolymorphConfig`）、`/polymorph scan`

原阶段 C 硬性前置摘要（实现时已逐条遵守，留档备查）：
   - `Gui.drawRect` 顶点 z 恒为 0 且 TAIL 时 `GL_DEPTH_TEST` 已开 → **绘制前必须 `glDisable(GL_DEPTH_TEST)`**，否则控件完全不可见；进出各 `glColor4f(1,1,1,1)`
   - 点击三方法齐拦（`mouseClicked`/`mouseMovedOrUp`/`mouseClickMove`）用吞噬闩锁，**复位放 `initGui`**（EMI 会 cancel `onGuiClosed`，见 §9）
   - 候选栏用**分页**而非 `glScissor` 滚动（PLAN.md §2.3d 第 5 点已决定，整条裁剪复杂度已从 PLAN.md 删除）
   - 滚轮须守卫**指针在候选栏矩形内**（与源 mod 的有意差异，EMI 兼容所迫，见 §9）
   - 只用 **ASCII 字面量**（dev 缺 `font/` 目录，CJK 抛 AIOOBE）
   - 结果槽坐标**动态定位**（`Slot.xDisplayPosition/yDisplayPosition`，均 public），不用硬编码表

---

## 9. EMI（retroEMI）兼容结论（本轮新增）

完整规格见 **`08-emi-integration.md`**。此前全部文档对 EMI 零规格——`PLAN.md` 只有一行「1.6.4 有 EMI，只移植 EMI」，且 `build.gradle` 无依赖、`run/mods/` 为空。

**证据基础**：对 maven 发布产物 `com.github.MinecraftIsTooEasy:EMI:1.1.27` 做 javap，非读 `retroEMI-MITE-master/` 源码。产物即运行时真值。

| # | 结论 | 影响 |
|---|---|---|
| 1 | EMI `CraftingManagerMixin` **只加 accessor 接口**（`getRecipes()`），零 Inject/Redirect/Overwrite | ✅ **不改配方表 → 全局索引 + 输出指纹方案安全**。最需确认的一条，结论是好的 |
| 2 | EMI 注入 `drawScreen` 的 **INVOKE 点**（`drawGuiContainerBackgroundLayer` / `ForegroundLayer`），非 TAIL | ✅ Polymorph 的 TAIL 在其后 → 控件画在 EMI 之上，无层级冲突 |
| 3 | EMI `GuiScreenMixin` 在 `handleMouseInput` **HEAD + cancellable** 注入；仅当 `EmiScreenManager.mouseScrolled` 返 true 才 cancel；**全类零 `Mouse.next()`** | ⚠️ 与 PLAN.md 滚轮方案同一位置。事件未被消费仍可读，但指针在 EMI 面板上时 EMI 先吃掉 → **已决定滚轮只在候选栏内响应** |
| 4 | EMI 在 `onGuiClosed` **HEAD + cancellable** 注入，打开 EMI 配方屏时 cancel 以保持容器存活 | ⚠️ **Polymorph 挂 `onGuiClosed` 的清理不执行** → 闩锁带「已吞」状态残留 → 后续点击被静默吞掉。**已决定复位改到 `initGui` TAIL** |

**集成不需要 id 映射**（与源 mod 的架构差异）：`EmiRecipe` 只有 `getId()`，`EmiCraftingRecipe` 不持有 `IRecipe`，`VanillaPlugin.addRecipeSafe` 的 `IRecipe` 参数只用于异常日志，索引未编入 id。→ 无反查路径，**但也不需要**：填充后 `onCraftMatrixChanged` 必然触发，按已落地的**输出指纹**在候选集认领即可。挂钩点 `EmiRecipeFiller.performFill(EmiRecipe, GuiContainer, EmiFillAction, int)` 是 public static。

**软依赖形态**：`fml.mod.json` 的 `depends` **不含 emi**；`build.gradle` 用 `compileOnly` + `localRuntime`（已接线并复验 `./gradlew build` 通过）。EMI 缺席时集成层整体跳过。

**待办**：EMI 的 `ShapedRecipesMixin` / `ShapelessRecipesMixin` / `IRecipeMixin` 是否改 `matches()` **本轮未验**。若改，PLAN.md §2.1「两端枚举一致性」前提需重验。列为阶段 C 前置抽验项。

---

## 10. 本轮修正的两处缺陷

### 10.1 许可证不一致（合规项，已修）

源 mod 是 **LGPL-3.0**，`fml.mod.json` 已正确声明 `LGPL-3.0-or-later`，但仓库根 `LICENSE` 原为模板残留的 **CC0 1.0**，而 `build.gradle` 的 `jar { from("LICENSE") }` 会把它打进发布产物 → 派生作品带错许可证文件。已换为 LGPL-3.0 全文。

### 10.3 阶段 C 落地清单

**已落地到 commit `ae3992c` 为止的六件交付物**，编译通过、产物已核（EMI 零泄漏、两个 mixin config 均在 jar、LGPL 全文随附）。

面板夹取、`visibleSlots`、`GuiOffsetAccess.polymorph$guiWidth()`、`drawStack` 的深度修复已于 `59c361a` 落地（§10.4）。

⚠️ **仍未落盘、仅为设计结论**：`core/PolymorphConfig.java`（客户端配置两开关）、`/polymorph scan`（静态扫配方表找真冲突）、右键候选格选中但不收起。三者都不是阻塞项，阶段 D 再做。

| 文件 | 职责 | 关键约束 |
|---|---|---|
| `core/ClientSelectionBridge.java` | 共通→客户端单向桥 | `S2CConfirmSelection.apply()` 经它影响 UI，不引客户端类型；服务端 `get()` 恒 null，**必须判空**。用数组持有可变状态（接口字段隐式 final） |
| `core/ClientSelectionState.java` | 候选集/选中项/展开态/页偏移/吞噬闩锁 | 复位以 `resetForNewScreen()` 为准，由 `initGui` TAIL 调；`visibleSlots` 由渲染侧按 GUI 宽度回填，翻页夹取用它而非固定 `PER_PAGE` |
| `client/gui/SelectorGeometry.java` | 几何 + 命中测试 | 绘制与命中共用，避免坐标漂移；结果槽运行期从 `Slot` 读；**`panelX` 夹进 GUI 边界**（越界会撞 EMI 侧边栏，见 §10.4） |
| `client/gui/SelectorRenderer.java` | 绘制 | 普通静态类非 mixin；GL 进出序列见 `R2`；`drawStack` 末尾必须 `glDisable(GL_DEPTH_TEST)`（`renderItemAndEffectIntoGUI` 内部 offset 205/319 各有 `glEnable` 无对应 disable）；全 ASCII 文案 |
| `client/gui/GuiOffsetAccess.java` | 暴露 `guiLeft`/`guiTop`/`xSize` | `GuiScreenMixin` 的目标是 `GuiContainer` 的父类，够不着子类 protected 成员。用接口而非扩 AW。**接口必须放在 mixin 包外**：mixin 包内的类只能由处理器加载，被直接引用即抛 `IllegalClassLoadError`（见 §10.5） |
| `mixin/GuiContainerMixin.java` | 绘制转发 + 三方法点击拦截 | tooltip 由 mixin 自己调（`protected` 天然可达）且最后画；闩锁复位放 `initGui` TAIL |
| `mixin/GuiScreenMixin.java` | 滚轮翻页 | 不 cancellable；不调 `Mouse.next()`；守卫含「指针在候选栏内」 |
| `integration/emi/EmiRecipeFillerMixin.java` | EMI 填充后按指纹认领 | `@Pseudo` + 独立 config（`required: false`）；整体 `catch Throwable` |
| ~~`core/PolymorphConfig.java`~~ | 客户端配置 | **未落盘**，仅设计：纯 JDK `Properties`，两个开关（总开关、滚轮开关）。见上方 ⚠️ |

**与设计稿的三处修正**（实现时发现）：

1. `PolymorphPackets` 原无发包 helper → 加 `sendSelect`，用已验证的 `Network.sendToServer`
2. 滚轮坐标换算**不需要** `ScaledResolution` → 照原版 `handleMouseInput` 字节码，四个字段皆 public
3. accesswidener 删掉 `GuiScreen.fontRenderer` → 它是 `GuiContainer` 的继承成员，静态类经 `GuiContainer` 引用会撞编译期访问问题，改用 public 的 `Minecraft.fontRenderer`

**未定项**：`PolymorphConfig` 的路径 `config/polymorph.properties` 依赖进程工作目录为 `run/`。dev 下成立，发布环境若读写位置不对，改用 `Minecraft.mcDataDir` 拼绝对路径（该字段未经 javap 复验）。

### 10.4 面板越界撞 EMI 侧边栏（实机发现，已修于 `59c361a`）

现象：工作台里候选图标被**另一个物品图标**压住一半。

成因：面板宽按固定 9 格算得 `9*18 + 2*2 + 2*8 = 182`，而 `GuiContainer.xSize` 是 **176** —— 面板比 GUI 本身还宽，必然伸出右边界，而 EMI 侧边栏就在那里且在本 mod 的 `drawScreen` TAIL **之后**绘制。属绘制顺序问题，**关深度、调 `zLevel` 一概无效**。

`PLAN.md §586` 早把「控件被面板遮挡」列为已知风险，但预设的是被 debuff 面板 / professions tooltip 遮，没预见到是自己越界撞上去的。

修法：可视格数按可用宽度算（`maxVisible`）、`panelX` 夹进 `[guiLeft, guiLeft + xSize - panelWidth]`、`ClientSelectionState.visibleSlots` 随之联动（否则「箭头说还能翻但翻了没变化」）。

### 10.5 鸭子接口放进 mixin 包 → 启动即崩（已修）

现象：`./gradlew runClient` 编译通过但启动崩，`Mixin transformation of ...mixin.GuiOffsetAccess failed`，根因是

```
IllegalClassLoadError: com.github.postyizhan.polymorph.mixin.GuiOffsetAccess is in a
defined mixin package com.github.postyizhan.polymorph.mixin.* owned by polymorph.mixins.json
and cannot be referenced directly
```

成因：`polymorph.mixins.json` 的 `package` 声明把整个 `...polymorph.mixin.*` 划为 mixin 包，包内每个类都只能由 mixin 处理器加载并应用到目标类。`GuiOffsetAccess` 是给 `GuiScreenMixin` 强转用的**鸭子接口**，需要被当普通类直接引用，二者冲突。

`./gradlew build` 抓不到这个错 —— 类加载期才校验，编译期无感。**凡需被直接引用的类型（鸭子接口、常量类、工具类）都不能放 mixin 包。**

修法：接口移到 `client/gui/GuiOffsetAccess.java`，签名不变，两个 mixin 加 import。

### 10.6 `R4-gpt-behavior-review.md` 证据基础可疑（已加警示）

R4 的 javap 片段用**分层命名空间**（`net.minecraft.client.gui.GuiButton`、`net.minecraft.client.audio.SoundManager`），正是 §7 坑 1 记的错 jar 问题。抽验 `GuiButton.setClickedSound` —— 扁平面下**确实存在**（`playClickedSound(net.minecraft.SoundManager)`），故 R4 **结论对、命名空间引用错**。已在 R4 顶部加警示：其余条目沿用前须逐条对 `.port/mitejar.txt` 复验。

---

## 11. 改用上游原始贴图（2026-08-10，用户指令）

用户指令：「改为使用原多态合成的材质 polymorph_plus-26.1.2」。此项原属阶段 D 可选打磨，且
`task-phase-c.md §6` 曾明令禁止 —— 该禁令已在原处标注被推翻，理由见下「消解的顾虑」。

### 11.1 资产

从 `polymorph_plus-26.1.2/common/src/main/resources/assets/polymorph_plus/textures/gui/sprites/`
**逐字节**复制 6 张 PNG 到 `src/main/resources/assets/polymorph/textures/gui/sprites/`（`cmp` 六张全通过）。
上游文件名与子路径原样保留，便于将来对上游 diff。同为 LGPL-3.0，无许可冲突。

| 文件 | 尺寸 | 用途 |
|---|---|---|
| `output_button.png` / `_highlighted` | 25×25 | 候选格：未选中 × 常态／悬停 |
| `current_output.png` / `_highlighted` | 25×25 | 候选格：选中 × 常态／悬停 |
| `selector_button.png` / `_highlighted` | 16×16 | 开关按钮：常态／悬停 |

IHDR 实读确认全部 depth=8、colortype=6（RGBA8）。

### 11.2 实现要点

- **`SelectorSprites.java`（新增）**：6 个 `ResourceLocation` 常量 + `blit()`。
  `Gui.drawTexturedModalRect` 的 UV 除数**硬编码为 /256**，对 25px／16px 图不可用 → 改用
  `Tessellator.instance` 手写归一化 0..1 UV。`blit()` 自行开关 `GL_BLEND`
  并重置 `glColor4f(1,1,1,1)`：斜面图四角透明，不混合会渲成黑块。
- **几何与像素同源**：`SelectorGeometry.CELL = SelectorSprites.CELL_PX`、
  `BUTTON_SIZE = SELECTOR_PX`。1px 边框经非整数缩放即毁，故必须 1:1，靠常量绑定而非人工对数。
- **四态查表** `cellSprite(selected, hover)` 对齐上游 `OutputWidget.renderWidget`；
  物品 `+4,+4` 内缩同上游。
- **箭头仍逐像素绘制**：上游 `SelectionWidget.drawArrow` 也是逐像素；换 `<`／`>` 字形在
  GUI scale 下与 25px 格子的比例会明显偏小。
- **面板底色已删**：格子贴图自带斜面边框，紧贴平铺即成工具条；多画一层底会在半透明格角透出杂色。

### 11.3 消解的顾虑（原禁令的依据已不成立）

1. `ResourceLocation` **三参**构造器 `(domain, path, verify)` 传 `verify=false` → 不进
   `resources_to_verify`，`verifyExistence()` 永不触及，`setErrorMessage` 无从触发。
2. 资源域 `polymorph` 已在 `Polymorph.java` 注册。`ModResourceManager.addResourcePackDomain`
   的实现仅 `HashSet.add`（javap 确认），不碰任何客户端类 → 双端入口调用对专用服安全。
3. retroEMI 在**同平台**用**两参**（带校验）构造器加载 `emi` 域 7 张贴图且正常工作
   （`EmiRenderHelper.java:37-43`），其 `dash.png` 实为 3×1 —— NPOT 亦无问题。

### 11.4 已核 / 未核

已核：`./gradlew build` 通过；6 张 PNG 与重编 class 均在 jar 内；IHDR 尺寸；
`Gui.drawRect` 出口状态为 TEXTURE_2D 开、BLEND 关（javap 确认 `3042`/`3553` 调用序），
与 `blit()` 自管 blend 衔接无冲突。

**未核：实机视觉**。斜面边框清晰度、四态悬停跟手程度、与 EMI 侧边栏并存的观感，都需进游戏开合成台确认。
