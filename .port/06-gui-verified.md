# MITE 1.6.4 客户端容器 GUI 钩子核验

## 0. Ground Truth

已验证 jar：

```text
/c/Users/postyizhan/.gradle/caches/fml-loom/minecraftMaven/net/minecraft/minecraft-merged-empty-intermediate/1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2/minecraft-merged-empty-intermediate-1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2.jar
```

大小：`13655736 bytes`。

已验证其中存在：

```text
net/minecraft/GuiScreen.class
net/minecraft/GuiContainer.class
net/minecraft/InventoryEffectRenderer.class
net/minecraft/RenderItem.class
net/minecraft/ResourceLocation.class
```

所有 Minecraft API 结论均来自：

```bash
MITEJAR=$(cat /tmp/mitejar.txt)
javap -p -c -classpath "$MITEJAR" <class>
```

## 1. GuiScreen

### 1.1 完整方法列表

```text
public net.minecraft.GuiScreen();
public void drawScreen(int, int, float);
protected void keyTyped(char, int);
public static java.lang.String getClipboardString();
public static void setClipboardString(java.lang.String);
protected void mouseClicked(int, int, int);
protected void mouseMovedOrUp(int, int, int);
protected void mouseClickMove(int, int, int, long);
protected void actionPerformed(net.minecraft.GuiButton);
public void setWorldAndResolution(net.minecraft.Minecraft, int, int);
public void initGui();
public boolean handlesMouseInput();
public void handleInput();
public void handleMouseInput();
public void handleKeyboardInput();
public void updateScreen();
public void onGuiClosed();
public void drawDefaultBackground();
public void drawWorldBackground(int);
public void drawBackground(int);
public boolean doesGuiPauseGame();
public void confirmClicked(boolean, int);
public static boolean isCtrlKeyDown();
public static boolean isShiftKeyDown();
public boolean allowsImposedChat();
```

字段：

```text
protected net.minecraft.Minecraft mc;
public int width;
public int height;
protected java.util.List buttonList;
public boolean allowUserInput;
protected net.minecraft.FontRenderer fontRenderer;
private net.minecraft.GuiButton selectedButton;
private int eventButton;
private long lastMouseEvent;
private int field_92018_d;
```

### 1.2 `handleMouseInput()` 完整字节码

```text
public void handleMouseInput();
  Code:
     0: invokestatic  #201 // Mouse.getEventX:()I
     3: aload_0
     4: getfield      #169 // width:I
     7: imul
     8: aload_0
     9: getfield      #52  // mc
    12: getfield      #204 // Minecraft.displayWidth:I
    15: idiv
    16: istore_1
    17: aload_0
    18: getfield      #171 // height:I
    21: invokestatic  #207 // Mouse.getEventY:()I
    24: aload_0
    25: getfield      #171 // height:I
    28: imul
    29: aload_0
    30: getfield      #52  // mc
    33: getfield      #210 // Minecraft.displayHeight:I
    36: idiv
    37: isub
    38: iconst_1
    39: isub
    40: istore_2
    41: invokestatic  #213 // Mouse.getEventButton:()I
    44: istore_3
    45: getstatic     #216 // Minecraft.isRunningOnMac:Z
    48: ifeq          74
    51: iload_3
    52: ifne          74
    55: bipush        29
    57: invokestatic  #220 // Keyboard.isKeyDown:(I)Z
    60: ifne          72
    63: sipush        157
    66: invokestatic  #220 // Keyboard.isKeyDown:(I)Z
    69: ifeq          74
    72: iconst_1
    73: istore_3
    74: invokestatic  #223 // Mouse.getEventButtonState:()Z
    77: ifeq          133
    80: aload_0
    81: getfield      #52  // mc
    84: getfield      #227 // Minecraft.gameSettings
    87: getfield      #232 // GameSettings.touchscreen:Z
    90: ifeq          108
    93: aload_0
    94: dup
    95: getfield      #234 // field_92018_d:I
    98: dup_x1
    99: iconst_1
   100: iadd
   101: putfield      #234
   104: ifle          108
   107: return
   108: aload_0
   109: iload_3
   110: putfield      #236 // eventButton:I
   113: aload_0
   114: invokestatic  #240 // Minecraft.getSystemTime:()J
   117: putfield      #242 // lastMouseEvent:J
   120: aload_0
   121: iload_1
   122: iload_2
   123: aload_0
   124: getfield      #236 // eventButton:I
   127: invokevirtual #244 // mouseClicked:(III)V
   130: goto          220
   133: iload_3
   134: iconst_m1
   135: if_icmpeq     181
   138: aload_0
   139: getfield      #52
   142: getfield      #227
   145: getfield      #232 // touchscreen
   148: ifeq          166
   151: aload_0
   152: dup
   153: getfield      #234
   156: iconst_1
   157: isub
   158: dup_x1
   159: putfield      #234
   162: ifle          166
   165: return
   166: aload_0
   167: iconst_m1
   168: putfield      #236 // eventButton = -1
   171: aload_0
   172: iload_1
   173: iload_2
   174: iload_3
   175: invokevirtual #246 // mouseMovedOrUp:(III)V
   178: goto          220
   181: aload_0
   182: getfield      #236
   185: iconst_m1
   186: if_icmpeq     220
   189: aload_0
   190: getfield      #242
   193: lconst_0
   194: lcmp
   195: ifle          220
   198: invokestatic  #240 // Minecraft.getSystemTime:()J
   201: aload_0
   202: getfield      #242
   205: lsub
   206: lstore        4
   208: aload_0
   209: iload_1
   210: iload_2
   211: aload_0
   212: getfield      #236
   215: lload         4
   217: invokevirtual #248 // mouseClickMove:(IIIJ)V
   220: return
```

