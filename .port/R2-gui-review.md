# R2 交叉审核：客户端 GUI 注入与渲染

审核范围：仅客户端 GUI 注入点与渲染。不含服务端逻辑、不含网络包。
Ground truth：`$(cat /tmp/mitejar.txt)`（扁平命名空间，带字节码）。
被审对象：`.port/PLAN.md` §3「客户端 GUI 注入点」+ `.port/06-gui-verified.md`。

结论摘要：**2 个 BLOCKER、4 个 MAJOR、4 个 MINOR**。滚轮方案正确；GL 状态描述不完整且有实际会导致「画不出来 / 串色」的漏项；点击拦截不完整；双画规避方案既有编译陷阱又达不到目标；侧别隔离是最严重的一条。

---

## 问题 1：滚轮 —— `GuiScreen.handleMouseInput()` HEAD 读 `Mouse.getEventDWheel()`

### 已确认（方案可行，且有原版先例）

`GuiScreen.handleInput()` 字节码：

```text
  public void handleInput();
      11: invokestatic  #189   // org/lwjgl/input/Mouse.next:()Z
      14: ifeq          24
      17: aload_0
      18: invokevirtual #192   // handleMouseInput:()V
      21: goto          0
      24: invokestatic  #195   // Keyboard.next:()Z
```

`Mouse.next()` 只在 `handleInput()` 里调，且 `handleMouseInput()` 仅在 `next()` 返回 true 的分支被调用一次。因此进入 `handleMouseInput()` 时 LWJGL「当前事件」必然有效。

`GuiScreen.handleMouseInput()` 全量字节码（0..220）内 LWJGL 调用只有：

```text
   0: Mouse.getEventX()
  21: Mouse.getEventY()
  41: Mouse.getEventButton()
  74: Mouse.getEventButtonState()
```

**没有 `Mouse.next()`**，也没有 `getEventDWheel()`。HEAD 与 TAIL 都对应同一个当前事件。`getEventDWheel()` 是纯读取器，不推进事件队列，不会破坏原版后续的 `getEventButton()` 等读取。

原版先例（这是最强证据）：

```text
net.minecraft.GuiContainerCreative:
  public void handleMouseInput();
       1: invokespecial #534   // InventoryEffectRenderer.handleMouseInput:()V
       4: invokestatic  #539   // org/lwjgl/input/Mouse.getEventDWheel:()I
```

原版在 `super.handleMouseInput()` **之后**读 `getEventDWheel()` 并正常工作，反证事件在整个 `handleMouseInput` 生命周期内都有效。`GuiSlot` 在 469 处自己调 `Mouse.next()`、475 处读 `getEventDWheel()`，属于独立事件循环，与本方案无关。

PLAN §3 表格中「原版丢弃了它」这句话对 `GuiScreen` 成立，但不该被理解成「1.6.4 没人读滚轮」。

### MINOR-1：注入目标只能是 `GuiScreen`，必须加类型与状态双重守卫

`GuiContainer` 方法列表中**没有** `handleMouseInput`（已 javap 确认），所以只能 mixin `GuiScreen`。这意味着钩子会在聊天框、主菜单、创造模式物品栏等**每一个** GuiScreen 上触发。

建议：

```java
@Inject(method = "handleMouseInput", at = @At("HEAD"))
private void polymorph$wheel(CallbackInfo ci) {
    if (!((Object) this instanceof GuiContainer)) return;
    if (!SelectorRenderer.isActive()) return;          // 控件未展开则不吃滚轮
    int d = org.lwjgl.input.Mouse.getEventDWheel();
    if (d != 0) SelectorRenderer.onWheel(d > 0 ? 1 : -1);
}
```

注意 `(Object) this instanceof` 的强转（见问题 4 的 MINOR-4）。

另外：**不要 cancellable**。`GuiContainerCreative.handleMouseInput` 依赖 super 正常返回；取消会破坏创造模式滚动。既然 `getEventDWheel` 不消费事件，原版滚轮逻辑（creative 标签滚动）与我们并存时会**同时**响应同一次滚动。若在创造模式下不需要选择器（本 mod 只关心工作台/背包合成），上面的 `isActive()` 守卫已经隔离了。

---

## 问题 2：`GuiContainer.drawScreen(IIF)V` TAIL 的 GL 状态

