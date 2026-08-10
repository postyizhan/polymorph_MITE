# MITE 1.6.4 GUI、渲染、玩家与网络 API 调研

## 证据范围

- Ground truth：`D:/code/polymorph_MITE/FishModLoader/build/tmp/mite-named.jar`
- 调查方式：`unzip -l`、`javap -p`、必要处 `javap -p -c`。
- 现代 Polymorph 的事件需求参考：
  - `D:/code/polymorph_MITE/polymorph_plus-26.1.2/fabric/src/main/java/com/illusivesoulworks/polymorph/client/ClientEventsListener.java:28`
  - `:30` 注册渲染回调。
  - `:34` 注册并可拦截鼠标点击。
  - `:36` 注册并可拦截滚轮。
- 严重性：
  - **高**：MITE 没有 Fabric Screen 事件，必须 mixin GUI 生命周期。
  - **高**：`NetHandler` 的真实包名是 `net.minecraft.network.packet.NetHandler`。
  - **中**：`GuiContainer.mouseClicked` 返回 `void`，不能像现代事件一样返回 consumed；必须在 `HEAD` 注入并取消原方法。
  - **中**：没有确认 FishModLoader 是否自动把模组资源并入客户端 ResourceManager。

## 1. GUI 完整签名

### `net.minecraft.client.gui.Gui`

已验证：

```text
Compiled from "Gui.java"
public class net.minecraft.client.gui.Gui {
  public static final net.minecraft.util.ResourceLocation optionsBackground;
  public static final net.minecraft.util.ResourceLocation statIcons;
  public static final net.minecraft.util.ResourceLocation icons;
  protected float zLevel;
  public net.minecraft.client.gui.Gui();
  protected void drawHorizontalLine(int, int, int, int);
  protected void drawVerticalLine(int, int, int, int);
  public static void drawRect(int, int, int, int, int);
  protected void drawGradientRect(int, int, int, int, int, int);
  public void drawCenteredString(net.minecraft.client.gui.FontRenderer, java.lang.String, int, int, int);
  public void drawString(net.minecraft.client.gui.FontRenderer, java.lang.String, int, int, int);
  public void drawTexturedModalRect(int, int, int, int, int, int);
  public void drawTexturedModalRect2(int, int, int, int);
  public void drawTexturedModelRectFromIcon(int, int, net.minecraft.util.Icon, int, int);
  static {};
}
```

### `net.minecraft.client.gui.GuiScreen`

已验证：

```text
Compiled from "GuiScreen.java"
public class net.minecraft.client.gui.GuiScreen extends net.minecraft.client.gui.Gui {
  protected net.minecraft.client.Minecraft mc;
  public int width;
  public int height;
  protected java.util.List buttonList;
  public boolean allowUserInput;
  protected net.minecraft.client.gui.FontRenderer fontRenderer;
  private net.minecraft.client.gui.GuiButton selectedButton;
  private int eventButton;
  private long lastMouseEvent;
  private int field_92018_d;
  public net.minecraft.client.gui.GuiScreen();
  public void drawScreen(int, int, float);
  protected void keyTyped(char, int);
  public static java.lang.String getClipboardString();
  public static void setClipboardString(java.lang.String);
  protected void mouseClicked(int, int, int);
  protected void mouseMovedOrUp(int, int, int);
  protected void mouseClickMove(int, int, int, long);
  protected void actionPerformed(net.minecraft.client.gui.GuiButton);
  public void setWorldAndResolution(net.minecraft.client.Minecraft, int, int);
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
}
```

### `net.minecraft.client.gui.GuiButton`

已验证：

```text
Compiled from "GuiButton.java"
public class net.minecraft.client.gui.GuiButton extends net.minecraft.client.gui.Gui {
  protected static final net.minecraft.util.ResourceLocation buttonTextures;
  protected int width;
  protected int height;
  public int xPosition;
  public int yPosition;
  public java.lang.String displayString;
  public int id;
  public boolean enabled;
  public boolean drawButton;
  protected boolean field_82253_i;
  private java.lang.String clicked_sound;
  private float clicked_sound_volume;
  private float clicked_sound_pitch;
  public boolean is_disconnect_button;
  public net.minecraft.client.gui.GuiButton(int, int, int, java.lang.String);
  public net.minecraft.client.gui.GuiButton(int, int, int, int, int, java.lang.String);
  protected int getHoverState(boolean);
  public void drawButton(net.minecraft.client.Minecraft, int, int);
  protected void mouseDragged(net.minecraft.client.Minecraft, int, int);
  public void mouseReleased(int, int);
  public boolean mousePressed(net.minecraft.client.Minecraft, int, int);
  public boolean func_82252_a();
  public void func_82251_b(int, int);
  public boolean isClickable();
  public net.minecraft.client.gui.GuiButton setClickedSound(java.lang.String, float, float);
  public void playClickedSound(net.minecraft.client.audio.SoundManager);
  static {};
}
```