### 1.3 滚轮结论

**已验证：**

- `GuiScreen.handleInput()` 在每次 `Mouse.next()` 成功后调用一次 `handleMouseInput()`。
- `handleMouseInput()` 没有调用 `Mouse.getEventDWheel()`。
- LWJGL 当前事件仍处于有效期内。因此 1.6.4 GUI 可以读取滚轮，只是原版 `GuiScreen` 丢弃了它。

可行注入：

```java
@Inject(method = "handleMouseInput", at = @At("HEAD"))
private void polymorph$mouseWheel(CallbackInfo ci) {
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0) {
        polymorph$onWheel(wheel > 0 ? 1 : -1);
    }
}
```

不要调用 `Mouse.next()`。不要在别处缓存全局 `Mouse.getDWheel()`。HEAD 或 TAIL 都仍对应当前 event，HEAD 更明确。

## 2. GuiContainer

### 2.1 完整方法列表

```text
public net.minecraft.GuiContainer(net.minecraft.Container);
public void initGui();
public void drawScreen(int, int, float);
private void drawItemStack(net.minecraft.ItemStack, int, int, java.lang.String);
protected void drawItemStackTooltip(net.minecraft.ItemStack, int, int);
protected void drawItemStackTooltip(net.minecraft.ItemStack, int, int, net.minecraft.Slot);
protected void drawCreativeTabHoveringText(java.lang.String, int, int);
protected void func_102021_a(java.util.List, int, int);
protected void func_102021_a(java.util.List, int, int, boolean);
protected void drawGuiContainerForegroundLayer(int, int);
protected abstract void drawGuiContainerBackgroundLayer(float, int, int);
private void drawSlotInventory(net.minecraft.Slot);
private void func_94066_g();
private net.minecraft.Slot getSlotAtPosition(int, int);
protected void mouseClicked(int, int, int);
protected void mouseClickMove(int, int, int, long);
protected void mouseMovedOrUp(int, int, int);
public boolean isMouseOverSlot(net.minecraft.Slot, int, int);
protected boolean isPointInRegion(int, int, int, int, int, int);
protected void handleMouseClick(net.minecraft.Slot, int, int, int);
protected void keyTyped(char, int);
protected boolean checkHotbarKeys(int);
public void onGuiClosed();
public boolean doesGuiPauseGame();
public void updateScreen();
public net.minecraft.Slot getSlotThatMouseIsOver(int, int);
static {};
```

### 2.2 `drawScreen(IIF)V` 完整控制流与字节码证据

完整方法范围为 offset `0..666`。关键原文：