### 逐条核对 PLAN 的四点断言

`drawScreen` 完整范围 `0..666`，尾部字节码：

```text
 592: invokestatic  #277   // GL11.glPopMatrix()
 595..648: theSlot != null → drawItemStackTooltip(stack, mx, my, theSlot)
 651: sipush 2896
 654: invokestatic  #135   // GL11.glEnable(GL_LIGHTING)
 657: sipush 2929
 660: invokestatic  #135   // GL11.glEnable(GL_DEPTH_TEST)
 663: invokestatic  #292   // RenderHelper.enableStandardItemLighting()
 666: return
```

| PLAN 断言 | 结论 | 证据 |
|---|---|---|
| 矩阵已 popMatrix 回到绝对屏幕坐标 | **已确认** | 唯一 push 在 53（`glTranslatef(guiLeft, guiTop, 0)` @62），592 pop 与之配对 |
| `GL_LIGHTING` 开 | **已确认** | 651/654 `glEnable(2896)` |
| `GL_DEPTH_TEST` 开 | **已确认** | 657/660 `glEnable(2929)` |
| standard item lighting 开 | **已确认** | 663 `RenderHelper.enableStandardItemLighting()`（注意是世界版，不是 GUI 版） |

四点都对。但**漏掉的比说对的更致命**。

### BLOCKER-1：`GL_DEPTH_TEST` 开 + `Gui.drawRect` 是 static（z 恒为 0）→ 半透明矩形画不出来

`Gui.drawRect` 签名是 `public static void drawRect(int,int,int,int,int)`（javap 确认）。static 方法访问不到实例字段 `zLevel`，所以顶点 z 恒为 0。而 TAIL 时 `GL_DEPTH_TEST` 已被 660 重新打开，默认 depth func 为 `GL_LESS`。GUI 背景与槽位已经在 z=0 写过深度，新画的 z=0 几何体**深度测试失败，直接不可见**（或呈现随机撕裂）。

这也解释了为什么原版每次要画平面元素前都先 `glDisable(2929)`：

```text
GuiContainer.drawScreen  186: glDisable(2896)  192: glDisable(2929)   // 槽位高亮前
GuiContainer.func_102021_a  20: glDisable(2896)  26: glDisable(2929)  // tooltip 前
```

PLAN 里「画平面控件前需 disable lighting/depth」这句是对的，但它被写成了「建议」而非**硬性前置条件**。按现在的措辞，实现方很可能先写 `drawRect` 再补状态，然后花几小时 debug「为什么什么都没画出来」。

### BLOCKER-2：`glColor4f` 与当前绑定贴图在 TAIL 处于未定义状态

`drawScreen` 内最后一次显式设色是 109..113 的 `glColor4f(1,1,1,1)`，位置在槽位循环**之前**。之后 `drawSlotInventory` → `drawItemStack` → `RenderItem.renderItemAndEffectIntoGUI` → `renderItemOverlayIntoGUI` → `fontRenderer` → `drawItemStackTooltip` 全都会改颜色和绑定贴图，且**没有任何一处在 TAIL 前把颜色恢复成白色**。

后果：
- `Gui.drawRect` 在 91..117 会 `glEnable(3042)` / `glDisable(3553)` / `glBlendFunc(770,771)` / `glColor4f(...)`，它自己设色，所以 rect 本身不受影响；
- 但 `fontRenderer.drawString` 和 `RenderItem` 会继承残留颜色 → 文字/图标**串色**；
- `drawRect` 结束时 171 `glEnable(3553)` / 180 `glDisable(3042)`，留下 **BLEND 关闭、TEXTURE_2D 开启、绑定的还是上一张贴图**。紧接着画图标就会用错贴图。

PLAN 完全没提颜色与贴图绑定。

### MAJOR-1：`GL_RESCALE_NORMAL` 在 TAIL 是**开启**的，PLAN 未提

```text
  23: ldc #105 (32826)  25: glDisable(32826)   // 开头关掉
  73: ldc #105 (32826)  75: glEnable(32826)    // push 块内又打开
  （之后无任何 32826 操作）
```

