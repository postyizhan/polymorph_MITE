# 任务书：阶段 C —— 客户端 UI + EMI 集成

> ✅ **闸门已清（2026-08-09）**：阶段 B 实机行为验收由用户跑通，redirect 核心已实证可用。本任务书可以开工。

规格以 `PLAN.md` 为准，EMI 部分以 `08-emi-integration.md` 为准。本文只列**做什么**与**不许做什么**。

---

## 0. Ground Truth（违反即产出编译不过的代码）

编译面是**扁平命名空间**：`net.minecraft.GuiContainer` ✅ / `net.minecraft.client.gui.GuiContainer` ❌。

唯一权威 jar 路径存于 `.port/mitejar.txt`，RIC 存于 `.port/ricjar.txt`。**绝不要用** `FishModLoader/build/tmp/mite-named.jar`（分层命名空间，与编译面不符）。

```bash
javap -p -c -classpath "$(cat .port/mitejar.txt)" net.minecraft.GuiContainer
```

新增断言前必须对权威 jar 复验。`R4-gpt-behavior-review.md` 已因命名空间错误加了警示，引用其条目前须自验。

---

## 1. 交付物

```
core/ClientSelectionState.java      # 客户端候选列表 + 选中项 + 展开态 + 当前页
core/ClientSelectionBridge.java     # 共通接口，S2C apply() 经此改客户端状态
client/gui/SelectorRenderer.java    # 静态类：绘制 + 命中测试 + 分页
mixin/GuiContainerMixin.java        # 补齐（当前是空桩）
mixin/GuiScreenMixin.java           # 补齐（当前是空桩）
integration/emi/EmiRecipeFillerMixin.java   # 可选，软依赖
```

改动：`polymorph.mixins.json`（加 priority、EMI mixin 独立 config）、`PolymorphClient.java`（注册 `IConnectionListener`）、`S2CConfirmSelection.java`（哨兵 + bridge）、`RecipeSelectionHandler.java`（发哨兵包）。

---

## 2. 硬性约束（违反即行为错，逐条都有字节码依据）

### 2.1 GL 状态（否则控件根本画不出来）

`drawScreen` TAIL 时：矩阵已 `glPopMatrix` 回绝对屏幕坐标，`GL_LIGHTING` / `GL_DEPTH_TEST` / `GL_RESCALE_NORMAL` 全开，standard item lighting 开，**`glColor4f` 与绑定贴图处于未定义状态**。

- **必须** `glDisable(GL_DEPTH_TEST)`：`Gui.drawRect` 是 `public static`，顶点 z 恒为 0，而 GUI 背景已在 z=0 写过深度，depth func 为 `GL_LESS` → 不关就完全不可见。
- **必须**进出各 `glColor4f(1,1,1,1)`：否则文字图标串色。
- `Gui.drawRect` 自身留下 BLEND 关、TEXTURE_2D 开、绑定上一张贴图 → 每次调用后重设。
- 退出时**精确复现** TAIL 契约状态（LIGHTING / DEPTH_TEST / RESCALE_NORMAL 开 + `enableStandardItemLighting`）——`InventoryEffectRenderer` 等子类在 super 返回后还要画，它们假设这套状态。

完整推荐序列见 `R2-gui-review.md`「推荐的完整正确 GL 序列」。

### 2.2 点击拦截三方法齐拦 + 闩锁复位位置

`GuiScreen.handleMouseInput` 有三条互斥分发路径：`mouseClicked`（按下）/ `mouseMovedOrUp`（释放）/ `mouseClickMove`（按住移动）。只拦第一条会造成「按下被吞、释放泄漏」→ `field_94074_J` 双击标记残留、`clickedSlot` / `draggedStack` 不复位 → 幽灵槽位操作。

用一个吞噬闩锁记录被吞的 button，三方法一起按闩锁 cancel。

**闩锁复位放 `initGui` TAIL，不能只靠 `onGuiClosed`。** EMI 在 `onGuiClosed` HEAD cancellable 注入，玩家开 EMI 配方屏时会 cancel 它 → 复位不执行 → 闩锁带「已吞」状态残留回原界面 → 后续点击被静默吞掉。`initGui` 每次界面重建必调，EMI 在此处不 cancel。

touchscreen 模式下 `mouseClicked` 根本不被调用 → **声明不支持**，不做兼容。

### 2.3 滚轮（便利项，非主交互）

`GuiScreen.handleMouseInput()V` HEAD，**不 cancellable**，读 `Mouse.getEventDWheel()`。**不要调 `Mouse.next()`**。

守卫三条同时成立才响应：`(Object) this instanceof GuiContainer` + 面板已展开 + **指针在候选栏矩形内**。

