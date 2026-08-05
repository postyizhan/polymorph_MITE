# 编译与运行基底核验

> 目标路径：`D:/code/polymorph_MITE/.port/07-integration-verified.md`  
> 本次严格只读。未创建 `/tmp/ric2`，改用 `unzip -p` 读取 sources jar，内容等价且未产生文件。唯一例外是用户明确允许的 `compileJava`。

## 1. 命名空间与实际编译 jar

### 已验证

`/tmp/mitejar.txt` 指向：

```text
/c/Users/postyizhan/.gradle/caches/fml-loom/minecraftMaven/net/minecraft/minecraft-merged-empty-intermediate/1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2/minecraft-merged-empty-intermediate-1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+hash.1614893260-v2.jar
```

该 jar 使用扁平命名空间：

```text
net.minecraft.ServerPlayer
net.minecraft.ItemStack
net.minecraft.Packet
net.minecraft.ContainerFurnace
```

九个指定类均在该 jar 中存在，且 `javap -p` 成功。

### blocker：两个 named jar 的命名空间不同

`FishModLoader/build/tmp/mite-named.jar` 不是本项目实际编译所见的扁平命名空间。它包含：

```text
net/minecraft/network/packet/Packet.class
net/minecraft/item/ItemStack.class
net/minecraft/nbt/NBTTagCompound.class
```

而 `/tmp/mitejar.txt` 对应 jar 包含：

```text
net/minecraft/Packet.class
net/minecraft/ItemStack.class
net/minecraft/NBTTagCompound.class
```

结论：本项目源码、Mixin target、AW descriptor 必须按 `/tmp/mitejar.txt` 的扁平命名空间编写。不能把 `FishModLoader/build/tmp/mite-named.jar` 的分层包名复制进本项目源码。

## 2. RustedIronCore 1.5.0 网络机制

来源：

```text
C:/Users/postyizhan/.gradle/caches/modules-2/files-2.1/com.github.MinecraftIsTooEasy/RustedIronCore/1.5.0/be65fefbf6967fe1aa690fa67c2d67254d6f5385/RustedIronCore-1.5.0-sources.jar
```

### 2.1 上游不存在“RIC 自己使用的双向包”

`moddedmite/rustedironcore/internal/network/Packets.java:21-31`：

```java
public static void registerServerReaders() {
}

public static void registerClientReaders() {
    PacketReader.registerClientPacketReader(UpdateNutrition, S2CUpdateNutrition::new);
    PacketReader.registerClientPacketReader(SyncNutritionLimit, S2CSyncNutritionLimit::new);
    PacketReader.registerClientPacketReader(SyncTradeRecipe, S2CSyncTradeRecipe::new);
    PacketReader.registerClientPacketReader(OpenGuiTips, packetByteBuf -> new S2COpenGuiTips());
    PacketReader.registerClientPacketReader(UpdateTime, Packet4UpdateTimeDelegate::new);
    PacketReader.registerClientPacketReader(UpdateTimeSmall, Packet92UpdateTimeSmallDelegate::new);
}
```

`internal/network/packets/` 只有：

```text
S2COpenGuiTips.java
S2CSyncNutritionLimit.java
S2CSyncTradeRecipe.java
S2CUpdateNutrition.java
```

因此无法提供“RIC 自己定义并注册双向包”的真实例子。上游事实是：RIC 自己只注册了 S2C 包，C2S 注册表为空。

### 2.2 完整真实 S2C 模板

`internal/network/packets/S2CSyncNutritionLimit.java:11-35`：

```java
public class S2CSyncNutritionLimit implements Packet {
    private final int limit;

    public S2CSyncNutritionLimit(int limit) {
        this.limit = limit;
    }

    public S2CSyncNutritionLimit(PacketByteBuf packetByteBuf) {
        this(packetByteBuf.readInt());
    }

    @Override
    public void write(PacketByteBuf packetByteBuf) {
        packetByteBuf.writeInt(this.limit);
    }

    @Override
    public void apply(EntityPlayer entityPlayer) {
        ((ClientPlayerAPI) (EntityClientPlayerMP) entityPlayer)
                .ric$SetNutritionLimit(this.limit);
    }

    @Override
    public ResourceLocation getChannel() {
        return Packets.SyncNutritionLimit;
    }
}
```