### `net.minecraft.client.gui.inventory.GuiContainer`

已验证：

```text
Compiled from "GuiContainer.java"
public abstract class net.minecraft.client.gui.inventory.GuiContainer extends net.minecraft.client.gui.GuiScreen {
  protected static final net.minecraft.util.ResourceLocation field_110408_a;
  protected static net.minecraft.client.renderer.entity.RenderItem itemRenderer;
  protected int xSize;
  protected int ySize;
  public net.minecraft.inventory.Container inventorySlots;
  protected int guiLeft;
  protected int guiTop;
  private net.minecraft.inventory.Slot theSlot;
  private net.minecraft.inventory.Slot clickedSlot;
  private boolean isRightMouseClick;
  private net.minecraft.item.ItemStack draggedStack;
  private int field_85049_r;
  private int field_85048_s;
  private net.minecraft.inventory.Slot returningStackDestSlot;
  private long returningStackTime;
  private net.minecraft.item.ItemStack returningStack;
  private net.minecraft.inventory.Slot field_92033_y;
  private long field_92032_z;
  protected final java.util.Set field_94077_p;
  protected boolean field_94076_q;
  private int field_94071_C;
  private int field_94067_D;
  private boolean field_94068_E;
  private int field_94069_F;
  private long field_94070_G;
  private net.minecraft.inventory.Slot field_94072_H;
  private int field_94073_I;
  private boolean field_94074_J;
  private net.minecraft.item.ItemStack field_94075_K;
  public net.minecraft.client.gui.inventory.GuiContainer(net.minecraft.inventory.Container);
  public void initGui();
  public void drawScreen(int, int, float);
  private void drawItemStack(net.minecraft.item.ItemStack, int, int, java.lang.String);
  protected void drawItemStackTooltip(net.minecraft.item.ItemStack, int, int);
  protected void drawItemStackTooltip(net.minecraft.item.ItemStack, int, int, net.minecraft.inventory.Slot);
  protected void drawCreativeTabHoveringText(java.lang.String, int, int);
  protected void func_102021_a(java.util.List, int, int);
  protected void func_102021_a(java.util.List, int, int, boolean);
  protected void drawGuiContainerForegroundLayer(int, int);
  protected abstract void drawGuiContainerBackgroundLayer(float, int, int);
  private void drawSlotInventory(net.minecraft.inventory.Slot);
  private void func_94066_g();
  private net.minecraft.inventory.Slot getSlotAtPosition(int, int);
  protected void mouseClicked(int, int, int);
  protected void mouseClickMove(int, int, int, long);
  protected void mouseMovedOrUp(int, int, int);
  public boolean isMouseOverSlot(net.minecraft.inventory.Slot, int, int);
  protected boolean isPointInRegion(int, int, int, int, int, int);
  protected void handleMouseClick(net.minecraft.inventory.Slot, int, int, int);
  protected void keyTyped(char, int);
  protected boolean checkHotbarKeys(int);
  public void onGuiClosed();
  public boolean doesGuiPauseGame();
  public void updateScreen();
  public net.minecraft.inventory.Slot getSlotThatMouseIsOver(int, int);
  static {};
}
```

### `net.minecraft.client.gui.inventory.GuiCrafting`

已验证：

```text
Compiled from "GuiCrafting.java"
public class net.minecraft.client.gui.inventory.GuiCrafting extends net.minecraft.client.renderer.InventoryEffectRenderer {
  private static final net.minecraft.util.ResourceLocation craftingTableGuiTextures;
  public net.minecraft.client.gui.inventory.GuiCrafting(
      net.minecraft.entity.player.EntityPlayer,
      net.minecraft.world.World,
      int, int, int);
  protected void drawGuiContainerForegroundLayer(int, int);
  protected void drawGuiContainerBackgroundLayer(float, int, int);
  static {};
}
```

`GuiCrafting` 间接继承 `GuiContainer`。中间父类签名：

```text
public abstract class net.minecraft.client.renderer.InventoryEffectRenderer
    extends net.minecraft.client.gui.inventory.GuiContainer {
  private boolean field_74222_o;
  private int initial_tick;
  private static final net.minecraft.util.ResourceLocation sugar_icon;
  public net.minecraft.client.renderer.InventoryEffectRenderer(net.minecraft.inventory.Container);
  public void initGui();
  private void drawMalnourishedBoxTooltip(int, int);
  private void drawInsulinResistantBoxTooltip(int, int);
  private void drawCurseBoxTooltip(int, int);
  public void drawScreen(int, int, float);
  private void displayDebuffEffects();
  static {};
}
```

