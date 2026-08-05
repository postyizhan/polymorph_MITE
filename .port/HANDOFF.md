# 交接文档：Polymorph → MITE 1.6.4 移植

本文件写给下一个接手的对话。规格以 `PLAN.md` 为准，本文件只记录**当前进度、已验证事实、以及踩过的坑**。

---

## 0. 一句话状态

阶段 A、B 的代码已落地并通过 `./gradlew clean build`；三个交叉审核维度中**两个已清零问题、一个未完成**；**实机行为验收尚未做**。阶段 C（客户端 UI）未开工。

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
| **网络包安全边界** | ❌ **未完成** | 两次派出均死于基础设施故障，**从未产出结论** |

### 已验证通过的关键点
- `@Redirect` 目标描述符与 `MITEContainerCrafting.onCraftMatrixChanged` 字节码常量池 `#72` 精确匹配；该方法内 `findMatchingRecipe` 调用点**唯一**，无需 `ordinal`
- `@Shadow private CraftingResult previous_crafting_result` 字段名/类型/可见性一致
- handler 第一步**无条件先调原版**，保住了 `repair_fail_condition` 重置副作用（PLAN.md §2.3b）
- 修理路径判据可靠：MITE 修理分支构造 `CraftingResult` 时确实传 `aconst_null` 作 recipe
- 全程用 `recipe.getCraftingResult(matrix)`，**无手工 `new CraftingResult(...)`**，`applicable_skillsets` 完整保留 → 技能限制未被绕过
- PLAN.md §2.2c 三条、§2.2d 上限与回落、§2.3d 去重键（含 `getUnmodifiedDifficulty()`）全部命中

### ⚠️ 下一个对话的第一优先级
**补做网络包安全审核**。它覆盖 PLAN.md §2.2b 第 1–8 项（包侧校验链）与刷物品/DoS 风险，是唯一未被独立审过的维度。需重点看：
- `C2SSelectRecipe.readPacket()` / `apply()` 是否整体 `try/catch Throwable`（BLOCKER：单人模式走 `MemoryConnection`，异常会 `ReportedException` 崩游戏；且 RIC 异常表只捕 `Exception` 不捕 `Error`）
- `S2CConfirmSelection.apply()` 客户端侧同样要 `catch Throwable`（`NetClientHandler.processReadPackets` 无异常表）
- `RecipeSelectionHandler` 的速率限制（每玩家每 tick ≤2 包）与 `clearRateState` 是否会泄漏
- `openContainer instanceof MITEContainerCrafting` 是否先于 windowId 比较（windowId 是小整数循环递增，会撞）
- `canInteractWith(player)` 是否校验
- `readVarInt` 可解出负数 → 索引下界是否校验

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

```bash
./gradlew runClient    # 或 runServer
```

进游戏后：
- `/polymorph conflicts` 列出当前矩阵的候选
- `/polymorph select <n>` 切换选择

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

1. **补网络包安全审核**（§3 的空白，唯一未审维度，含 BLOCKER 级风险点）
2. **实机行为验收**（§6，需人操作）
3. 落地上述两步发现的问题
4. 开工阶段 C：客户端 UI。注意 PLAN.md §3 的硬性前置——`Gui.drawRect` 顶点 z 恒为 0 且 TAIL 时 `GL_DEPTH_TEST` 已开，**绘制前必须 `glDisable(GL_DEPTH_TEST)`**，否则控件完全不可见；进出各 `glColor4f(1,1,1,1)`；点击必须三方法齐拦（`mouseClicked`/`mouseMovedOrUp`/`mouseClickMove`）用吞噬闩锁；候选栏用**分页**而非 `glScissor` 滚动（§2.3d 第 5 点已决定，可省掉整条裁剪复杂度）