注册：

```java
PacketReader.registerClientPacketReader(
        Packets.SyncNutritionLimit,
        S2CSyncNutritionLimit::new
);
```

发送：

```java
Network.sendToClient(serverPlayer, packet);
Network.sendToAllPlayers(packet);
```

### 2.3 Polymorph 双向模板

这是基于已验证 API 的直接组合，不是 RIC 自用实例：

```java
public final class PolymorphPackets {
    public static final ResourceLocation SELECT =
            new ResourceLocation("polymorph", "select");
    public static final ResourceLocation SYNC =
            new ResourceLocation("polymorph", "sync");

    public static void registerServerReaders() {
        PacketReader.registerServerPacketReader(SELECT, C2SSelectRecipe::new);
    }

    public static void registerClientReaders() {
        PacketReader.registerClientPacketReader(SYNC, S2CSyncRecipes::new);
    }
}
```

发送方向：

```java
Network.sendToServer(new C2SSelectRecipe(...));
Network.sendToClient(serverPlayer, new S2CSyncRecipes(...));
```

`network/Network.java:31-47` 的真实签名：

```java
public static void sendToClient(ServerPlayer player, Packet packet);
public static void sendToAllPlayers(Packet packet);
public static void sendToServer(Packet packet);
```

`network/PacketReader.java:8-19`：

```java
public static final Map<String, PacketSupplier> clientReaders;
public static final Map<String, PacketSupplier> serverReaders;
public static void registerServerPacketReader(ResourceLocation, PacketSupplier);
public static void registerClientPacketReader(ResourceLocation, PacketSupplier);
```

### 2.4 底层确认

`network/Packet.java:10-23`：

```java
public interface Packet {
    void write(PacketByteBuf packetByteBuf);
    void apply(EntityPlayer entityPlayer);
    ResourceLocation getChannel();

    default Packet250CustomPayload toVanilla() {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        PacketByteBuf buf = PacketByteBuf.out(dos);
        this.write(buf);
        return new Packet250CustomPayload(
                this.getChannel().toString(),
                baos.toByteArray()
        );
    }
}
```

服务端接收见 `mixin/network/NetServerHandlerMixin.java:24-33`：

```java
PacketSupplier packetSupplier =
        PacketReader.serverReaders.get(payload.channel);
Packet packet = packetSupplier.readPacket(
        PacketByteBuf.in(new DataInputStream(
                new ByteArrayInputStream(payload.data))));
packet.apply(this.playerEntity);
```

客户端接收见 `mixin/network/NetClientHandlerMixin.java:31-39`。

## 3. PacketByteBuf 完整接口与实现

`moddedmite/rustedironcore/network/PacketByteBuf.java:13-80`：

```java
public interface PacketByteBuf {
    DataInputStream getInputStream();
    DataOutputStream getOutputStream();
    byte readByte();
    short readShort();
    ItemStack readItemStack();
    String readString();
    int readInt();
    int readVarInt();
    boolean readBoolean();
    float readFloat();
    MerchantRecipeList readMerchantRecipeList();
    double readDouble();
    long readLong();
    String readUTF();
    int readUnsignedByte();
    int readUnsignedShort();
    int read(byte[] b);
    int read(byte[] b, int off, int len);
    void readFully(byte[] b);
    void readFully(byte[] b, int off, int len);
    void writeByte(int value);
    void writeShort(int value);
    void writeItemStack(ItemStack stack);
    void writeString(String string);
    void writeInt(int value);
    void writeVarInt(int value);
    void writeBoolean(boolean value);
    void writeFloat(float value);
    void writeMerchantRecipeList(MerchantRecipeList list);
    void writeDouble(double value);
    void writeLong(long value);
    void writeUTF(String value);
    void write(int value);
    void write(byte[] b, int off, int len);
}
```

没有单独的 `PacketByteBufImpl` 类。实现是接口内的两个匿名对象：

```java
static PacketByteBuf out(DataOutputStream out)
static PacketByteBuf in(DataInputStream in)
```

输出对象所有 read 方法抛 `UnsupportedOperationException`。输入对象所有 write 方法抛 `UnsupportedOperationException`。

### ItemStack 实现

`PacketByteBuf.java:122-128`：