### `net.minecraft.client.gui.inventory.GuiFurnace`

已验证：

```text
Compiled from "GuiFurnace.java"
public class net.minecraft.client.gui.inventory.GuiFurnace
    extends net.minecraft.client.gui.inventory.GuiContainer {
  private static final net.minecraft.util.ResourceLocation furnaceGuiTextures;
  private net.minecraft.tileentity.TileEntityFurnace furnaceInventory;
  public net.minecraft.client.gui.inventory.GuiFurnace(
      net.minecraft.entity.player.EntityPlayer,
      net.minecraft.tileentity.TileEntityFurnace);
  protected void drawGuiContainerForegroundLayer(int, int);
  protected void drawGuiContainerBackgroundLayer(float, int, int);
  public void drawScreen(int, int, float);
  static {};
}
```

要求中的确切签名汇总：

```text
public void drawScreen(int, int, float);
protected abstract void drawGuiContainerBackgroundLayer(float, int, int);
protected void mouseClicked(int, int, int);
protected void actionPerformed(net.minecraft.client.gui.GuiButton);
public void initGui();
```

## 2. 在已有 GuiContainer 上添加控件

### 已验证的调用顺序

`GuiContainer.drawScreen(int,int,float)` 字节码开头：

```text
0:  aload_0
1:  invokevirtual drawDefaultBackground:()V
16: aload_0
17: fload_3
18: iload_1
19: iload_2
20: invokevirtual drawGuiContainerBackgroundLayer:(FII)V
43: aload_0
44: iload_1
45: iload_2
46: fload_3
47: invokespecial GuiScreen.drawScreen:(IIF)V
```

随后绘制 slots、前景层、拖动物品和 tooltip。`GuiScreen.drawScreen` 会遍历 `buttonList`：

```text
17: aload_0
18: getfield buttonList:Ljava/util/List;
28: checkcast net/minecraft/client/gui/GuiButton
33: aload 5
35: aload_0
36: getfield mc:Lnet/minecraft/client/Minecraft;
39: iload_1
40: iload_2
41: invokevirtual GuiButton.drawButton:(Lnet/minecraft/client/Minecraft;II)V
```

### 推荐 mixin 注入点

1. **初始化控件状态**

```text
GuiContainer.initGui()V
GuiCrafting.initGui()V       // 继承 InventoryEffectRenderer 的实现
GuiFurnace.initGui()V        // 继承 GuiContainer 的实现
```

建议 `@Inject(method = "initGui", at = @At("TAIL"))`。可加入 `buttonList`，或初始化独立 overlay 对象。

2. **绘制最上层悬浮选择器**

```text
GuiContainer.drawScreen(IIF)V
GuiCrafting.drawScreen(IIF)V
GuiFurnace.drawScreen(IIF)V
```

建议 `@Inject(at = @At("TAIL"))`。此时原版 slots、前景、拖动物品、原 tooltip 已绘制完，overlay 能位于最上层。

注意：`GuiCrafting` 的直接父类 `InventoryEffectRenderer` 自己覆盖了 `drawScreen(IIF)V`；若只 mixin `GuiContainer.drawScreen`，父方法内部调用仍会到该实现，但 TAIL 相对 MITE debuff 面板的最终层级需实机确认。若要求绝对最顶层，应分别 mixin `GuiCrafting` 和 `GuiFurnace`。

3. **拦截点击**

```text
GuiContainer.mouseClicked(III)V
```

建议 `@Inject(at = @At("HEAD"), cancellable = true)`。overlay 命中并处理后调用 `CallbackInfo.cancel()`，阻止 slot 点击。

这是高风险点。字节码证明原方法首先调用：

```text
0: aload_0
1: iload_1
2: iload_2
3: iload_3
4: invokespecial GuiScreen.mouseClicked:(III)V
```

若不在 HEAD 取消，overlay 点击可能同时触发 `GuiButton` 或容器槽位。

4. **释放及拖动**

```text
GuiContainer.mouseMovedOrUp(III)V
GuiContainer.mouseClickMove(IIIJ)V
```

分页滚动条或拖动控件应分别在 HEAD 注入并按命中取消。

5. **键盘及关闭清理**

```text
GuiContainer.keyTyped(CI)V
GuiContainer.onGuiClosed()V
GuiContainer.updateScreen()V
```

可处理 ESC、每 tick 状态和关闭时清理。

6. **按钮方案**

`GuiScreen.mouseClicked` 已验证只在左键 `button == 0` 时遍历 `buttonList`：

```text
37: aload 5
39: aload_0
40: getfield mc
43: iload_1
44: iload_2
45: invokevirtual GuiButton.mousePressed:(Minecraft;II)Z
69: aload_0
70: aload 5
72: invokevirtual actionPerformed:(GuiButton;)V
```