```text
 0: drawDefaultBackground()
16..20: drawGuiContainerBackgroundLayer(partialTicks, mouseX, mouseY)
23: GL11.glDisable(32826)                    // GL_RESCALE_NORMAL
28: RenderHelper.disableStandardItemLighting()
31: GL11.glDisable(2896)                     // GL_LIGHTING
37: GL11.glDisable(2929)                     // GL_DEPTH_TEST
43..47: invokespecial GuiScreen.drawScreen(IIF)V
50: RenderHelper.enableGUIStandardItemLighting()
53: GL11.glPushMatrix()
56..63: GL11.glTranslatef(guiLeft, guiTop, 0)
66..70: GL11.glColor4f(1,1,1,1)
73: GL11.glEnable(32826)
78..80: theSlot = null
93..106: OpenGlHelper.setLightmapTextureCoords(...,240,240)
119..249: 遍历 inventorySlots
155..158: drawSlotInventory(slot)
161..169: isMouseOverSlot(slot, mouseX, mouseY)
180..183: theSlot = slot
186: GL11.glDisable(2896)
192: GL11.glDisable(2929)
212..231: drawGradientRect(slot hover)
234: GL11.glEnable(2896)
240: GL11.glEnable(2929)
252..258: 保存 GL_LIGHTING 状态
265: 如原本开启则暂时 disable lighting
271..274: drawGuiContainerForegroundLayer(mouseX, mouseY)
282: 恢复 lighting
288..319: 取得鼠标携带/拖拽物品
321..480: 在矩阵仍平移到 guiLeft/guiTop 时画鼠标物品
483..589: 画 returningStack 动画
592: GL11.glPopMatrix()
595..648: 如鼠标覆盖 slot，则 drawItemStackTooltip(stack, mouseX, mouseY, slot)
651: GL11.glEnable(2896)                       // GL_LIGHTING
657: GL11.glEnable(2929)                       // GL_DEPTH_TEST
663: RenderHelper.enableStandardItemLighting()
666: return
```

方法尾原文：

```text
592: invokestatic  #277 // GL11.glPopMatrix:()V
595: aload_0
596: getfield      #137 // theSlot
599: ifnull        651
...
639: aload_0
640: aload         12
642: iload_1
643: iload_2
644: aload_0
645: getfield      #137
648: invokevirtual #289 // drawItemStackTooltip:(ItemStack;IILSlot;)V
651: sipush        2896
654: invokestatic  #135 // GL11.glEnable:(I)V
657: sipush        2929
660: invokestatic  #135 // GL11.glEnable:(I)V
663: invokestatic  #292 // RenderHelper.enableStandardItemLighting:()V
666: return
```

绘制阶段顺序：

1. 暗化世界背景。
2. 容器背景。
3. 原版 `GuiScreen` 按钮。
4. push matrix 并平移到 `guiLeft/guiTop`。
5. slot 与 slot hover。
6. 容器 foreground。
7. 鼠标携带物品、返回动画。
8. pop matrix，回到绝对屏幕坐标。
9. 原版物品 tooltip。
10. 强制开启 lighting、depth、standard item lighting。
11. 返回，随后执行 Mixin `TAIL`。

**TAIL 状态：**

- 当前矩阵：绝对屏幕坐标。无需再 `glTranslatef(guiLeft, guiTop, 0)`；控件位置直接用 `guiLeft + offset`。
- `GL_LIGHTING`：开启。
- `GL_DEPTH_TEST`：开启。
- standard item lighting：开启。
- blend 状态没有可靠保证。
- 当前绑定贴图、颜色、alpha、rescale-normal 状态也不应依赖。

TAIL 画平面控件的最低准备：

```java
GL11.glPushMatrix();
GL11.glDisable(GL11.GL_LIGHTING);
GL11.glDisable(GL11.GL_DEPTH_TEST);
GL11.glEnable(GL11.GL_BLEND);
GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
GL11.glColor4f(1, 1, 1, 1);
// drawRect / texture
GL11.glColor4f(1, 1, 1, 1);
GL11.glDisable(GL11.GL_BLEND);
GL11.glEnable(GL11.GL_DEPTH_TEST);
GL11.glEnable(GL11.GL_LIGHTING);
GL11.glPopMatrix();
```

画 `ItemStack` 前调用 `RenderHelper.enableGUIStandardItemLighting()`。不是 `enableStandardItemLighting()`。

## 3. 点击钩子

### 3.1 参数与调用顺序

`GuiScreen.handleMouseInput` 原文：

```text
121: iload_1  // 缩放后的 mouseX
122: iload_2  // 顶部为 0 的缩放后 mouseY
123: aload_0
124: getfield eventButton
127: invokevirtual mouseClicked:(III)V
```

参数确定为 `(mouseX, mouseY, button)`。

`GuiContainer.mouseClicked` 开头原文：

```text
0: aload_0
1: iload_1
2: iload_2
3: iload_3
4: invokespecial GuiScreen.mouseClicked:(III)V
7: iload_3
...
34..40: getSlotAtPosition(mouseX, mouseY)
```