```java
public void writeItemStack(ItemStack stack) {
    try {
        Packet.writeItemStack(stack, out);
    } catch (IOException e) {
        throw new UncheckedIOException(e);
    }
}
```

`PacketByteBuf.java:340-346`：

```java
public ItemStack readItemStack() {
    try {
        return Packet.readItemStack(in);
    } catch (IOException e) {
        throw new UncheckedIOException(e);
    }
}
```

`javap -p -c net.minecraft.Packet` 原始证据：

```text
public static void writeItemStack(net.minecraft.ItemStack, java.io.DataOutput)
  0: aload_0
  1: ifnonnull 14
  4: aload_1
  5: iconst_m1
  6: invokeinterface java/io/DataOutput.writeShort:(I)V
```

```text
public static net.minecraft.ItemStack readItemStack(java.io.DataInput)
  2: aload_0
  3: invokeinterface java/io/DataInput.readShort:()S
  9: iload_2
 10: iflt 89
 ...
 64: aload_1
 65: aload_0
 66: invokestatic readNBTTagCompound:(Ljava/io/DataInput;)Lnet/minecraft/NBTTagCompound;
 69: putfield net/minecraft/ItemStack.stackTagCompound:Lnet/minecraft/NBTTagCompound;
```

结论：

- `null ItemStack`：已验证支持。写入 `short -1`，读取负 item ID 返回 `null`。
- NBT：已验证支持，但不是无条件传输。
- `Packet.writeItemStack` 仅当 `Item.isDamageable()` 或 `Item.getShareTag()` 为 true 时传输 `stackTagCompound`。
- NBT 使用 `CompressedStreamTools.compress/decompress`。
- NBT 本身为 null 时也用 `short -1`。
- MITE 还传输 `EnumQuality` 和可损坏物品的完整 damage。
- ItemStack 列表应先写长度，再逐项调用 `writeItemStack`；读取时先校验长度上限。

### 已验证缺陷

`PacketByteBuf.java:202-208`：

```java
public void write(byte[] b, int off, int len) {
    out.write(b);
}
```

它忽略 `off` 和 `len`。不要用这个重载发送局部数组。

## 4. Handlers 回调定义

### 4.1 注册基础类

`api/event/AbstractHandler.java:6-24`：

```java
public class AbstractHandler<T> {
    protected final List<T> listeners;
    public void register(T listener);
    public void unregister(T listener);
    public List<T> getListeners();
}
```

### 4.2 Crafting

`Handlers.java:74`：

```java
public static final CraftingHandler Crafting = new CraftingHandler();
```

`CraftingHandler` 没有专门 listener 接口。它继承：

```java
EventHandler<CraftingRecipeRegisterEvent>
```

注册签名：

```java
Handlers.Crafting.register(
        (CraftingRecipeRegisterEvent event) -> { ... });
Handlers.Crafting.registerPre(Consumer<CraftingRecipeRegisterEvent>);
Handlers.Crafting.registerPost(Consumer<CraftingRecipeRegisterEvent>);
```

`CraftingHandler.java` 额外公开：

```java
public void registerArmorRepairRecipe(Item repairItem, Material material);
public CraftingResult repairArmor(
        EntityPlayer player, ItemStack first, ItemStack second);
```

注意：`EventHandler.publish()` 在发布后会清空 pre、listeners、post，见 `EventHandler.java:31-37`。该事件是一次性配方注册阶段事件。

### 4.3 Tick

`TickHandler.java:12-34` 与 `ITickListener.java:10-29`：

```java
public interface ITickListener {
    default void onEntityPlayerTick(EntityPlayer player) {}
    default void onClientTick(Minecraft client) {}
    default void onServerTick(MinecraftServer server) {}
    default void onRenderTick(float partialTick) {}
    default void onEntityTick(Entity entity) {}
}
```

注册：

```java
Handlers.Tick.register(new ITickListener() {
    @Override
    public void onClientTick(Minecraft client) {
    }
});
```

`ITickListener.onServerTick` 源码误标为 `@Environment(EnvType.CLIENT)`；`TickHandler.onServerTick` 则标为 SERVER。实现不要依赖 listener 上这个错误注解做侧别判断。

### 4.4 Connection

`IConnectionListener.java:10-25`：