简单开关可向 `buttonList` 加 `GuiButton`，再 mixin：

```text
GuiScreen.actionPerformed(Lnet/minecraft/client/gui/GuiButton;)V
```

复杂物品网格仍应自绘，并在 `mouseClicked(III)V` HEAD 消费事件。

7. **滚轮**

已验证 `GuiScreen` 只有：

```text
public void handleMouseInput();
```

没有高层 `mouseScrolled` 方法。可行方案：

- mixin `GuiScreen.handleMouseInput()V`，读取 LWJGL `Mouse.getEventDWheel()`。
- 或 mixin `GuiContainer.handleMouseInput()V` 的继承调用点。

**未能确认**：当前调查未反编译 `handleMouseInput` 的完整字节码，滚轮注入点除方法级 HEAD/TAIL 外仍需实现阶段验证。

## 3. 贴图、字体、物品图标

### `TextureManager`

已验证：

```text
public final class net.minecraft.client.renderer.texture.TextureManager
    implements net.minecraft.client.renderer.texture.Tickable,
               net.minecraft.client.resources.ResourceManagerReloadListener {
  private final java.util.Map mapTextureObjects;
  private final java.util.Map mapResourceLocations;
  private final java.util.List listTickables;
  private final java.util.Map mapTextureCounters;
  private net.minecraft.client.resources.ResourceManager theResourceManager;
  private static final java.util.List registeredTextures;
  public net.minecraft.client.renderer.texture.TextureManager(
      net.minecraft.client.resources.ResourceManager);
  public void bindTexture(net.minecraft.util.ResourceLocation);
  public net.minecraft.util.ResourceLocation getResourceLocation(int);
  public boolean loadTextureMap(
      net.minecraft.util.ResourceLocation,
      net.minecraft.client.renderer.texture.TextureMap);
  public boolean loadTickableTexture(
      net.minecraft.util.ResourceLocation,
      net.minecraft.client.renderer.texture.TickableTextureObject);
  public boolean loadTexture(
      net.minecraft.util.ResourceLocation,
      net.minecraft.client.renderer.texture.TextureObject);
  public net.minecraft.client.renderer.texture.TextureObject getTexture(
      net.minecraft.util.ResourceLocation);
  public net.minecraft.util.ResourceLocation getDynamicTextureLocation(
      java.lang.String,
      net.minecraft.client.renderer.texture.DynamicTexture);
  public void tick();
  public void onResourceManagerReload(net.minecraft.client.resources.ResourceManager);
  public static void preloadTextures();
  public static void unloadTextures();
  static {};
}
```

`Minecraft` 已验证入口：

```text
public static net.minecraft.client.Minecraft getMinecraft();
public net.minecraft.client.renderer.texture.TextureManager getTextureManager();
public net.minecraft.client.resources.ResourceManager getResourceManager();
```

静态资源典型调用：

```java
Minecraft.getMinecraft().getTextureManager().bindTexture(location);
drawTexturedModalRect(x, y, u, v, width, height);
```

`drawTexturedModalRect` 的确切签名：

```text
public void drawTexturedModalRect(int, int, int, int, int, int);
```

六个参数按 1.6.4 GUI 惯例推测为 `x, y, u, v, width, height`；参数名未保留，语义属于**推测**。

### `ResourceLocation`

已验证存在：

```text
public final class net.minecraft.util.ResourceLocation {
  private final java.lang.String resourceDomain;
  private final java.lang.String resourcePath;
  private static java.util.List resources_to_verify;
  public boolean generate_encoded_file;
  public net.minecraft.util.ResourceLocation(java.lang.String, java.lang.String);
  public net.minecraft.util.ResourceLocation(java.lang.String, java.lang.String, boolean);
  public net.minecraft.util.ResourceLocation(java.lang.String);
  public net.minecraft.util.ResourceLocation(java.lang.String, boolean);
  private void setVerificationPending();
  public void verifyExistence();
  public boolean exists();
  public static void verifyResourceLocations();
  public java.lang.String getResourcePath();
  public java.lang.String getResourceDomain();
  public java.lang.String toString();
  public boolean equals(java.lang.Object);
  public int hashCode();
  public net.minecraft.util.ResourceLocation setGenerateEncodedFile(boolean);
  static {};
}
```

构造器字节码语义已验证：

```text
ResourceLocation(String domain, String path, boolean verify):
  domain 为 null 或空字符串时使用 "minecraft"
  path 必须非 null
  verify == true 时加入待验证列表

ResourceLocation(String combined, boolean verify):
  默认 domain = "minecraft"
  以 ':' 分割
  ':' 前长度大于 1 时作为 domain
  domain 转小写
  ':' 后作为 resourcePath
```

`toString()` 已验证返回：

```text
resourceDomain + ":" + resourcePath
```