TAIL 时 `GL_RESCALE_NORMAL` = 开。而原版 tooltip 路径 `func_102021_a` 进入时第一件事就是 `glDisable(32826)`（offset 9/11），退出时 618 再 `glEnable`。如果你在 TAIL 直接画东西而不管它，遇到带缩放的物品渲染会有法线错误导致光照异常。

### MAJOR-2：`GL_ALPHA_TEST` 与 `glScissor` 都不在 `drawScreen` 的控制范围内

grep `glScissor|3008|glAlphaFunc` 在 `GuiContainer` 整个类里**零命中**。含义两条：

1. `GL_ALPHA_TEST`(3008) 的状态完全由上游（`EntityRenderer` 的 GUI pass）决定，`drawScreen` 不碰。你不能假设它是开或关；画带透明像素的贴图前必须自己 `glEnable(3008)` + `glAlphaFunc`。
2. **1.6.4 的 GuiContainer 没有任何裁剪机制。** PLAN 阶段 C.2 要做「候选条 + 滚动」，滚动列表必须裁剪，而这里你只能自己调 `GL11.glScissor`。`glScissor` 工作在**物理像素**坐标系、原点在左下角，而 GUI 是缩放后的逻辑坐标、原点左上角。必须经 `ScaledResolution` 换算：

```java
ScaledResolution sr = new ScaledResolution(mc.gameSettings, mc.displayWidth, mc.displayHeight);
int f = sr.getScaleFactor();
GL11.glEnable(GL11.GL_SCISSOR_TEST);
GL11.glScissor(x * f, (sr.getScaledHeight() - (y + h)) * f, w * f, h * f);
```

PLAN 对滚动裁剪只字未提，这是阶段 C 会直接卡住的一处。

### MAJOR-3：TAIL 处 `zLevel` 已复位为 0，且不能靠它压过物品图标

`drawItemStack` 字节码：

```text
   9: ldc_w 200.0f   12: putfield zLevel
  18: ldc_w 200.0f   21: putfield RenderItem.zLevel
  ...
  82: putfield zLevel            // 恢复
  89: putfield RenderItem.zLevel // 恢复
```

即 `this.zLevel` 和 `itemRenderer.zLevel` 在 TAIL 时都已回到 0。你若想让控件盖住鼠标上拖拽的物品（z=200 时画的），**不能**只靠调 `zLevel`——因为一旦你按 BLOCKER-1 关掉了 depth test，绘制顺序就是唯一的层级决定因素。这反而是好事：关掉 depth 后「后画的在上」，`zLevel` 只影响仍开着 depth 的路径。明确写清，避免实现方在 `zLevel` 上做无效努力。

### 推荐的完整正确 GL 序列（TAIL 内）