```java
public interface IConnectionListener {
    default void onClientConnection(
            NetClientHandler handler, String server, int port) {}
    default void onIntegratedConnection(
            NetClientHandler handler, MinecraftServer server) {}
    default void onClientLoggedIn(
            NetClientHandler handler, Packet1Login login) {}
    default void onClientQuit(
            NetClientHandler handler,
            Packet255KickDisconnect disconnect) {}
}
```

这是客户端连接生命周期。玩家服务端登出不在 `Handlers.Connection`。

### 4.5 Initialization

`IInitializationListener.java:6-12`：

```java
public interface IInitializationListener {
    default void onClientStarted(Minecraft client) {}
    default void onServerStarted(MinecraftServer server) {}
}
```

### 4.6 玩家登出清理

应使用 `Handlers.PlayerEvent`：

```java
public interface IPlayerEventListener {
    default void onPlayerLoggedIn(PlayerLoggedInEvent event) {}
    default void onPlayerLoggedOut(PlayerLoggedOutEvent event) {}
}
```

`PlayerLoggedOutEvent.java:5`：

```java
public record PlayerLoggedOutEvent(ServerPlayer player) {}
```

注册：

```java
Handlers.PlayerEvent.register(new IPlayerEventListener() {
    @Override
    public void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
        ServerPlayer player = event.player();
    }
});
```

客户端断开时清理客户端缓存：`Handlers.Connection.onClientQuit`。  
服务端玩家登出时清理服务端缓存：`Handlers.PlayerEvent.onPlayerLoggedOut`。

## 5. FML 配置体系

已读全部文件：

```text
FishModLoader/src/main/java/net/xiaoyu233/fml/config/Codec.java
Config.java
ConfigCategory.java
ConfigEntry.java
ConfigRegistry.java
ConfigRoot.java
Configs.java
InjectionConfig.java
RangedConfigEntry.java
```

关键事实：

- `Codec` 内建 Boolean、Double、Float、File、Integer、String。
- 配置值存于 `FieldReference<T>`。
- `ConfigRoot.create(version)` 创建根。
- `ConfigRegistry` 将文件放在 `FishModLoader.CONFIG_DIR` 下，见 `ConfigRegistry.java:14-18`。
- `reloadConfig()` 读取配置并执行可选 reload callback，见 `ConfigRegistry.java:46-49`。
- 缺失文件会按 UTF-8 创建 JSON，见 `ConfigRoot.java:44-64`。
- 旧 `config_version` 小于当前版本时，整个文件重置为默认配置，见 `ConfigRoot.java:81-99`。
- 带注释的 entry 实际编码为 `{"_comment":"...","value":...}`。

RIC 真实例子见 sources jar：

```text
moddedmite/rustedironcore/internal/config/RICConfig.java:11-30
```

### 可直接编译的最小客户端配置类

```java
package com.github.postyizhan.polymorph.config;

import java.io.File;
import net.xiaoyu233.fml.config.ConfigEntry;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.ConfigRoot;
import net.xiaoyu233.fml.util.FieldReference;

public final class PolymorphClientConfig {
    public static final FieldReference<Boolean> SHOW_WIDGET =
            new FieldReference<>(true);

    public static final ConfigRoot ROOT = ConfigRoot.create(1)
            .addEntry(ConfigEntry.of("showWidget", SHOW_WIDGET)
                    .withComment("显示配方选择按钮"));

    public static final ConfigRegistry INSTANCE =
            new ConfigRegistry(
                    ROOT,
                    new File("polymorph-client.json"));

    private PolymorphClientConfig() {
    }

    public static void load() {
        INSTANCE.reloadConfig();
    }
}
```

`new File("polymorph-client.json")` 最终解析到 FML 配置目录，不是游戏根目录。

## 6. 本地化

### 6.1 原版 1.6.4 资产格式

目录：

```text
C:/Users/postyizhan/.gradle/caches/fml-loom/assets/legacy/1.6.4/lang/
```

共 67 个语言文件。真实文件名包括：

```text
zh_CN.lang
zh_TW.lang
en_GB.lang
```

该缓存中没有 `en_US.lang`。`zh_CN.lang` 是 UTF-8 文本，格式为 Java properties 风格：

```properties
achievement.acquireIron=来硬的
achievement.acquireIron.desc=冶炼出一块铁锭
```