第三条是与源 mod 的**有意差异**：EMI 在同一位置 HEAD cancellable 注入，指针在其面板上时先消费滚轮（`EmiScreenManager.mouseScrolled` 返 true 才 cancel，否则放行；EMI 全类零 `Mouse.next()`，事件仍可读）。保留源 mod 的「屏幕任意位置生效」会让翻页时灵时不灵。

### 2.4 分页，不做滚动裁剪

每页 9 项 + 左右箭头逐项移动 `scrollOffset`，候选上限 15（`RecipeCandidateFinder.MAX_CANDIDATES`）。**不实现 `glScissor`** —— 只画当前页天然不出界，PLAN.md 原有的 scissor 换算段已删除。

### 2.5 只用 ASCII 字面量

dev 资源缓存缺整个 `font/` 目录（`glyph_sizes.bin` 与 `unicode_page_*.png` 均无），`FontRenderer.unicodeFlag` 在 `lang:en_US` 下恒 false，CJK codepoint 会撞长度 256 的 `charWidth` 数组抛 AIOOBE。中文文案留阶段 D，且**无法在 dev 验收**。

### 2.6 侧别隔离

- `ClientSelectionState` / `SelectorRenderer` **只**被 `PolymorphClient` 与 client mixin 引用。
- `S2CConfirmSelection.apply()` 改客户端状态**必须**经 `ClientSelectionBridge` 共通接口 + 客户端侧注册实现，**不得**直接引用客户端类型（否则 dedicated server 上 JVM 校验时可能 `NoClassDefFoundError`）。
- `IConnectionListener` 注册放 `PolymorphClient`（参数 `NetClientHandler` 是客户端类型），**不放** `Polymorph`。
- 共通类的签名与字段类型不得出现客户端类型，lambda 亦不得捕获。

### 2.7 绝不跳 mixin 调用

把 `this` 强转成另一个 mixin 类型编译期即失败；用 `(Object)` 骗过编译器则运行时必 `ClassCastException`（mixin 类应用后不作为独立运行时类型存在）。绘制逻辑抽到普通静态类，mixin 只做转发。`instanceof` 跨类型判断需 `(Object) this instanceof Xxx` 中转。

---

## 3. 实现要点

### 3.1 结果槽定位：动态，不硬编码

遍历 `container.inventorySlots` 找 `instanceof SlotCrafting`，取 `slot.xDisplayPosition` / `yDisplayPosition`（均 public，已 javap 复验），绝对坐标 = `guiLeft + x` / `guiTop + y`。

`guiLeft` / `guiTop` 是 `GuiContainer` 的 `protected int`，**不在 accesswidener 内** → mixin 用 `@Shadow` 读出后**当参数传给** `SelectorRenderer`。不要为此扩 accesswidener。

预期值（仅作实机断言参考，不写进代码）：`ContainerWorkbench` = 124,35；`ContainerPlayer` = 144,36。

### 3.2 画 ItemStack

```java
RenderHelper.enableGUIStandardItemLighting();   // 不是 enableStandardItemLighting
GuiContainer.itemRenderer                        // protected static，按静态字段访问
    .renderItemAndEffectIntoGUI(fontRenderer, textureManager, stack, x, y);
    .renderItemOverlayIntoGUI (fontRenderer, textureManager, stack, x, y);
```

`textureManager` 从 `Minecraft.getMinecraft().getTextureManager()` 取（public）。`fontRenderer` 走 accesswidener 放开的 `GuiScreen.fontRenderer`。`zLevel` 设 200 再复位。

tooltip 用 **3 参** `drawItemStackTooltip(stack, mouseX, mouseY)`。**不要**用 4 参重载传伪造 slot——它含 MITE 合成专用逻辑（会强转 `SlotCrafting` 并改 `crafting_result_shown_but_prevented`）。

### 3.3 交互行为（对齐源 mod）

- 打开按钮**仅在候选数 > 1 时显示**，0 或 1 个候选时完全隐藏（含命中测试）。
- **乐观更新**：点击即本地置选择 + 刷新结果槽，同时发 C2S；收到确认则确认，收到 `recipeIndex == -1` 哨兵则回滚为服务端值。
- 选中后**自动收起**面板。
- 展开时**点击面板外 → 收起并吞掉该次点击**。
- 按钮音效留阶段 D（`GuiButton.setClickedSound(String,float,float)` / `playClickedSound(SoundManager)` 在扁平面下已复验存在）。

### 3.4 哨兵协议

`S2CConfirmSelection` 的 `recipeIndex == -1` 表示「清除选择」，客户端收到即清空本地选择并刷新结果槽。

服务端在 `RecipeSelectionHandler.sendCurrentSelection` 的 `current == null` 分支（当前 `:86-88` 静默 return）改为发哨兵包，否则乐观更新的拒绝路径无法回滚。

varint 负数已复验可行：`PacketByteBuf$1.writeVarInt` 用 `iushr`（`-1` 编 5 字节），`$2.readVarInt` 在 `numRead > 5` 才抛，恰好 5 字节可读回。C2S 侧已有 `recipeIndex < 0` 守卫（`RecipeSelectionHandler:34`），哨兵仅走 S2C 方向。