```java
// ===== 进入：把 TAIL 的「世界物品渲染态」压成「平面 GUI 态」 =====
GL11.glPushMatrix();                                  // 保险：任何 translate 都可回滚
GL11.glDisable(GL11.GL_LIGHTING);                     // 2896，TAIL 时为开
GL11.glDisable(GL11.GL_DEPTH_TEST);                   // 2929，TAIL 时为开 —— 必需，见 BLOCKER-1
GL11.glDisable(GL12.GL_RESCALE_NORMAL);               // 32826，TAIL 时为开 —— 见 MAJOR-1
RenderHelper.disableStandardItemLighting();           // 抵消 663
GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);               // 清残留颜色 —— 见 BLOCKER-2
GL11.glEnable(GL11.GL_BLEND);
GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);   // 770, 771

// ---- (1) 半透明背板 ----
// drawRect 自带 enable/disable BLEND 与 disable TEXTURE_2D，且退出时留下
// BLEND=off / TEXTURE_2D=on，所以之后要重设
Gui.drawRect(x, y, x + w, y + h, 0xC0101010);
GL11.glEnable(GL11.GL_BLEND);
GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

// ---- (2) 可选：滚动裁剪 ----
// 见 MAJOR-2 的 glScissor 换算；用完 glDisable(GL11.GL_SCISSOR_TEST)

// ---- (3) 物品图标 ----
RenderHelper.enableGUIStandardItemLighting();   // 注意：GUI 版，不是 enableStandardItemLighting
GL11.glEnable(GL11.GL_DEPTH_TEST);              // RenderItem 需要 depth 才能正确画 3D 方块图标
GL11.glEnable(GL11.GL_LIGHTING);
itemRenderer.zLevel = 200.0F;                   // 把图标抬到背板之上
RenderItem.renderInFrame = false;
itemRenderer.renderItemAndEffectIntoGUI(fontRenderer, mc.getTextureManager(), stack, ix, iy);
itemRenderer.renderItemOverlayIntoGUI(fontRenderer, mc.getTextureManager(), stack, ix, iy);
itemRenderer.zLevel = 0.0F;
GL11.glDisable(GL11.GL_LIGHTING);
GL11.glDisable(GL11.GL_DEPTH_TEST);
RenderHelper.disableStandardItemLighting();
GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

// ---- (4) 文字 ----
fontRenderer.drawStringWithShadow(text, tx, ty, 0xFFFFFF);
GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);   // FontRenderer 会改色，画完清掉

// ---- (5) tooltip：最后画，且它自带完整状态管理 ----
// 3 参重载字节码：0..5 = aconst_null + 调 4 参，即 slot=null，MITE SlotCrafting
// 分支被跳过。已确认安全。但它是 protected，普通静态类调不到（见问题 4）。
this.drawItemStackTooltip(stack, mouseX, mouseY);

// ===== 退出：把 TAIL 契约状态还原，否则污染下一帧 =====
GL11.glDisable(GL11.GL_BLEND);
GL11.glEnable(GL11.GL_RESCALE_NORMAL);        // 32826
GL11.glEnable(GL11.GL_LIGHTING);              // 2896
GL11.glEnable(GL11.GL_DEPTH_TEST);            // 2929
RenderHelper.enableStandardItemLighting();    // 与 663 一致
GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
GL11.glPopMatrix();
```

关键原则：**你必须把 651/657/663 建立的状态在退出时精确复现**，因为 `InventoryEffectRenderer` / `GuiInventory` / `GuiContainerCreative` 在 super 返回后还会继续画东西，它们假设的就是这套状态。

---

## 问题 3：`mouseClicked(III)V` HEAD + cancellable 的覆盖面

### 已确认：能完全吞掉「按下」

```text
  protected void mouseClicked(int, int, int);
       0: aload_0
       1: iload_1  2: iload_2  3: iload_3
       4: invokespecial #659   // GuiScreen.mouseClicked:(III)V
       7..  （GuiContainer 自己的槽位/拖拽逻辑）
```

`super.mouseClicked` 在 offset 4，是方法体第一件事。HEAD 处 `ci.cancel()` 会同时跳过 `GuiScreen` 的按钮分发和 `GuiContainer` 的槽位处理。就「按下」这一路径而言，**吞噬是完整的，已确认**。

`GuiInventory` 未 override `mouseClicked`（javap 只列出 `initGui` / `drawScreen`），所以 `ContainerPlayer` 2x2 路径由父类 mixin 覆盖，无遗漏。

### BLOCKER-3（真正的问题）：只拦 `mouseClicked` 会造成「按下被吞、释放泄漏」的状态不一致

`GuiScreen.handleMouseInput()` 有**三条**互斥的鼠标分发路径：

```text
  74: Mouse.getEventButtonState()
  77: ifeq 133                          → 释放/移动分支
  ...
 127: invokevirtual #244   mouseClicked:(III)V         // 按下
 130: goto 220
 133: iload_3  134: iconst_m1  135: if_icmpeq 181
 ...
 175: invokevirtual #246   mouseMovedOrUp:(III)V       // 释放（button != -1）
 178: goto 220
 181..217:
 217: invokevirtual #248   mouseClickMove:(IIIJ)V      // 按住移动
 220: return
```

只 hook `mouseClicked` 意味着 **`mouseMovedOrUp` 与 `mouseClickMove` 照常送进容器**。

具体的不一致场景，用 `mouseMovedOrUp` 字节码印证：

```text
GuiContainer.mouseClicked:
  84: putfield #686   // field_94074_J  （双击标记，在 mouseClicked 里被赋值）
  87: aload_0  88: iconst_0  89: putfield #62  // field_94068_E 复位

GuiContainer.mouseMovedOrUp:
  86: aload_0  87: getfield #686   // 读 field_94074_J
  90: ifeq 274
  93: aload 4  95: ifnull 274      // slot != null
  98: iload_3  99: ifne 274        // 左键
 102..115: Container.func_94530_a(null, slot)
 118: invokestatic isShiftKeyDown()
 ...（进入 handleMouseClick 的收集逻辑）
```