完整方法范围 offset `0..513`。其后顺序：

```text
0..4    先调用 GuiScreen.mouseClicked，处理 buttonList
7..32   判断 pick-block 虚拟按钮
34..40  查找鼠标下 slot
42..84  计算双击
87..89  清 field_94068_E
92..103 只接受左/右/pick-block
106..157 计算 guiLeft/guiTop 和是否点在容器外
159..182 slotNumber；容器外改成 -999
184..229 touchscreen 容器外关闭界面分支
230..295 touchscreen slot 拖动分支
298..452 普通点击/shift-click/pick-block/windowClick
455..493 开始拖拽分发
496..510 更新上次 slot/time/button
513      return
```

**已验证结论：**在 `GuiContainer.mouseClicked(III)V` 的 `HEAD` 注入，`cancellable = true`，命中悬浮控件后调用 `ci.cancel()`，会在 offset 0 之前直接返回。因此：

- `GuiScreen.mouseClicked` 不会执行。
- 容器 slot 查找不会执行。
- `windowClick` 不会执行。
- 点击可被完全吞掉。

## 4. InventoryEffectRenderer / GuiCrafting 层级

已验证：

```text
public class net.minecraft.GuiCrafting
    extends net.minecraft.InventoryEffectRenderer
```

`InventoryEffectRenderer.drawScreen` 完整字节码：

```text
public void drawScreen(int, int, float);
  Code:
     0: aload_0
     1: iload_1
     2: iload_2
     3: fload_3
     4: invokespecial #199 // GuiContainer.drawScreen:(IIF)V
     7: aload_0
     8: getfield      #65  // field_74222_o
    11: ifeq          18
    14: aload_0
    15: invokespecial #202 // displayDebuffEffects:()V
    18: aload_0
    19: iload_1
    20: iload_2
    21: invokespecial #204 // drawMalnourishedBoxTooltip:(II)V
    24: aload_0
    25: iload_1
    26: iload_2
    27: invokespecial #206 // drawInsulinResistantBoxTooltip:(II)V
    30: aload_0
    31: iload_1
    32: iload_2
    33: invokespecial #208 // drawCurseBoxTooltip:(II)V
    36: return
```

**确定结论：**

- `GuiContainer.drawScreen` TAIL 在 MITE debuff 面板之前执行。
- debuff 面板和 debuff tooltip 可以覆盖 Polymorph 控件。
- 若控件必须最上层，应另加 `@Mixin(InventoryEffectRenderer.class)` 的 `drawScreen` TAIL。
- 为避免双画，`GuiContainer` TAIL 在 `this instanceof InventoryEffectRenderer` 时跳过，由 `InventoryEffectRenderer` TAIL 调统一绘制方法。

## 5. 最小可编译 Mixin 骨架

路径建议：`src/main/java/com/github/postyizhan/mixin/GuiContainerMixin.java`