### 6.2 FML 对 mod 本地化的扩展

`LanguageLoaderTrans.java:55-98` 明确额外读取：

```text
lang/<locale>.json
```

并按命名空间查找：

```java
resourceManager.getAllResources(
        new ResourceLocation(namespace, fileName));
```

JSON 内容必须是字符串键值对象：

```json
{
  "polymorph.gui.select": "选择配方"
}
```

`DefaultResourcePackMixin.java:107-115` 从 classpath 读取：

```text
/assets/<resource-domain>/<resource-path>
```

因此 Polymorph 应放置：

```text
src/main/resources/assets/polymorph/lang/en_US.json
src/main/resources/assets/polymorph/lang/zh_CN.json
```

初始化时必须调用：

```java
ModResourceManager.addResourcePackDomain("polymorph");
```

当前 FML 有一个实现错误：

```java
public static Set<String> getJsonNamespaces() {
    return namespaces;
}
```

见 `ModResourceManager.java:30-32`。它没有返回 `jsonNamespaces`。因此仅调用：

```java
ModResourceManager.ableToJsonLang("polymorph");
```

当前版本无效。`addResourcePackDomain("polymorph")` 才会让 JSON loader 遍历该 namespace。可以同时调用两者用于兼容未来修复，但不能省略前者。

### 6.3 代码取翻译

`javap -p net.minecraft.StatCollector`：

```text
public class net.minecraft.StatCollector {
  private static net.minecraft.StringTranslate localizedName;
  public static java.lang.String translateToLocal(java.lang.String);
  public static java.lang.String translateToLocalFormatted(
      java.lang.String, java.lang.Object...);
  public static boolean func_94522_b(java.lang.String);
  static {};
}
```

用法：

```java
String title =
        StatCollector.translateToLocal("polymorph.gui.select");

String formatted =
        StatCollector.translateToLocalFormatted(
                "polymorph.gui.recipe_count", count);
```

## 7. 指定 MITE 类的 javap 验证

以下均来自 `/tmp/mitejar.txt` 的实际编译 jar。

### `net.minecraft.ServerPlayer`

```text
public final class net.minecraft.ServerPlayer
    extends net.minecraft.EntityPlayer
    implements net.minecraft.ICrafting
```

Polymorph 相关签名：

```text
public net.minecraft.NetServerHandler playerNetServerHandler;
public net.minecraft.ServerPlayer(
    net.minecraft.server.MinecraftServer,
    net.minecraft.World,
    java.lang.String,
    net.minecraft.ItemInWorldManager);
public void sendSlotContents(net.minecraft.Container,int,net.minecraft.ItemStack);
public void sendContainerToPlayer(net.minecraft.Container);
public void sendContainerAndContentsToPlayer(
    net.minecraft.Container,java.util.List);
public void sendProgressBarUpdate(net.minecraft.Container,int,int);
public void closeScreen();
public void closeContainer();
public void sendPacket(net.minecraft.Packet);
public net.minecraft.INetworkManager getNetManager();
```

### `net.minecraft.EntityClientPlayerMP`

```text
public final class net.minecraft.EntityClientPlayerMP
    extends net.minecraft.ClientPlayer
```

相关签名：

```text
public net.minecraft.NetClientHandler sendQueue;
public net.minecraft.EntityClientPlayerMP(
    net.minecraft.Minecraft,
    net.minecraft.World,
    net.minecraft.Session,
    net.minecraft.NetClientHandler);
public void onUpdate();
public void closeScreen();
public void sendPacket(net.minecraft.Packet);
public net.minecraft.INetworkManager getNetManager();
```

### `net.minecraft.NetServerHandler`

```text
public class net.minecraft.NetServerHandler
    extends net.minecraft.NetHandler
```

相关签名：

```text
public final net.minecraft.INetworkManager netManager;
public boolean connectionClosed;
public net.minecraft.ServerPlayer playerEntity;
public net.minecraft.NetServerHandler(
    net.minecraft.server.MinecraftServer,
    net.minecraft.INetworkManager,
    net.minecraft.ServerPlayer);
public void networkTick();
public void sendPacketToPlayer(net.minecraft.Packet);
public void handleCustomPayload(net.minecraft.Packet250CustomPayload);
public boolean isConnectionClosed();
public net.minecraft.INetworkManager getNetManager();
```