1. **`field_94074_J` 残留**：`mouseClicked` 被取消后它保留上一次点击的值。若上一次是双击，下一次「被吞的按下 + 泄漏的释放」会让 `mouseMovedOrUp` 走进双击收集分支，对控件下方的槽位执行 `handleMouseClick`。这是幽灵槽位操作。
2. **`clickedSlot` / `draggedStack` / `field_94076_q`(右键拖拽分割) / `field_94077_p`(拖拽槽集合) 全部不被复位**。玩家在原版拖拽进行中把鼠标移到控件上松手 → `mouseMovedOrUp` 提交这次拖拽。轻则物品分布不符预期，重则与服务端 `Container` 状态分叉。
3. **`mouseClickMove` 泄漏**：按住左键从控件上拖过，原版会继续对控件遮挡下的槽位做拖拽多选。
4. **touchscreen 模式**：`handleMouseInput` 87..107（按下）与 148..165（释放）用 `field_92018_d` 计数器提前 `return`，`mouseClicked` 根本不会被调用。这条路径我们的 HEAD 钩子也看不到 —— 不构成 bug，但意味着 touchscreen 下选择器**完全无法点击**。需要显式声明为不支持，或改走 `handleMouseInput` 层拦截。
5. **`keyTyped` / `checkHotbarKeys` 未拦**：控件覆盖槽位时，数字键 1-9 仍会对下方槽位快速移动。MINOR，但会让「点不到但按键能操作」显得诡异。

### 建议修法

引入一个「吞噬闩锁」，三个方法一起拦：

```java
// 非 mixin 的普通类里
public static int swallowedButton = -1;

// mouseClicked HEAD, cancellable
if (SelectorInput.click(mouseX, mouseY, button)) {
    SelectorInput.swallowedButton = button;
    ci.cancel();
}

// mouseMovedOrUp HEAD, cancellable
if (SelectorInput.swallowedButton == button) {
    SelectorInput.swallowedButton = -1;
    ci.cancel();
}

// mouseClickMove HEAD, cancellable
if (SelectorInput.swallowedButton == button) ci.cancel();

// onGuiClosed / initGui 里把 swallowedButton 重置为 -1
```

这样按下-移动-释放三段被当成一个整体吞掉，容器状态不会半途被污染。

---

## 问题 4：双 mixin + `instanceof` 规避双画

### MAJOR-4：这个方案达不到「最上层」的目标

`06-gui-verified.md` §4 的推理只考虑了 `InventoryEffectRenderer` 本身。但字节码显示 IER 的子类还会在 `super.drawScreen` 之后继续画：

```text
net.minecraft.GuiInventory.drawScreen:
  16: invokespecial #116   // InventoryEffectRenderer.drawScreen:(IIF)V
  28: invokespecial #124   // drawProfessionsTooltip:(II)V     ← 在我们之后

net.minecraft.GuiContainerCreative.drawScreen:
 184: invokespecial #554   // InventoryEffectRenderer.drawScreen:(IIF)V
     （之后是标签页、滚动条、搜索框等大量绘制）
```

而 `GuiInventory extends InventoryEffectRenderer` —— 这恰好是本 mod 要支持的 **`ContainerPlayer` 2x2 合成界面**。所以 IER TAIL 补画后，`drawProfessionsTooltip` 仍会盖在我们的控件上。PLAN 的「保证在 MITE debuff 面板之上」在这个界面上没达成。

层级链完整形态：

```text
GuiCrafting            extends InventoryEffectRenderer  （未 override drawScreen → IER TAIL 就是最上层 ✓）
GuiInventory           extends InventoryEffectRenderer  （override，之后画 professions tooltip ✗）
GuiContainerCreative   extends InventoryEffectRenderer  （override，之后画一堆 ✗）
GuiFurnace / GuiChest  extends GuiContainer             （GuiContainer TAIL 即最上层 ✓）
```

继续「追 TAIL」需要四个 mixin，且第三方 mod 再加一层就又破。