```java
package com.github.postyizhan.mixin;

import net.minecraft.Container;
import net.minecraft.FontRenderer;
import net.minecraft.Gui;
import net.minecraft.GuiContainer;
import net.minecraft.InventoryEffectRenderer;
import net.minecraft.ItemStack;
import net.minecraft.Minecraft;
import net.minecraft.RenderHelper;
import net.minecraft.RenderItem;
import net.minecraft.Slot;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiContainer.class)
public abstract class GuiContainerMixin {
    @Shadow protected int guiLeft;
    @Shadow protected int guiTop;
    @Shadow protected int xSize;
    @Shadow protected int ySize;
    @Shadow public Container inventorySlots;
    @Shadow protected Minecraft mc;
    @Shadow protected FontRenderer fontRenderer;

    @Shadow
    protected abstract void drawItemStackTooltip(
            ItemStack stack, int mouseX, int mouseY);

    @Unique private static final RenderItem POLYMORPH_ITEM_RENDERER = new RenderItem();
    @Unique private boolean polymorph$expanded;

    @Unique
    private int polymorph$toggleX() {
        return this.guiLeft + this.xSize + 4;
    }

    @Unique
    private int polymorph$toggleY() {
        return this.guiTop + 4;
    }

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void polymorph$draw(int mouseX, int mouseY, float partialTicks,
                                CallbackInfo ci) {
        // InventoryEffectRenderer 会在 super 返回后继续画；由它的 TAIL 另行调用。
        if ((Object) this instanceof InventoryEffectRenderer) {
            return;
        }
        this.polymorph$drawControls(mouseX, mouseY);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void polymorph$click(int mouseX, int mouseY, int button,
                                 CallbackInfo ci) {
        int x = this.polymorph$toggleX();
        int y = this.polymorph$toggleY();

        if (button == 0 && polymorph$inside(mouseX, mouseY, x, y, 16, 16)) {
            this.polymorph$expanded = !this.polymorph$expanded;
            ci.cancel();
            return;
        }

        if (button == 0 && this.polymorph$expanded) {
            ItemStack[] choices = this.polymorph$getChoices();
            int rowX = x + 19;
            for (int i = 0; i < choices.length; ++i) {
                int itemX = rowX + i * 27;
                if (polymorph$inside(mouseX, mouseY, itemX, y, 25, 25)) {
                    this.polymorph$onChoiceClicked(i, choices[i]);
                    ci.cancel();
                    return;
                }
            }
        }
    }

    @Unique
    public void polymorph$drawControls(int mouseX, int mouseY) {
        int x = this.polymorph$toggleX();
        int y = this.polymorph$toggleY();

        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        Gui.drawRect(x, y, x + 16, y + 16, 0xE0202020);
        Gui.drawRect(x + 1, y + 1, x + 15, y + 15,
                polymorph$inside(mouseX, mouseY, x, y, 16, 16)
                        ? 0xE0808080 : 0xE0505050);
        this.fontRenderer.drawStringWithShadow(
                this.polymorph$expanded ? "-" : "+", x + 5, y + 4, 0xFFFFFF);

        ItemStack hovered = null;
        if (this.polymorph$expanded) {
            ItemStack[] choices = this.polymorph$getChoices();
            int rowX = x + 19;
            for (int i = 0; i < choices.length; ++i) {
                int itemX = rowX + i * 27;
                boolean hover =
                        polymorph$inside(mouseX, mouseY, itemX, y, 25, 25);
                Gui.drawRect(itemX, y, itemX + 25, y + 25, 0xE0202020);
                Gui.drawRect(itemX + 1, y + 1, itemX + 24, y + 24,
                        hover ? 0xE0808080 : 0xE0505050);
                polymorph$drawStack(choices[i], itemX + 5, y + 5);
                if (hover) {
                    hovered = choices[i];
                }
            }
        }

        GL11.glColor4f(1, 1, 1, 1);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glPopMatrix();

        if (hovered != null) {
            this.drawItemStackTooltip(hovered, mouseX, mouseY);
        }
    }

    @Unique
    private void polymorph$drawStack(ItemStack stack, int x, int y) {
        if (stack == null) return;
        GL11.glPushMatrix();
        RenderHelper.enableGUIStandardItemLighting();
        POLYMORPH_ITEM_RENDERER.zLevel = 200.0F;
        POLYMORPH_ITEM_RENDERER.renderItemAndEffectIntoGUI(
                this.fontRenderer, this.mc.getTextureManager(), stack, x, y);
        POLYMORPH_ITEM_RENDERER.renderItemOverlayIntoGUI(
                this.fontRenderer, this.mc.getTextureManager(), stack, x, y);
        POLYMORPH_ITEM_RENDERER.zLevel = 0.0F;
        RenderHelper.disableStandardItemLighting();
        GL11.glPopMatrix();
    }

    @Unique
    private static boolean polymorph$inside(
            int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Unique
    private ItemStack[] polymorph$getChoices() {
        // 替换为当前冲突配方输出快照。
        return new ItemStack[0];
    }

    @Unique
    private void polymorph$onChoiceClicked(int index, ItemStack stack) {
        // 回调到配方选择服务。
    }
}
```

`InventoryEffectRenderer` 最上层补丁：

```java
package com.github.postyizhan.mixin;

import net.minecraft.InventoryEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InventoryEffectRenderer.class)
public abstract class InventoryEffectRendererMixin {
    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void polymorph$drawAfterDebuffs(
            int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        ((GuiContainerMixin) (Object) this)
                .polymorph$drawControls(mouseX, mouseY);
    }
}
```

注意：为使跨 mixin 调用编译，`polymorph$drawControls` 必须像上例一样是 `public`。更稳妥的生产实现是抽到独立静态 renderer。

### 5.1 AccessWidener

当前文件：[modid.accesswidener](D:/code/polymorph_MITE/src/main/resources/modid.accesswidener:1)