### `net.minecraft.NetClientHandler`

```text
public class net.minecraft.NetClientHandler
    extends net.minecraft.NetHandler
```

相关签名：

```text
private net.minecraft.INetworkManager netManager;
private net.minecraft.Minecraft mc;
public net.minecraft.NetClientHandler(
    net.minecraft.Minecraft,java.lang.String,int)
    throws java.io.IOException;
public net.minecraft.NetClientHandler(
    net.minecraft.Minecraft,net.minecraft.IntegratedServer)
    throws java.io.IOException;
public void cleanup();
public void processReadPackets();
public void handleLogin(net.minecraft.Packet1Login);
public void handleKickDisconnect(net.minecraft.Packet255KickDisconnect);
public void quitWithPacket(net.minecraft.Packet);
public void addToSendQueue(net.minecraft.Packet);
public void disconnect();
public void handleCustomPayload(net.minecraft.Packet250CustomPayload);
public net.minecraft.INetworkManager getNetManager();
```

### `net.minecraft.Minecraft`

```text
public final class net.minecraft.Minecraft
    implements net.minecraft.IPlayerUsage
```

相关签名：

```text
public static net.minecraft.Minecraft theMinecraft;
public net.minecraft.WorldClient theWorld;
public net.minecraft.EntityClientPlayerMP thePlayer;
public net.minecraft.GuiScreen currentScreen;
public net.minecraft.GameSettings gameSettings;
public void runTick();
public void displayGuiScreen(net.minecraft.GuiScreen);
public void loadWorld(net.minecraft.WorldClient);
public net.minecraft.NetClientHandler getNetHandler();
public static net.minecraft.Minecraft getMinecraft();
public net.minecraft.ResourceManager getResourceManager();
public net.minecraft.LanguageManager getLanguageManager();
public static net.minecraft.EntityClientPlayerMP getClientPlayer();
public static void clearWorldSessionClientData();
```

### `net.minecraft.StatCollector`

```text
public static java.lang.String translateToLocal(java.lang.String);
public static java.lang.String translateToLocalFormatted(
    java.lang.String,java.lang.Object...);
public static boolean func_94522_b(java.lang.String);
```

### `net.minecraft.NBTTagCompound`

```text
public final class net.minecraft.NBTTagCompound
    extends net.minecraft.NBTBase
```

完整公开数据接口：

```text
public NBTTagCompound();
public NBTTagCompound(String);
public Collection getTags();
public void setTag(String,NBTBase);
public void setByte(String,byte);
public void setShort(String,short);
public void setInteger(String,int);
public void setLong(String,long);
public void setFloat(String,float);
public void setDouble(String,double);
public void setString(String,String);
public void setByteArray(String,byte[]);
public void setIntArray(String,int[]);
public void setCompoundTag(String,NBTTagCompound);
public void setBoolean(String,boolean);
public NBTBase getTag(String);
public boolean hasKey(String);
public byte getByte(String);
public short getShort(String);
public int getInteger(String);
public int getIntegerWithDefault(String,int);
public long getLong(String);
public float getFloat(String);
public double getDouble(String);
public String getString(String);
public byte[] getByteArray(String);
public int[] getIntArray(String);
public NBTTagCompound getCompoundTag(String);
public NBTTagList getTagList(String);
public boolean getBoolean(String);
public void removeTag(String);
public boolean hasNoTags();
public NBTBase copy();
```

### `net.minecraft.TileEntityFurnace`

```text
public class net.minecraft.TileEntityFurnace
    extends net.minecraft.TileEntity
    implements net.minecraft.ISidedInventory
```

完整 Polymorph 相关签名：

```text
private net.minecraft.ItemStack[] furnaceItemStacks;
public int furnaceBurnTime;
public int heat_level;
public int currentItemBurnTime;
public int furnaceCookTime;
public int getSizeInventory();
public net.minecraft.ItemStack getStackInSlot(int);
public net.minecraft.ItemStack decrStackSize(int,int);
public void setInventorySlotContents(int,net.minecraft.ItemStack);
public void readFromNBT(net.minecraft.NBTTagCompound);
public void writeToNBT(net.minecraft.NBTTagCompound);
public void updateEntity();
private boolean canSmelt(int);
public void smeltItem(int);
public boolean isUseableByPlayer(net.minecraft.EntityPlayer);
public net.minecraft.ItemStack getInputItemStack();
public net.minecraft.ItemStack getFuelItemStack();
public net.minecraft.ItemStack getOutputItemStack();
```