### MINOR-2：跳 mixin 调用（把 `this` 强转成另一个 mixin 类型）在 Mixin 0.8.7 下

**不能。** 明确两点：

- 强转成**另一个 mixin 类**（如 `((InventoryEffectRendererMixin) this)`）编译期就会因类型不兼容失败；即便用 `(Object)` 中转骗过编译器，运行时也必然 `ClassCastException`——mixin 类在应用后不作为独立运行时类型存在。
- 强转成**目标类**（如 `((InventoryEffectRenderer) (Object) this)`）是合法且常见的做法，但那只能拿到目标类型，拿不到另一个 mixin 里定义的方法。

### MINOR-3：`instanceof` 需要 `(Object)` 中转

`@Mixin(GuiContainer.class) class GuiContainerMixin` 若不 `extends GuiScreen`，则 `this` 的静态类型与 `InventoryEffectRenderer` 无继承关系，`this instanceof InventoryEffectRenderer` 会报 `inconvertible types` 编译错误。必须写 `(Object) this instanceof InventoryEffectRenderer`。`06-gui-verified.md` §4 的伪代码没有这个强转，照抄会编译失败。

### 推荐替代结构

**首选：单点注入 `EntityRenderer` 的 `GuiScreen.drawScreen` 调用点之后。**

```text
net.minecraft.EntityRenderer:
 808: invokevirtual #1165   // net/minecraft/GuiScreen.drawScreen:(IIF)V
```

```java
@Mixin(EntityRenderer.class)
public class EntityRendererMixin {
    @Inject(
        method = "updateCameraAndRender",   // 需按实际方法名核对，见「待确认」
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/GuiScreen;drawScreen(IIF)V",
                 shift = At.Shift.AFTER)
    )
    private void polymorph$afterScreen(CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen instanceof GuiContainer) {
            SelectorRenderer.render((GuiContainer) mc.currentScreen);
        }
    }
}
```

优点：一个注入点、对**任意**屏幕子类都是最上层、免疫第三方新增层级、彻底消灭双画判断。
代价：GL/矩阵状态需在该调用点重新核实（列入待确认）。

**次选（若上面的验证不通过）：`GuiContainer.drawScreen` TAIL 单点 + 明确接受被 debuff 面板与 professions tooltip 遮挡。** 一层就够，不做双 mixin。控件位置避开 debuff 面板（`initGui` 里 IER 会把 `guiLeft` 右移到 `160 + (width - xSize - 200) / 2`，见 IER.initGui offset 61..81）和 professions tooltip 区域即可。这比双 mixin 更简单也更可预测。

**绘制逻辑抽到普通静态类：正确方向，但有两个 protected 障碍必须先解决。**

```text
GuiContainer:  protected static net.minecraft.RenderItem itemRenderer;
               protected void drawItemStackTooltip(ItemStack, int, int);
GuiScreen:     protected net.minecraft.FontRenderer fontRenderer;
```

静态帮助类访问不到这三者。两条路：

1. accessWidener（扁平 internal name）：
   ```text
   accessible   field   net/minecraft/GuiContainer itemRenderer Lnet/minecraft/RenderItem;
   accessible   method  net/minecraft/GuiContainer drawItemStackTooltip (Lnet/minecraft/ItemStack;II)V
   accessible   field   net/minecraft/GuiScreen fontRenderer Lnet/minecraft/FontRenderer;
   ```
   这纠正了 PLAN §4 里「accesswidener 预期只需头行」的判断 —— GUI 抽离方案下至少需要这三条。
2. 或者 mixin 转发时把依赖当参数传进去：`SelectorRenderer.render(screen, fontRenderer, itemRenderer, mouseX, mouseY)`，tooltip 走一个 `TooltipSink` 函数式接口回调回 mixin。零 AW，但签名较脏。

推荐 1，更干净。

---

## 问题 5：客户端 / 服务端类隔离

### BLOCKER-4（本次审核最严重的一条）：MITE dedicated server 运行时**没有**这些客户端类

PLAN 通篇假设「1.6.4 是合并 jar」。开发编译面（`minecraft-merged-empty-intermediate`）确实是合并的，也确实同时含有 `DedicatedServer.class`：