### 3.5 EMI 集成（软依赖）

挂 `dev.emi.emi.registry.EmiRecipeFiller.performFill(EmiRecipe, GuiContainer, EmiFillAction, int)`（public static）。

**不做 id 映射**：`EmiRecipe` 只有 `getId()`，`EmiCraftingRecipe` 不持有 `IRecipe`，索引未编入 id。改为拿 `EmiRecipe.getOutputs()` 首个 `EmiStack` 换出**输出指纹**（itemID + subtype + stackSize），在候选集里按指纹认领并发 C2S。填充后 `onCraftMatrixChanged` 必然已跑，候选集已是新矩阵的。无需 JEI 那种握手包。

指纹在候选集无匹配时**不发包、不改选择**（被 `isRecipeForbidden` 挡掉或超 15 截断），静默沿用现有选择。

软依赖形态：`fml.mod.json` 的 `depends` **不加 emi**；EMI mixin 放**独立 config** 或用 `@Pseudo` / 条件加载，EMI 缺席时不得导致 mixin apply 失败；集成层类不得被共通类或核心类引用。

`build.gradle` 已接线 `compileOnly` + `localRuntime "com.github.MinecraftIsTooEasy:EMI:1.1.27"`（已复验 `./gradlew build` 通过）。

### 3.6 mixin 优先级

`polymorph.mixins.json` 显式声明 `"priority"`。EMI 的 config 未声明（默认 1000），共存顺序应可预测而非偶然。

---

## 4. 开工前置抽验 —— ✅ 已完成（2026-08-09）

EMI 的 `recipe.ShapedRecipesMixin` / `ShapelessRecipesMixin` / `IRecipeMixin` **均未改 `matches()`**：`javap -v` 三者的注解表只有 `@Mixin(...)`，零 `@Inject` / `@Redirect` / `@Overwrite` / `@ModifyVariable`，与 `CraftingManagerMixin` 同构（纯挂接口加 accessor）。

→ `PLAN.md §2.1`「两端枚举一致性」前提在 EMI 在场时成立，「客户端自行枚举候选」架构安全。**无剩余前置，可直接开工。**

---

## 5. 验收 —— 主干已通过（2026-08-10，用户实机确认「测试可用」）

1. ✅ `./gradlew build` 通过（`:compileJava` 实际执行，非缓存）。
2. ✅ **客户端实机**：EMI 在场，控件绘制正常、点击响应正常。经三轮实机才过，两处只有实机才暴露的缺陷见 `HANDOFF.md §10.4`（面板越界撞 EMI 侧边栏）与 `§10.5`（鸭子接口放 mixin 包致启动崩）。
3. ⬜ **专用服冒烟**：`MITE-HDS.jar` 起一次服，无 `NoClassDefFoundError` / mixin config error（验侧别隔离）。**未跑** —— 客户端跑通不能替代：客户端 JVM 两侧类都在，缺失只在专用服暴露。这是仍可能藏运行期崩溃的主要口子。
4. 🔶 **`08-emi-integration.md §4` 五项 EMI 验收**：第 1、3 项随主干通过；前置「FML 是否发现 classpath mod」已由启动日志结案；第 2、4、5 项未单独验，逐项标注见该节。
5. ⬜ 交叉审核：GL 状态泄漏、点击边界、侧别隔离三个维度。

---

## 6. 不许做

- 不动 `src/` 下阶段 A/B 已落地且已审核的代码，除本文 §1 列出的四处改动。
- 不修改 `FishModLoader/`、`polymorph_plus-26.1.2/`、`retroEMI-MITE-master/`（只读参考）。
- 不搭测试框架（`PLAN.md §5` 已明确豁免 80% 覆盖率，理由在该节）。
- ~~不引入自带贴图（`ResourceLocation` 缺失资源会触发 `Minecraft.setErrorMessage`）；纯代码绘制，贴图留阶段 D。~~
  **已被用户指令推翻（2026-08-10）**：改用上游 `polymorph_plus-26.1.2` 原始贴图，实现见
  `client/gui/SelectorSprites.java`。当初顾虑的 `setErrorMessage` 已消解，依据三条：
  ① `ResourceLocation` 三参构造器传 `verify=false` 即不进 `resources_to_verify`；
  ② 资源域 `polymorph` 已在 `Polymorph.java` 注册（`addResourcePackDomain` 仅 `HashSet.add`，服务端安全）；
  ③ retroEMI 在同平台用**两参**（带校验）构造器加载 `emi` 域贴图且正常工作。
- 不实现 `glScissor` 滚动。
- 不为 `guiLeft` / `guiTop` 扩 accesswidener。
- 不加 EMI 硬依赖。