MITE 额外行为：默认构造器会启用存在性验证。`exists()` 字节码只检查：

```text
Minecraft.mcDefaultResourcePack.resourceExists(this)
Minecraft.MITE_resource_pack.resourceExists(this)
```

**高风险/未能确认**：FishModLoader 模组自身 `assets/<modid>/...` 是否被合并进上述 ResourcePack。若未合并，`new ResourceLocation("polymorph", "...")` 会验证失败。需要结合 FML 资源注入实现或实机确认。

### `FontRenderer`

已验证核心签名：

```text
public int drawStringWithShadow(java.lang.String, int, int, int);
public int drawString(java.lang.String, int, int, int);
public int drawString(java.lang.String, int, int, int, boolean);
public int getStringWidth(java.lang.String);
public void drawSplitString(java.lang.String, int, int, int, int);
public java.util.List listFormattedStringToWidth(java.lang.String, int);
```

### `RenderItem`

已验证：

```text
public void renderItemIntoGUI(
    net.minecraft.client.gui.FontRenderer,
    net.minecraft.client.renderer.texture.TextureManager,
    net.minecraft.item.ItemStack, int, int);
public void renderItemAndEffectIntoGUI(
    net.minecraft.client.gui.FontRenderer,
    net.minecraft.client.renderer.texture.TextureManager,
    net.minecraft.item.ItemStack, int, int);
public void renderItemOverlayIntoGUI(
    net.minecraft.client.gui.FontRenderer,
    net.minecraft.client.renderer.texture.TextureManager,
    net.minecraft.item.ItemStack, int, int);
public void renderItemOverlayIntoGUI(
    net.minecraft.client.gui.FontRenderer,
    net.minecraft.client.renderer.texture.TextureManager,
    net.minecraft.item.ItemStack, int, int, java.lang.String);
public void renderIcon(int, int, net.minecraft.util.Icon, int, int);
```

`GuiContainer` 私有 `drawItemStack` 的字节码已验证原版组合：

```text
RenderItem.renderItemAndEffectIntoGUI(
    fontRenderer, mc.getTextureManager(), stack, x, y);
RenderItem.renderItemOverlayIntoGUI(
    fontRenderer, mc.getTextureManager(), stack, x, y, optionalText);
```

因此自定义配方输出图标应复用相同两步。

## 4. Tooltip

已验证 `GuiContainer` 直接提供：

```text
protected void drawItemStackTooltip(net.minecraft.item.ItemStack, int, int);
protected void drawItemStackTooltip(
    net.minecraft.item.ItemStack, int, int, net.minecraft.inventory.Slot);
protected void drawCreativeTabHoveringText(java.lang.String, int, int);
protected void func_102021_a(java.util.List, int, int);
protected void func_102021_a(java.util.List, int, int, boolean);
```

第一重载字节码：

```text
0: aload_0
1: aload_1
2: iload_2
3: iload_3
4: aconst_null
5: invokevirtual drawItemStackTooltip:(ItemStack;IILSlot;)V
```

第二重载从物品生成 tooltip：

```text
0: aload_1
1: aload_0
2: getfield mc
5: getfield Minecraft.thePlayer
8: invokestatic GuiScreen.isShiftKeyDown:()Z
11: aload 4
13: invokevirtual ItemStack.getTooltip:
    (EntityPlayer;ZSlot;)Ljava/util/List;
```

结论：

- overlay 位于 `GuiContainer` mixin 中时，可调用 shadow/accessor 暴露的 `drawItemStackTooltip(stack, mouseX, mouseY)`。
- 应在 overlay 物品图标绘制完成后、`drawScreen` TAIL 绘制 tooltip。
- `func_102021_a(List,int,int[,boolean])` 是通用多行 tooltip 绘制器。语义由调用结构推断，方法签名已验证，具体布尔参数含义**未能确认**。

## 5. 玩家与世界

### 玩家名字、UUID、世界

`EntityPlayer` 已验证：

```text
public final java.lang.String username;
public java.lang.String getEntityName();
public java.lang.String getCommandSenderName();
public net.minecraft.world.World getEntityWorld();
public void sendPacket(net.minecraft.network.packet.Packet);
public abstract net.minecraft.network.INetworkManager getNetManager();
```

UUID 定义于父类 `Entity`，已验证：

```text
public net.minecraft.world.World worldObj;
private java.util.UUID entityUniqueID;
public java.lang.String getEntityName();
public java.util.UUID getUniqueID();
public java.util.UUID getUniqueIDSilent();
```

结论：

- 名字：`player.username` 或 `player.getEntityName()`。
- UUID：`player.getUniqueID()`，继承自 `Entity`。
- 世界：`player.worldObj` 或 `player.getEntityWorld()`。
- MITE 的 UUID 是 `java.util.UUID`，不是现代 `GameProfile` API。