```text
$ unzip -l "$MITEJAR" | grep -i Dedicated
   35466  net/minecraft/DedicatedServer.class
    4454  net/minecraft/DedicatedPlayerList.class
    1482  net/minecraft/DedicatedServerListenThread.class
    1303  net/minecraft/DedicatedServerCommandThread.class
     688  net/minecraft/DedicatedServerSleepThread.class
```

但**实际的专用服运行时 jar 不是它**。检查仓库内的 `FishModLoader/build/forge-at-server-e2e/MITE-HDS.jar`（7209 files）：

```text
GuiContainer                ABSENT
Minecraft                   ABSENT
RenderItem                  ABSENT
InventoryEffectRenderer     ABSENT
GuiScreen                   ABSENT
Gui                         ABSENT
RenderHelper                ABSENT
Tessellator                 ABSENT
FontRenderer                ABSENT
EntityClientPlayerMP        ABSENT
WorldClient                 ABSENT

$ unzip -l MITE-HDS.jar | grep -cE "net/minecraft/Gui"
0
```

**零个 GUI 类**。所以「合并 jar 所以专用服也有客户端类」这个前提是错的，PLAN §6 风险台账里把它列为 MEDIUM「需实测」是**低估**。四个 GUI mixin 一旦进入会在专用服加载的 mixin 列表，`polymorph.mixins.json` 的 `"required": true` + `injectors.defaultRequire: 1` 会让 Mixin 在找不到目标类时直接报错，服务器启动失败。

### RIC 的做法

```json
// RustedIronCore.mixins.json —— GUI mixin 放在普通 "mixins" 数组
"mixins": [ ..., "client.gui.GuiContainerMixin", "client.gui.InventoryEffectRendererMixin", ... ],
"plugin": "moddedmite.rustedironcore.internal.config.MixinConfig"
```

RIC 靠自定义 `IMixinConfigPlugin` 在运行时过滤（`shouldApplyMixin` 里按侧别拒绝）。这条路可行但需要自己写 plugin。

```json
// glacier.mixins.json —— 用标准的 "client" 数组
"mixins": [ "MinecraftServerMixin", "block.BlockMixin", ... ],
"client": [ "client.MinecraftClientMixin" ]
```

FML 内置的 Mixin 支持这个字段（`FishModLoader/src/main/java/org/spongepowered/asm/mixin/transformer/MixinConfig.java`）：

```java
@SerializedName("client")  private List<String> mixinClassesClient;   // ONLY on client
@SerializedName("server")  private List<String> mixinClassesServer;   // ONLY on dedicated server
```

侧别来源：

```java
// FishModLoader.java:381
public static MixinEnvironment.Side getSide(){
    return isServer ? MixinEnvironment.Side.SERVER : MixinEnvironment.Side.CLIENT;
}
```

`net.fabricmc.api.@Environment` / `EnvType` 在 FML 源码里存在（`net/fabricmc/api/Environment.java`），但它是「靠 class stripper 生效」的注解，本项目未验证 stripper 是否运行；不要把隔离的正确性押在它上面。

### 本项目应采用的做法

1. **`polymorph.mixins.json` 用 `"client"` 数组，别用 `"mixins"`**（比 RIC 的 plugin 方案简单，且 glacier 已在同一 loader 上验证过）：

```json
{
  "required": true,
  "package": "com.github.postyizhan.polymorph.mixin",
  "compatibilityLevel": "JAVA_17",
  "minVersion": "0.8.3",
  "mixins": [
    "MITEContainerCraftingMixin"
  ],
  "client": [
    "GuiContainerMixin",
    "InventoryEffectRendererMixin",
    "GuiScreenMixin"
  ],
  "injectors": { "defaultRequire": 1 }
}
```

`MITEContainerCraftingMixin` 留在 `mixins`（`MITEContainerCrafting` 两侧都有，需自行 javap 复核）。

2. **入口点分侧**：`fml.mod.json` 里 `"environment": "*"`（mod 两侧都装，网络包两侧都要注册），但客户端专属初始化必须走 `client` entrypoint：

```json
"entrypoints": {
  "main":   ["com.github.postyizhan.polymorph.Polymorph"],
  "client": ["com.github.postyizhan.polymorph.PolymorphClient"]
}
```