```text
accessWidener v2 named
accessible field net/minecraft/GuiContainer guiLeft I
accessible field net/minecraft/GuiContainer guiTop I
accessible field net/minecraft/GuiContainer xSize I
accessible field net/minecraft/GuiContainer ySize I
accessible field net/minecraft/GuiContainer inventorySlots Lnet/minecraft/Container;
accessible field net/minecraft/GuiScreen mc Lnet/minecraft/Minecraft;
accessible field net/minecraft/GuiScreen fontRenderer Lnet/minecraft/FontRenderer;
accessible method net/minecraft/GuiContainer drawItemStackTooltip (Lnet/minecraft/ItemStack;II)V
accessible method net/minecraft/GuiContainer drawItemStackTooltip (Lnet/minecraft/ItemStack;IILnet/minecraft/Slot;)V
```

同一 target mixin 内仅用 `@Shadow` 时通常不需要 AW。以上条目用于普通 helper/accessor 直接访问，且满足扁平命名空间要求。

## 6. RenderItem 与任意屏幕坐标图标

### 6.1 完整签名

```text
public class net.minecraft.RenderItem extends net.minecraft.Render {
  private static final net.minecraft.ResourceLocation RES_ITEM_GLINT;
  private net.minecraft.RenderBlocks itemRenderBlocks;
  private java.util.Random random;
  public boolean renderWithColor;
  public float zLevel;
  public static boolean renderInFrame;
  public net.minecraft.RenderItem();
  public void doRenderItem(net.minecraft.EntityItem, double, double, double, float, float);
  protected net.minecraft.ResourceLocation func_110796_a(net.minecraft.EntityItem);
  private void renderDroppedItem(net.minecraft.EntityItem, net.minecraft.Icon, int, float, float, float, float);
  public void renderItemIntoGUI(net.minecraft.FontRenderer, net.minecraft.TextureManager, net.minecraft.ItemStack, int, int);
  public void renderItemAndEffectIntoGUI(net.minecraft.FontRenderer, net.minecraft.TextureManager, net.minecraft.ItemStack, int, int);
  private void renderGlint(int, int, int, int, int);
  public void renderItemOverlayIntoGUI(net.minecraft.FontRenderer, net.minecraft.TextureManager, net.minecraft.ItemStack, int, int);
  public void renderItemOverlayIntoGUI(net.minecraft.FontRenderer, net.minecraft.TextureManager, net.minecraft.ItemStack, int, int, java.lang.String);
  private void renderQuad(net.minecraft.Tessellator, int, int, int, int, int);
  public void renderIcon(int, int, net.minecraft.Icon, int, int);
  protected net.minecraft.ResourceLocation getEntityTexture(net.minecraft.Entity);
  public void doRender(net.minecraft.Entity, double, double, double, float, float);
  static {};
}
```

### 6.2 `GuiContainer.drawItemStack` 完整字节码

```text
private void drawItemStack(ItemStack, int, int, String);
  Code:
     0: fconst_0
     1: fconst_0
     2: ldc_w 32.0f
     5: GL11.glTranslatef:(FFF)V
     8: aload_0
     9: ldc_w 200.0f
    12: putfield Gui.zLevel:F
    15: getstatic itemRenderer
    18: ldc_w 200.0f
    21: putfield RenderItem.zLevel:F
    24: getstatic itemRenderer
    27: aload_0
    28: getfield fontRenderer
    31: aload_0
    32: getfield mc
    35: invokevirtual Minecraft.getTextureManager()
    38: aload_1
    39: iload_2
    40: iload_3
    41: invokevirtual RenderItem.renderItemAndEffectIntoGUI(...)
    44: getstatic itemRenderer
    47: aload_0
    48: getfield fontRenderer
    51: aload_0
    52: getfield mc
    55: invokevirtual Minecraft.getTextureManager()
    58: aload_1
    59: iload_2
    60: iload_3
    61: aload_0
    62: getfield draggedStack
    65: ifnonnull 72
    68: iconst_0
    69: goto 74
    72: bipush 8
    74: isub
    75: aload 4
    77: invokevirtual RenderItem.renderItemOverlayIntoGUI(...,String)
    80: aload_0
    81: fconst_0
    82: putfield Gui.zLevel:F
    85: getstatic itemRenderer
    88: fconst_0
    89: putfield RenderItem.zLevel:F
    92: return
```

任意绝对屏幕坐标 `(x,y)` 的正确序列：