### `EntityPlayerMP`

已验证关键签名：

```text
public final class net.minecraft.entity.player.EntityPlayerMP
    extends net.minecraft.entity.player.EntityPlayer
    implements net.minecraft.inventory.ICrafting {
  public net.minecraft.network.NetServerHandler playerNetServerHandler;
  public net.minecraft.server.MinecraftServer mcServer;
  public net.minecraft.entity.player.EntityPlayerMP(
      net.minecraft.server.MinecraftServer,
      net.minecraft.world.World,
      java.lang.String,
      net.minecraft.item.ItemInWorldManager);
  public net.minecraft.world.WorldServer getServerForPlayer();
  public void sendPacket(net.minecraft.network.packet.Packet);
  public net.minecraft.network.INetworkManager getNetManager();
}
```

### `EntityClientPlayerMP`

已验证：

```text
public final class net.minecraft.client.entity.EntityClientPlayerMP
    extends net.minecraft.client.entity.EntityPlayerSP {
  public net.minecraft.client.multiplayer.NetClientHandler sendQueue;
  public net.minecraft.client.entity.EntityClientPlayerMP(
      net.minecraft.client.Minecraft,
      net.minecraft.world.World,
      net.minecraft.util.Session,
      net.minecraft.client.multiplayer.NetClientHandler);
  public void sendPacket(net.minecraft.network.packet.Packet);
  public net.minecraft.network.INetworkManager getNetManager();
}
```

其 `sendPacket` 字节码：

```text
0: aload_0
1: getfield sendQueue:Lnet/minecraft/client/multiplayer/NetClientHandler;
4: aload_1
5: invokevirtual NetClientHandler.addToSendQueue:(Packet;)V
8: return
```

### `World`

已验证字段及关键签名：

```text
public java.util.List loadedTileEntityList;
public java.util.List playerEntities;
public final boolean isRemote;
public net.minecraft.world.World(
    net.minecraft.world.storage.ISaveHandler,
    java.lang.String,
    net.minecraft.world.WorldProvider,
    net.minecraft.world.WorldSettings,
    net.minecraft.profiler.Profiler,
    net.minecraft.logging.ILogAgent,
    long, long);
public net.minecraft.world.World(
    net.minecraft.world.storage.ISaveHandler,
    java.lang.String,
    net.minecraft.world.WorldSettings,
    net.minecraft.world.WorldProvider,
    net.minecraft.profiler.Profiler,
    net.minecraft.logging.ILogAgent);
public net.minecraft.tileentity.TileEntity getBlockTileEntity(int, int, int);
public net.minecraft.entity.player.EntityPlayer getPlayerEntityByName(java.lang.String);
public final boolean isWorldClient();
public final boolean isWorldServer();
public final net.minecraft.client.multiplayer.WorldClient getAsWorldClient();
public final net.minecraft.world.WorldServer getAsWorldServer();
public final int getDimensionId();
public net.minecraft.world.World getWorld();
```

TileEntity 自身已验证：

```text
public net.minecraft.world.World worldObj;
public int xCoord;
public int yCoord;
public int zCoord;
public net.minecraft.world.World getWorldObj();
public void setWorldObj(net.minecraft.world.World);
```

### `WorldServer`

已验证关键签名：

```text
public class net.minecraft.world.WorldServer extends net.minecraft.world.World {
  public net.minecraft.world.WorldServer(
      net.minecraft.server.MinecraftServer,
      net.minecraft.world.storage.ISaveHandler,
      java.lang.String,
      int,
      net.minecraft.world.WorldSettings,
      net.minecraft.profiler.Profiler,
      net.minecraft.logging.ILogAgent);
  public void sendPacketToAllPlayersInThisDimension(net.minecraft.network.packet.Packet);
  public void sendPacketToAllNearbyPlayers(
      int, int, int, net.minecraft.network.packet.Packet, double);
  public void sendPacketToAllPlayersInAllDimensions(net.minecraft.network.packet.Packet);
  public java.util.List getTileEntityList(int, int, int, int, int, int);
  public net.minecraft.entity.Entity getEntityByID(int);
  public net.minecraft.server.MinecraftServer getMinecraftServer();
}
```

### `MinecraftServer`

已验证关键签名：

```text
public net.minecraft.world.WorldServer[] worldServers;
public net.minecraft.world.WorldServer worldServerForDimension(int);
public static net.minecraft.server.MinecraftServer getServer();
public net.minecraft.server.management.ServerConfigurationManager getConfigurationManager();
public static void sendPacketToAllPlayersOnServer(
    net.minecraft.network.packet.Packet);
public final net.minecraft.world.WorldServer getOverworld();
public final net.minecraft.world.WorldServer getUnderworld();
public final net.minecraft.world.WorldServer getNether();
public final net.minecraft.world.WorldServer getTheEnd();
```