### `net.minecraft.ContainerFurnace`

完整 `javap -p`：

```text
public class net.minecraft.ContainerFurnace
    extends net.minecraft.Container {
  private net.minecraft.TileEntityFurnace furnace;
  private int lastCookTime;
  private int lastBurnTime;
  private int lastItemBurnTime;
  private int last_sent_heat_level;
  private boolean prevent_sizzle_sound;
  private int sizzle_sound_cooldown;
  public static final int SLOT_INDEX_INPUT;
  public static final int SLOT_INDEX_FUEL;
  public net.minecraft.ContainerFurnace(
      net.minecraft.EntityPlayer,
      net.minecraft.TileEntityFurnace);
  public void addCraftingToCrafters(net.minecraft.ICrafting);
  public void detectAndSendChanges();
  public void updateProgressBar(int,int);
  public boolean canInteractWith(net.minecraft.EntityPlayer);
  public boolean canPlayerAddItemToSmelt(net.minecraft.Item);
  public net.minecraft.ItemStack transferStackInSlot(
      net.minecraft.EntityPlayer,int);
  public net.minecraft.TileEntityFurnace getTileEntityFurnace();
}
```

`getTileEntityFurnace()` 已公开，不需要 AW 暴露 `furnace` 字段。

## 8. 构建与 metadata 改动清单

### `gradle.properties`

当前 `gradle.properties:12-13`：

```properties
maven_group=com.example
archives_base_name=modid
```

应改为：

```properties
maven_group=com.github.postyizhan
archives_base_name=polymorph
```

### `build.gradle`

当前 `build.gradle:57,62`：

```groovy
accessWidenerPath = file("src/main/resources/modid.accesswidener")

mods {
    "modid" {
```

应改为：

```groovy
accessWidenerPath =
        file("src/main/resources/polymorph.accesswidener")

mods {
    "polymorph" {
        sourceSet sourceSets.main
    }
}
```

保留：

```groovy
implementation "com.github.MinecraftIsTooEasy:RustedIronCore:1.5.0"
```

Java 17、FML 3.4.2、RIC 1.5.0 当前可离线解析，无需增加仓库。

### `fml.mod.json`

最小正确结构：

```json
{
  "schemaVersion": 1,
  "id": "polymorph",
  "version": "${version}",
  "name": "Polymorph",
  "description": "Resolves recipe conflicts in MITE.",
  "authors": [
    "postyizhan"
  ],
  "environment": "*",
  "entrypoints": {
    "main": [
      "com.github.postyizhan.polymorph.Polymorph"
    ]
  },
  "mixins": [
    "polymorph.mixins.json"
  ],
  "depends": {
    "fishmodloader": ">=3.4.0",
    "minecraft": "1.6.4-mite",
    "java": ">=17",
    "rusted_iron_core": "1.5.0"
  },
  "accessWidener": "polymorph.accesswidener"
}
```

不要保留模板中的 `another-mod` suggests、示例主页、`com.example` entrypoint、`assets/modid/icon.png`。

只有实际实现 Glacier registry entrypoint 时才保留 `"registry"`。Polymorph 当前网络、配置、事件注册可以在 main entrypoint 完成。

### `polymorph.mixins.json`

最小正确结构：

```json
{
  "required": true,
  "package": "com.github.postyizhan.polymorph.mixin",
  "compatibilityLevel": "JAVA_17",
  "target": "DEFAULT",
  "minVersion": "0.8.3",
  "mixins": [
  ],
  "injectors": {
    "defaultRequire": 1
  }
}
```

Mixin 类名相对 `package` 填写，例如：

```json
"mixins": [
  "GuiCraftingMixin",
  "GuiFurnaceMixin"
]
```

若类通过普通 `@Mixin` 同时加载于服务端，客户端专属目标可能导致 dedicated server 类加载失败。当前 FML/RIC 示例普遍使用单一 `mixins` 数组；最终需要 dedicated server 实测确认侧别隔离。

### `polymorph.accesswidener`

当前实际需求可使用空规则文件：