```java
GL11.glPushMatrix();
GL11.glColor4f(1, 1, 1, 1);
RenderHelper.enableGUIStandardItemLighting();

renderItem.zLevel = 200.0F;
renderItem.renderItemAndEffectIntoGUI(
        fontRenderer, mc.getTextureManager(), stack, x, y);
renderItem.renderItemOverlayIntoGUI(
        fontRenderer, mc.getTextureManager(), stack, x, y);
renderItem.zLevel = 0.0F;

RenderHelper.disableStandardItemLighting();
GL11.glPopMatrix();
```

TAIL 已处于绝对屏幕坐标，不加 `guiLeft/guiTop` 矩阵平移。坐标值本身可计算为 `guiLeft + offset`。

## 7. Tooltip

第一个重载完整字节码：

```text
protected void drawItemStackTooltip(ItemStack, int, int);
  Code:
     0: aload_0
     1: aload_1
     2: iload_2
     3: iload_3
     4: aconst_null
     5: invokevirtual drawItemStackTooltip:(ItemStack;IILSlot;)V
     8: return
```

四参数重载已验证行为：

```text
0..16    stack.getTooltip(mc.thePlayer, GuiScreen.isShiftKeyDown(), slot)
18..142  第一行加 rarity 颜色，其余行加 GRAY
142..831 若 SlotCrafting，追加 MITE 工作台硬度、工具、技能、经验、
         损坏组件等提示，并维护 crafting_result_shown_but_prevented
831..958 处理 crafting/repair 失败原因
958..963 func_102021_a(lines, mouseX, mouseY)
966      return
```

自定义候选不是实际容器 slot，应调用三参数重载：

```java
@Shadow
protected abstract void drawItemStackTooltip(
        ItemStack stack, int mouseX, int mouseY);
```

同一 `GuiContainer` mixin 内用 `@Shadow` 即可。外部 helper 直接调用时需要前述 AW，或定义 accessor/invoker。不要给虚构 `SlotCrafting`，否则触发 MITE 专属强制 cast 与配方状态逻辑。

## 8. ResourceLocation 与 FML mod 资源

### 8.1 `verifyExistence()` 完整字节码

```text
public void verifyExistence();
  Code:
     0: aload_0
     1: invokevirtual exists:()Z
     4: ifne          32
     7: new StringBuilder
    14: ldc "Resource not found:"
    19: aload_0
    20: invokevirtual getResourcePath()
    26: invokevirtual toString()
    29: invokestatic Minecraft.setErrorMessage(String)
    32: return
```

### 8.2 `exists()` 完整字节码

```text
public boolean exists();
  Code:
     0: getstatic Minecraft.theMinecraft
     3: ifnonnull 13
     6: ldc "ResourceLocation.exists: theMinecraft==null, checking too early"
     8: invokestatic Minecraft.setErrorMessage
    11: iconst_0
    12: ireturn
    13: getstatic Minecraft.theMinecraft
    16: getfield Minecraft.mcDefaultResourcePack
    19: ifnonnull 29
    22: ldc "ResourceLocation.exists: mcDefaultResourcePack==null, checking too early"
    24: invokestatic Minecraft.setErrorMessage
    27: iconst_0
    28: ireturn
    29: getstatic Minecraft.theMinecraft
    32: getfield Minecraft.mcDefaultResourcePack
    35: aload_0
    36: invokevirtual DefaultResourcePack.resourceExists(ResourceLocation)
    39: ifeq 44
    42: iconst_1
    43: ireturn
    44: getstatic Minecraft.MITE_resource_pack
    47: ifnull 66
    50: getstatic Minecraft.MITE_resource_pack
    53: aload_0
    54: invokeinterface ResourcePack.resourceExists(ResourceLocation)
    59: ifeq 66
    62: iconst_1
    63: goto 67
    66: iconst_0
    67: ireturn
```

普通构造器会 `setVerificationPending()`。带 `false` 构造器只是不加入 `resources_to_verify`：

```text
ResourceLocation(String domain, String path, boolean verify)
39: iload_3
40: ifeq 47
43: invokespecial setVerificationPending()
47: return
```

### 8.3 FML 注入证据

[ModResourceManager.java](D:/code/polymorph_MITE/FishModLoader/src/main/java/net/xiaoyu233/fml/ModResourceManager.java:13)：

```java
public static void addResourcePackDomain(String namespace) {
    namespaces.add(namespace);
}
```

[DefaultResourcePackMixin.java](D:/code/polymorph_MITE/FishModLoader/src/main/java/net/xiaoyu233/fml/reload/transform/client/DefaultResourcePackMixin.java:106)：