## 6. 自定义包

### 类名纠正

题目中的 `net.minecraft.network.NetHandler` **不存在**。`javap` 返回找不到类。

真实类：

```text
net.minecraft.network.packet.NetHandler
```

jar 列表及 `javap` 均已验证。

### `Packet250CustomPayload`

完整签名：

```text
public class net.minecraft.network.packet.Packet250CustomPayload
    extends net.minecraft.network.packet.Packet {
  public java.lang.String channel;
  public int length;
  public byte[] data;
  public net.minecraft.network.packet.Packet250CustomPayload();
  public net.minecraft.network.packet.Packet250CustomPayload(
      java.lang.String, byte[]);
  public void readPacketData(java.io.DataInput);
  public void writePacketData(java.io.DataOutput);
  public void processPacket(net.minecraft.network.packet.NetHandler);
  public int getPacketSize();
}
```

构造器字节码已验证：

```text
channel = arg1
data = arg2
length = data.length
if (length > 32767)
  throw new IllegalArgumentException("Payload may not be larger than 32k")
```

### 服务端向单个玩家

已验证三种入口：

```text
EntityPlayerMP.playerNetServerHandler
NetServerHandler.sendPacket(net.minecraft.network.packet.Packet)
EntityPlayerMP.sendPacket(net.minecraft.network.packet.Packet)
```

`EntityPlayerMP.sendPacket` 字节码：

```text
0: aload_0
1: getfield playerNetServerHandler:Lnet/minecraft/network/NetServerHandler;
4: getfield NetServerHandler.netManager:Lnet/minecraft/network/INetworkManager;
7: aload_1
8: invokeinterface INetworkManager.addToSendQueue:(Packet;)V
13: return
```

因此单玩家发送可直接：

```java
player.sendPacket(new Packet250CustomPayload(channel, data));
```

或：

```java
player.playerNetServerHandler.sendPacket(packet);
```

### 客户端向服务端

已验证入口：

```text
EntityClientPlayerMP.sendPacket(Packet)
EntityClientPlayerMP.sendQueue
NetClientHandler.addToSendQueue(Packet)
Minecraft.getNetHandler()
```

客户端发送可直接：

```java
Minecraft.getMinecraft().thePlayer.sendPacket(
    new Packet250CustomPayload(channel, data));
```

### 接收入口

基类：

```text
public void NetHandler.handleCustomPayload(
    net.minecraft.network.packet.Packet250CustomPayload);
```

服务端：

```text
public void NetServerHandler.handleCustomPayload(
    net.minecraft.network.packet.Packet250CustomPayload);
```

客户端：

```text
public void NetClientHandler.handleCustomPayload(
    net.minecraft.network.packet.Packet250CustomPayload);
```

可行 mixin：

```text
NetServerHandler.handleCustomPayload(Lnet/minecraft/network/packet/Packet250CustomPayload;)V
NetClientHandler.handleCustomPayload(Lnet/minecraft/network/packet/Packet250CustomPayload;)V
```

建议 `HEAD` 检查 `packet.channel`。识别 Polymorph channel 后解析 `packet.data` 并取消原方法；未知 channel 必须放行。

**高风险**：未验证这些 handler 是否总在游戏主线程执行。不要默认线程安全。配方/容器变更是否需排入主线程，仍需检查 `INetworkManager` 和 FishModLoader 线程模型。

## 7. `NBTTagCompound` 完整签名

已验证：

```text
Compiled from "NBTTagCompound.java"
public final class net.minecraft.nbt.NBTTagCompound
    extends net.minecraft.nbt.NBTBase {
  private java.util.Map tagMap;
  public net.minecraft.nbt.NBTTagCompound();
  public net.minecraft.nbt.NBTTagCompound(java.lang.String);
  void write(java.io.DataOutput) throws java.io.IOException;
  void load(java.io.DataInput, int) throws java.io.IOException;
  public java.util.Collection getTags();
  public void setTag(java.lang.String, net.minecraft.nbt.NBTBase);
  public void setByte(java.lang.String, byte);
  public void setShort(java.lang.String, short);
  public void setInteger(java.lang.String, int);
  public void setLong(java.lang.String, long);
  public void setFloat(java.lang.String, float);
  public void setDouble(java.lang.String, double);
  public void setString(java.lang.String, java.lang.String);
  public void setByteArray(java.lang.String, byte[]);
  public void setIntArray(java.lang.String, int[]);
  public void setCompoundTag(
      java.lang.String, net.minecraft.nbt.NBTTagCompound);
  public void setBoolean(java.lang.String, boolean);
  public net.minecraft.nbt.NBTBase getTag(java.lang.String);
  public boolean hasKey(java.lang.String);
  public byte getByte(java.lang.String);
  public short getShort(java.lang.String);
  public int getInteger(java.lang.String);
  public int getIntegerWithDefault(java.lang.String, int);
  public long getLong(java.lang.String);
  public float getFloat(java.lang.String);
  public double getDouble(java.lang.String);
  public java.lang.String getString(java.lang.String);
  public byte[] getByteArray(java.lang.String);
  public int[] getIntArray(java.lang.String);
  public net.minecraft.nbt.NBTTagCompound getCompoundTag(java.lang.String);
  public net.minecraft.nbt.NBTTagList getTagList(java.lang.String);
  public boolean getBoolean(java.lang.String);
  public void removeTag(java.lang.String);
  public java.lang.String toString();
  public boolean hasNoTags();
  private net.minecraft.crash.CrashReport createCrashReport(
      java.lang.String, int, java.lang.ClassCastException);
  public net.minecraft.nbt.NBTBase copy();
  public boolean equals(java.lang.Object);
  public int hashCode();
  static java.util.Map getTagMap(
      net.minecraft.nbt.NBTTagCompound);
}
```