3. **共通类不得在签名或字段类型上出现客户端类型**。这是最容易踩的：`Polymorph.java` 里哪怕只有一行 `Handlers.Connection.register(...)`，其 lambda 若捕获 `ClientSelectionState`（内部含 `GuiContainer` 字段），JVM 在校验 `Polymorph` 时可能触发解析并抛 `NoClassDefFoundError`。规则：
   - `ClientSelectionState`、`RecipeSelectorWidget`、`SelectorRenderer` 全部只被 `PolymorphClient` 及 client mixin 引用；
   - `S2CConfirmSelection` 的 `apply()` 若要改客户端状态，必须通过一个共通接口 + 客户端侧注册实现，或用反射/惰性持有；
   - `Handlers.Connection.onClientQuit` 的注册放 `PolymorphClient`，不放 `Polymorph`。

4. **验收必须包含专用服冒烟测试**：用 `MITE-HDS.jar` 起一次服，确认无 `NoClassDefFoundError` / mixin config error。仓库里已有 `FishModLoader/build/forge-at-server-e2e/` 这套 e2e 目录，可复用。

---

## 待确认（有怀疑但本次未取得决定性证据）

1. **`EntityRenderer` 中 `GuiScreen.drawScreen` 调用点所在方法的确切名称与签名**，以及该处的 GL/投影矩阵状态。我只确认了 offset 808 存在 `invokevirtual GuiScreen.drawScreen:(IIF)V`（另有 833 处 `GuiChat.drawScreen`，说明有两个调用点，`@At INVOKE` 需要 `ordinal` 消歧）。问题 4 的首选方案落地前必须补齐这条。
2. **`drawItemStackTooltip(ItemStack,int,int,Slot)` 对 `slot == null` 是否全路径 null 安全。** 3 参重载确实是 `aconst_null` + 调 4 参（offset 0..5，已确认），但我没有逐行核对 4 参版本内部对 `slot` 的每一次解引用是否都有 null 守卫。原版自己在 `theSlot == null` 时不会走到这里，所以 null 路径可能是「仅由 3 参入口使用」的冷路径。建议实现前 javap 一遍 4 参版本。
3. **RIC 的 `moddedmite.rustedironcore.internal.config.MixinConfig` 具体过滤逻辑**。我只读到 json 里声明了它，`/tmp/ricsrc` 的目录布局下 javap 未能定位该类。推荐方案不依赖它，但若要模仿 RIC 需先反编译确认。
4. **`GuiContainerCreative.mouseClicked` 是否调用 super**。它 override 了该方法；若不调 super，`GuiContainer` 的 HEAD 注入在创造模式不触发。对本 mod 无影响（创造模式无合成冲突需求），未深挖。
5. **`MITEContainerCrafting` 是否两侧都存在**。我按范围限定没查，但它决定了上面 mixins.json 的分组是否正确。

---

## 明确「已确认」的部分

- 滚轮方案（`GuiScreen.handleMouseInput` HEAD 读 `getEventDWheel`、不调 `Mouse.next()`）技术上成立，且有 `GuiContainerCreative` 原版先例背书。
- `drawScreen` TAIL 的四点断言（矩阵已 pop 到绝对屏幕坐标、LIGHTING 开、DEPTH_TEST 开、standard item lighting 开）全部与字节码一致。
- `mouseClicked` HEAD + `ci.cancel()` 对「按下」路径的吞噬是完整的（`super.mouseClicked` 在 offset 4，无前置副作用）。
- 3 参 `drawItemStackTooltip` 传 `slot = null`，MITE 的 `SlotCrafting` 专用分支确实被跳过（PLAN 这条判断正确）。
- `ContainerWorkbench` / `ContainerPlayer` 对应的 `GuiCrafting` / `GuiInventory` 都继承 `InventoryEffectRenderer`；`GuiCrafting` 未 override `drawScreen`，`GuiInventory` override 了。
- 结果槽坐标、`RenderItem` 三个签名（`renderItemAndEffectIntoGUI` / 两个 `renderItemOverlayIntoGUI`）在 jar 中均存在，无 API 幻觉。
- 本次审核**未发现任何 API 幻觉**：PLAN §3 与 `06-gui-verified.md` 引用的所有 `net.minecraft.*` GUI 成员都在 jar 里实际存在，签名一致。问题全部集中在语义与状态假设上，不在 API 存在性上。