```java
@Overwrite
private InputStream getResourceStream(ResourceLocation resourceLocation) {
    return DefaultResourcePack.class.getResourceAsStream(
        "/assets/" + resourceLocation.getResourceDomain()
        + "/" + resourceLocation.getResourcePath());
}

@Overwrite
public Set<?> getResourceDomains() {
    return ModResourceManager.getNamespaces();
}
```

[KnotClassLoader.java](D:/code/polymorph_MITE/FishModLoader/src/main/java/net/xiaoyu233/fml/classloading/KnotClassLoader.java:77)：

```java
InputStream inputStream = urlLoader.getResourceAsStream(name);
if (inputStream == null) {
    inputStream = originalLoader.getResourceAsStream(name);
}
```

[SimpleResourceManagerMixin.java](D:/code/polymorph_MITE/FishModLoader/src/main/java/net/xiaoyu233/fml/reload/transform/client/SimpleResourceManagerMixin.java:20) 仅增强 `getAllResources`，遍历每个 mod 的：

```text
assets/<domain>/<path>
assets/<domain>/<path>.mcmeta
```

### 8.4 确定结论

资源文件放置：

```text
src/main/resources/assets/polymorph/textures/gui/widgets.png
```

客户端初始化必须执行：

```java
ModResourceManager.addResourcePackDomain("polymorph");
```

随后：

```java
new ResourceLocation("polymorph", "textures/gui/widgets.png")
```

可由 FML/Knot 类加载器从 mod jar 查到。

风险：

- 未注册 `"polymorph"` 域：资源管理器可能没有该 domain manager。
- 路径或大小写错误：资源不存在。
- 普通构造器会在 `verifyResourceLocations()` 时调用 `Minecraft.setErrorMessage`。
- `setErrorMessage` 不立即抛异常，但会设置全局 `error_message`；MITE 后续错误处理可能导致错误界面或终止流程。
- `new ResourceLocation(domain, path, false)` 只跳过验证。绑定时资源仍不存在，不能规避加载失败。
- 因此不能把 `false` 当作缺失资源 fallback。

## 9. 无自带贴图备选

最低风险方案是纯代码绘制：

```java
Gui.drawRect(x, y, x + 16, y + 16, 0xE0202020);
Gui.drawRect(x + 1, y + 1, x + 15, y + 15, hovered
        ? 0xE0808080 : 0xE0505050);
fontRenderer.drawStringWithShadow("+", x + 5, y + 4, 0xFFFFFF);
```

`Gui.drawRect` 已验证为 `public static`。`drawGradientRect` 是 `protected`，同 target mixin 若不继承 `Gui` 不能直接调用；可 AW、invoker，或只用 `Gui.drawRect`。

复用原版贴图也是确定可行的低风险方案。例如：

```java
mc.getTextureManager().bindTexture(
        new ResourceLocation("textures/gui/container/inventory.png"));
GL11.glColor4f(1, 1, 1, 1);
```

但具体 UV 必须按目标原版纹理人工确认。未做像素级资源检查，因此“某个具体区域适合按钮”未能确认。物品图标本身直接走 `RenderItem`，不需要 Polymorph 自带贴图。

## Review Findings

- **high**：`GuiContainer.drawScreen` TAIL 位于 `InventoryEffectRenderer` debuff 绘制之前。只注入该处不能保证控件最上层。
- **high**：TAIL 时 lighting 与 depth 已开启。直接画透明矩形会受 GL 状态影响。
- **high**：`ResourceLocation(..., false)` 不能修复缺失资源，只关闭 MITE 延迟存在性验证。
- **medium**：必须注册 `ModResourceManager.addResourcePackDomain("polymorph")`。
- **medium**：三参数 tooltip 适合虚拟候选；四参数重载携带 MITE crafting 专用逻辑，不应传伪造 slot。
- **low**：示例 `RenderItem` 为 mixin 私有单例。渲染线程单线程环境可用；若未来异步渲染，需要避免共享 `zLevel` 状态。

## Residual Risks

- 未运行 Gradle 构建，遵守只读、禁止 Gradle 构建约束。
- 未验证项目最终 mixin JSON 中的实际类名登记。
- 未验证实际 FML 客户端入口调用 `addResourcePackDomain` 的时机。
- 未做运行时截图与 GL 状态像素验证。
- `InventoryEffectRendererMixin` 跨 mixin 强制转换方案依赖 Mixin 合并后的成员可见性；生产实现建议改为独立静态 renderer，避免实现类编译器关系。