列表配套类型：

```text
public final class net.minecraft.nbt.NBTTagList
    extends net.minecraft.nbt.NBTBase {
  private java.util.List tagList;
  private byte tagType;
  public net.minecraft.nbt.NBTTagList();
  public net.minecraft.nbt.NBTTagList(java.lang.String);
  void write(java.io.DataOutput) throws java.io.IOException;
  void load(java.io.DataInput, int) throws java.io.IOException;
  public java.lang.String toString();
  public void appendTag(net.minecraft.nbt.NBTBase);
  public net.minecraft.nbt.NBTBase removeTag(int);
  public net.minecraft.nbt.NBTBase tagAt(int);
  public int tagCount();
  public net.minecraft.nbt.NBTBase copy();
  public boolean equals(java.lang.Object);
  public int hashCode();
}
```

## 8. ResourceLocation 最终结论

**已验证存在**：`net.minecraft.util.ResourceLocation`。

推荐表达：

```java
new ResourceLocation("polymorph", "textures/gui/recipe_selector.png")
```

或：

```java
new ResourceLocation("polymorph:textures/gui/recipe_selector.png")
```

MITE 的默认构造器会登记资源存在性验证。若需延迟或绕过该登记，存在布尔重载：

```java
new ResourceLocation(domain, path, false)
new ResourceLocation(combined, false)
```

布尔值控制是否调用 `setVerificationPending()`，该语义由构造器字节码直接验证。

资源在 jar 中采用标准路径，例如 ground truth jar 已验证包含：

```text
assets/minecraft/textures/blocks/anvil_base.png
assets/minecraft/textures/blocks/beacon.png
...
```

因此模组静态贴图的预期 jar 路径是：

```text
assets/polymorph/textures/gui/recipe_selector.png
```

但 FishModLoader 是否自动加载该 domain 属于**未能确认**，不是 ground truth jar 可单独证明的事实。

## 移植底座结论

- GUI overlay 可基于 `GuiContainer` mixin 实现。
- `drawScreen(IIF)V` TAIL 绘制最上层。
- `mouseClicked(III)V` HEAD + cancellable 消费点击。
- `initGui()V` TAIL 初始化。
- 滚轮从 `handleMouseInput()V` 接入。
- 物品用 `RenderItem.renderItemAndEffectIntoGUI` 和 `renderItemOverlayIntoGUI`。
- tooltip 复用 `GuiContainer.drawItemStackTooltip`。
- 双向网络使用 `Packet250CustomPayload`。
- 单玩家 S2C 使用 `EntityPlayerMP.sendPacket`。
- C2S 使用 `EntityClientPlayerMP.sendPacket`。
- 身份键可使用 `Entity.getUniqueID()`；名字可用 `EntityPlayer.getEntityName()`。
- 世界 TileEntity 使用 `World.getBlockTileEntity(int,int,int)`。

## 残余风险

- **高**：FishModLoader 自定义资源 domain 的加载与打包方式未确认。
- **高**：`handleCustomPayload` 所在线程未确认；容器修改可能需要主线程调度。
- **中**：`GuiCrafting` 经 `InventoryEffectRenderer.drawScreen` 绘制 MITE 状态面板，应实机验证 overlay TAIL 的最终层级。
- **中**：滚轮没有专用 GUI 回调，`handleMouseInput` 的准确注入位置需实现阶段反编译确认。
- **中**：若混入公共 `GuiContainer`，必须限定仅 crafting/furnace 或匹配目标容器，否则所有容器都会加载 Polymorph 控件。
- **低**：`func_102021_a(List,int,int,boolean)` 的布尔参数含义未确认；物品 tooltip 不依赖该含义。