```text
accessWidener v2 named
```

原因：

- `CraftingManager.getRecipeList()` 为 public。
- `ContainerFurnace.getTileEntityFurnace()` 为 public。
- `Container.inventorySlots` 为 public。
- `Container.windowId` 为 public。
- `ServerPlayer.sendPacket(Packet)` 为 public。
- Mixin shadow/accessor 通常不要求 AW。

若后续确需暴露扁平类成员，正确格式示例：

```text
accessWidener v2 named
accessible field net/minecraft/ContainerFurnace furnace Lnet/minecraft/TileEntityFurnace;
accessible field net/minecraft/TileEntityFurnace furnaceItemStacks [Lnet/minecraft/ItemStack;
```

重点：扁平 internal name 是 `net/minecraft/ContainerFurnace`，不是 `net/minecraft/inventory/ContainerFurnace`。

### 文件和包重命名清单

```text
src/main/resources/modid.mixins.json
  -> src/main/resources/polymorph.mixins.json

src/main/resources/modid.accesswidener
  -> src/main/resources/polymorph.accesswidener

src/main/java/com/example/**
  -> src/main/java/com/github/postyizhan/polymorph/**

assets/modid/**
  -> assets/polymorph/**
```

同步修改：

```text
ExampleMod.MOD_ID -> "polymorph"
Java package -> com.github.postyizhan.polymorph...
fml.mod.json entrypoint
Mixin config package
build.gradle loom.mods key
build.gradle accessWidenerPath
```

## 9. 编译连通性

执行：

```text
cd /d/code/polymorph_MITE
./gradlew compileJava --console=plain --offline
```

结果：

```text
> Configure project :
FML Loom: 0.1
fabric-installer.json not found in dependencies!

> Task :compileJava

BUILD SUCCESSFUL in 7s
1 actionable task: 1 executed
```

结论：当前模板源码、FML 3.4.2、RIC 1.5.0、Minecraft/MITE 映射依赖均可在离线模式编译。

`fabric-installer.json not found in dependencies!` 是配置期提示，不影响 `compileJava` 成功。

## Review Findings

- **blocker：** `FishModLoader/build/tmp/mite-named.jar` 是分层 named namespace；项目实际编译 jar 是 `/tmp/mitejar.txt` 指向的扁平 namespace。实现必须以实际编译 jar 为准。
- **high：** RIC 1.5.0 没有内部 C2S 实例，`registerServerReaders()` 为空。不能声称存在 RIC 自用双向示例。
- **high：** `ModResourceManager.getJsonNamespaces()` 错误返回 `namespaces`。只调用 `ableToJsonLang()` 不会加载 JSON 翻译。
- **high：** `PacketByteBuf.write(byte[],int,int)` 忽略 offset/length。
- **medium：** RIC 自定义包接收在 `handleCustomPayload` 注入点直接执行 `Packet.apply`，没有主线程调度。涉及 GUI/容器状态时应在客户端或服务端 tick 消费待处理队列。
- **medium：** C2S 选择包必须验证玩家当前 `openContainer`、window ID、配方索引、列表长度和 ItemStack 数量，不能信任客户端。
- **medium：** 客户端断开清理与服务端玩家登出是两个不同事件：分别使用 `Handlers.Connection.onClientQuit` 和 `Handlers.PlayerEvent.onPlayerLoggedOut`。
- **medium：** `ITickListener.onServerTick` 的源码环境注解错误标成 CLIENT。
- **low：** 配置版本升级会整体重置为默认值，没有逐字段 migration。
- **low：** 语言缓存没有 `en_US.lang`，但 FML JSON loader 会按当前 locale 请求 `en_US.json`；必须自行提供英文 JSON 回退资源。

## Residual Risks

- 未运行客户端或 dedicated server，Mixin 侧别加载、资源 reload、实际 GUI 注入顺序仍需运行期验证。
- 未发送真实 ItemStack 列表包；null、NBT、quality 的结论来自 RIC 源码与 MITE `Packet` 字节码。
- 未验证超大压缩 NBT 的 payload 上限。应在应用层限制列表长度和总编码字节数。
- 工作树原本已有未跟踪目录 `.pi-subagents/`、`.port/`、`FishModLoader/`、`polymorph_plus-26.1.2/`；本次未修改或清理。