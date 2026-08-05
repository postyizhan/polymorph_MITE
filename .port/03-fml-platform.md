# FishModLoader 3.4.2 平台能力调查

> 目标路径：`D:/code/polymorph_MITE/.port/03-fml-platform.md`  
> 调查只读，未直接创建文件。以下内容为完整交付物。

## 1. 自定义网络包

### 1.1 FML 原生 Packet 注册

**已验证：FML 只封装注册，不封装发送或线程调度。**

`FishModLoader/src/main/java/net/xiaoyu233/fml/reload/event/PacketRegisterEvent.java:12-24`：

```java
@Deprecated(since = "4.0.0")
public void register(boolean clientProcess, boolean serverProcess, Class<?> packetClass) {
    this.registerer.register(IdUtil.getNextPacketID(), clientProcess, serverProcess, packetClass);
}
public void register(int id, boolean clientProcess, boolean serverProcess, Class<?> packetClass) {
    this.registerer.register(id, clientProcess, serverProcess, packetClass);
}
```

`FishModLoader/src/main/java/net/xiaoyu233/fml/reload/transform/network/PacketTrans.java:17-24` 在 `Packet.<clinit>` 返回时发布事件：

```java
@Mixin(Packet.class)
public class PacketTrans {
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void injectRegisterPacket(CallbackInfo callback) {
        MITEEvents.MITE_EVENT_BUS.post(
            new PacketRegisterEvent(PacketTrans::addIdClassMapping));
    }
}
```

方向语义由实际 MITE JAR 验证。`javap -p -c ... net.minecraft.network.packet.Packet`：

```text
static void addIdClassMapping(int, boolean, boolean, java.lang.Class);
...
98: iload_1
102: getstatic clientPacketIdList
...
115: iload_2
119: getstatic serverPacketIdList
```

因此：

- `clientProcess=true`：客户端允许接收/处理该 ID，即服务端→客户端。
- `serverProcess=true`：服务端允许接收/处理该 ID，即客户端→服务端。
- 双向包传 `true, true`。

### 1.2 Packet ID 分配

`FishModLoader/src/main/java/net/xiaoyu233/fml/reload/utils/IdUtil.java:15,48-51`：

```java
private static int nextPacketID = 134;

@Deprecated(since = "4.0.0")
public static int getNextPacketID() {
    return nextPacketID++;
}
```

**高风险：自动 ID 由事件订阅调用顺序决定。** 客户端和服务端 mod 集合或订阅顺序不同时会错位。3.4.2 已把自动注册标为废弃。应使用固定显式 ID，并在兼容表中统一维护。

实际原版/MITE 已占用的高 ID 包括 200-209、250、252-255。`Packet.addIdClassMapping` 遇到重复 ID 或重复 class 会抛 `IllegalArgumentException`。建议在 134-199 中固定选择并核查全部依赖，例如 Polymorph 暂定 `180`，不能动态领取。

### 1.3 FML 原生 Packet 最小例子

以下按模板源码所使用的扁平映射 import 写法；底层 named JAR 对应类分别为 `net.minecraft.network.packet.Packet`、`NetHandler`、`net.minecraft.network.NetServerHandler` 等。

```java
public final class ModPackets {
    public static final int SELECT_RECIPE_ID = 180;

    public static void register() {
        MITEEvents.MITE_EVENT_BUS.register(new ModPackets());
    }

    @Subscribe
    public void registerPackets(PacketRegisterEvent event) {
        event.register(SELECT_RECIPE_ID, true, true, SelectRecipePacket.class);
    }

    public static void sendToClient(ServerPlayer player, int recipe) {
        player.sendPacket(new SelectRecipePacket(recipe));
    }

    public static void sendToServer(int recipe) {
        Minecraft.getMinecraft().getNetHandler()
            .addToSendQueue(new SelectRecipePacket(recipe));
    }
}

public final class SelectRecipePacket extends Packet {
    private int recipe;

    public SelectRecipePacket() {}
    public SelectRecipePacket(int recipe) { this.recipe = recipe; }

    @Override
    public void readPacketData(DataInput in) throws IOException {
        recipe = in.readInt();
    }

    @Override
    public void writePacketData(DataOutput out) throws IOException {
        out.writeInt(recipe);
    }

    @Override
    public void processPacket(NetHandler handler) {
        if (handler instanceof NetServerHandler server) {
            ServerPlayer sender = server.playerEntity;
            // 校验 sender 当前容器、配方索引和权限后再修改服务端状态。
        } else if (handler instanceof NetClientHandler) {
            // 客户端只更新显示状态；不要在这里信任客户端输入。
        }
    }

    @Override public int getPacketSize() { return 4; }
}
```

发送 API 的 MITE JAR 证据：

```text
net.minecraft.entity.player.EntityPlayerMP:
  public void sendPacket(net.minecraft.network.packet.Packet);

net.minecraft.client.multiplayer.NetClientHandler:
  public void addToSendQueue(net.minecraft.network.packet.Packet);

net.minecraft.network.INetworkManager:
  public abstract void addToSendQueue(net.minecraft.network.packet.Packet);
```

**风险：** `processPacket` 在网络处理上下文执行。FML 3.4.2 没有主线程调度器。涉及 GUI/世界/容器状态时需由 Mixin 或待处理队列切回对应 tick；直接改世界状态存在竞态。

### 1.4 Packet250CustomPayload 与 RustedIronCore 方案

MITE JAR 已验证原生自定义频道存在：

```text
public class net.minecraft.network.packet.Packet250CustomPayload
    extends net.minecraft.network.packet.Packet {
  public java.lang.String channel;
  public int length;
  public byte[] data;
  public Packet250CustomPayload(java.lang.String, byte[]);
}
```

两端 handler 也均存在：

```text
NetServerHandler.handleCustomPayload(Packet250CustomPayload)
NetClientHandler.handleCustomPayload(Packet250CustomPayload)
```

直接使用原生包时，发送仍用上述 `sendPacket/addToSendQueue`；接收需 Mixin 注入两个 `handleCustomPayload`，按 `payload.channel` 分派。频道名建议 `polymorph:select`，并对长度、索引和玩家当前容器做严格校验。

**更推荐项目已有的 RustedIronCore 1.5.0 封装。** `build.gradle:47` 正式依赖 1.5.0。其 `javap`：

```text
Network:
  sendToClient(ServerPlayer, Packet)
  sendToAllPlayers(Packet)
  sendToServer(Packet)

PacketReader:
  registerServerPacketReader(ResourceLocation, PacketSupplier)
  registerClientPacketReader(ResourceLocation, PacketSupplier)

Packet:
  void write(PacketByteBuf)
  void apply(EntityPlayer)
  ResourceLocation getChannel()
  default Packet250CustomPayload toVanilla()
```

可直接照写：

```java
public record SelectRecipePacket(int recipe) implements Packet {
    static final ResourceLocation ID =
        new ResourceLocation("polymorph", "select_recipe");

    public SelectRecipePacket(PacketByteBuf buf) {
        this(buf.readInt());
    }

    @Override public void write(PacketByteBuf buf) { buf.writeInt(recipe); }

    @Override public void apply(EntityPlayer player) {
        if (player instanceof ServerPlayer serverPlayer) {
            // C2S：校验并更新服务端容器。
        } else {
            // S2C：更新客户端覆盖层状态。
        }
    }

    @Override public ResourceLocation getChannel() { return ID; }
}

// 初始化：
PacketReader.registerServerPacketReader(
    SelectRecipePacket.ID, SelectRecipePacket::new);
PacketReader.registerClientPacketReader(
    SelectRecipePacket.ID, SelectRecipePacket::new);

// 发送：
Network.sendToServer(new SelectRecipePacket(index));
Network.sendToClient(player, new SelectRecipePacket(index));
```

`RustedIronCore-1.5.0-sources.jar` 中：

- `network/Packet.java:17-23` 将消息编码成 `Packet250CustomPayload`。
- `mixin/network/NetClientHandlerMixin.java:31-39` 查 `clientReaders` 后以客户端玩家调用 `apply`。
- `mixin/network/NetServerHandlerMixin.java:24-33` 查 `serverReaders` 后以发送玩家调用 `apply`。
- `network/PacketReader.java:13-19` 以 `ResourceLocation.toString()` 为频道键。

**严重：RIC 同样没有主线程调度或方向安全检查。** 同一 `apply(EntityPlayer)` 同时承担两端逻辑，必须自行按玩家类型/环境隔离。

## 2. FML 事件系统

### 2.1 EventBus 用法

`FishModLoader/src/main/java/net/xiaoyu233/fml/reload/event/MITEEvents.java:7-15`：

```java
public static final EventBus MITE_EVENT_BUS = new EventBus(handler);
```

使用 Guava EventBus：

```java
public final class Events {
    public static void register() {
        MITEEvents.MITE_EVENT_BUS.register(new Events());
    }

    @Subscribe
    public void onLogin(PlayerLoggedInEvent event) {
        ServerPlayer player = event.player();
    }
}
```

异常 handler 只打印异常，不阻止后续加载，见 `MITEEvents.java:7-10`。模板在 `ExampleEvent.java:15-23` 给出相同模式。

### 2.2 `reload/event/` 全部事件

- `AchievementRegistryEvent`：空标记事件。构造 crafting manager 时、MITE 配方注册前触发。
- `BlockRegistryEvent`：设置 block namespace、纹理和未本地化名；签名见 `BlockRegistryEvent.java:7-21`。
- `CommandRegisterEvent`：`CommandRegisterEvent(Consumer<ICommand>)`；`register(ICommand)`，见 `CommandRegisterEvent.java:7-16`。
- `EnchantmentRegistryEvent`：收集单个或多个 `Enchantment`，见 `EnchantmentRegistryEvent.java:9-20`。
- `EntityRegisterEvent`：`register(Class<? extends Entity>, String namespace, String name, int id[, egg colors])`，见 `EntityRegisterEvent.java:9-27`。
- `EntityRendererRegistryEvent`：`register(Class<? extends Entity>, Render)`，客户端构造 `RenderManager` 时触发。
- `HandleChatCommandEvent`：命令、sender、player、world及 `executeSuccess`，见 `HandleChatCommandEvent.java:7-43`。
- `ItemRegistryEvent`：item/item-block/anvil namespace、纹理、名称、creative tab 注册辅助，见 `ItemRegistryEvent.java:7-109`。
- `LanguageResourceReloadEvent`：`record LanguageResourceReloadEvent(Map translation, String languageKey)`，见该文件 `:5`。
- `PacketRegisterEvent`：完整签名见 1.1；`Packet.<clinit>` 完成后触发。
- `PlayerLoggedInEvent`：`record PlayerLoggedInEvent(ServerPlayer player)`，见该文件 `:5`。
- `RecipeModifyEvent`：`addModifier(RecipeModifier)`；以输出 item、count、subtype 为键，见 `RecipeModifyEvent.java:11-45`。
- `RecipeRegistryEvent`：见下。
- `SmeltRecipeRegistryEvent`：空类；**没有查到任何 post 触发点**。
- `SoundsRegisterEvent`：注册 sound/stream/music，见 `SoundsRegisterEvent.java:6-48`。
- `TileEntityRegisterEvent`：`register(Class<E extends TileEntity>, String id)`，见 `TileEntityRegisterEvent.java:5-18`。
- `TileEntityRendererRegisterEvent`：`register(Class<? extends TileEntity>, TileEntitySpecialRenderer)`，见该文件 `:8-17`。

### 2.3 重点事件签名和时机

`RecipeRegistryEvent.java:9-33`：

```java
registerShapedRecipe(ItemStack out, boolean include, Object... input)
registerShapelessRecipe(ItemStack out, boolean include, Object... input)
List<RecipesArgs> getShapedRecipes()
List<RecipesArgs> getShapelessRecipe()
```

`ItemBlockRecipeRegistryMixin.java:23-45` 重定向 `RecipesMITE.addCraftingRecipes`：先发布 item/block/achievement/recipe 事件，再调用 MITE 原配方注册，最后加入事件收集的配方。

`RecipeModifyEvent.java:13-19`：

```java
void addModifier(RecipeModifier modifier)
Map<ItemInfo, RecipeModifier> getModifiers()
```

`ItemBlockRecipeRegistryMixin.java:48-72` 在最终 `Collections.sort` 前触发并替换/删除匹配输出的配方。

**严重缺陷：** `ItemBlockRecipeRegistryMixin.java:52-57` 在增强 for 遍历 `list` 时调用 `list.remove(iRecipe)`，通常会导致 `ConcurrentModificationException`。移植不应依赖该事件批量替换配方。

`SmeltRecipeRegistryEvent.java:3-5`：

```java
public class SmeltRecipeRegistryEvent {}
```

全源码未找到 `post(new SmeltRecipeRegistryEvent(...))`。**已验证不可用。** 应使用 RustedIronCore `Handlers.Smelting` 或直接 Mixin furnace recipe registry。

`CommandRegisterEvent` 在 `ServerCommandManagerMixin.java:14-17` 的构造器返回后触发：

```java
MITEEvents.MITE_EVENT_BUS.post(
    new CommandRegisterEvent(this::registerCommand));
```

`PlayerLoggedInEvent` 在 `DedicatedServerMixin.java:14-17` 和 `MinecraftServerTrans.java:27-30` 的 `playerLoggedIn` HEAD 发布。**风险：** 两处 hook 可能造成同一次登录重复发布；订阅者应幂等。

## 3. RustedIronCore 能力

缓存位置：

```text
~/.gradle/caches/modules-2/files-2.1/com.github.MinecraftIsTooEasy/
  RustedIronCore/1.5.0/.../RustedIronCore-1.5.0.jar
  RustedIronCore/1.5.0/.../RustedIronCore-1.5.0-sources.jar
  RustedIronCore/1.5.6/.../RustedIronCore-1.5.6.jar
```

项目实际依赖是 `build.gradle:47` 的 **1.5.0**，不能把 1.5.6 新 API 当作当前可用能力。

`javap Handlers` 验证 1.5.0 提供：

```text
BeaconUpdate, BiomeDecoration, BiomeGenerate, Enchanting,
EntityMobMixin, FurnaceUpdate, GravelDrop, PlayerEvent,
ArrowRegister, PropertiesRegistry, Smelting, SpawnCondition,
Crafting, Trading, Combat, Tick, LootTable, PlayerAttribute,
EntityTracker, TimedTask, PotionRegistry, Achievement, Barbecue,
Initialization, WorldLoad, ChunkLoad, Connection, Keybinding,
ArmorModel, WorldInfo, Structure, TileEntityData, OreGeneration,
StructureNBT, Tooltip, Dimension, Command, MapGen, EntityEvent
```

主要平台能力：配方/熔炼、tick、玩家连接、实体追踪、按键、tooltip、模型、维度、命令、战利品、世界生成及 `Packet250CustomPayload` 网络封装。

GUI：

- 1.5.0 有 `api/gui/GuiTips`、`GuiTipsWindow`，属于特定提示 UI，不是通用 overlay API。
- 1.5.0 `GuiUtil` 只有窗口标题 getter/setter。
- 1.5.6 新增 `Handlers.Screen`。`javap` 显示 `onInit/onClose/onUpdate/onDraw/onDrawBackground/onButtonAction/onMouse.../onKey...`。
- **当前 1.5.0 未验证存在 `Handlers.Screen`。** Polymorph GUI 覆盖层应使用自己的 `GuiContainer`/`GuiIngame` Mixin，或明确升级并重新验证 RIC 1.5.6 兼容性。
- RIC 没有公共客户端配置框架；只有 `internal/config`。

## 4. Mixin

FML 内嵌版本证据：

`FishModLoader/src/main/java/org/spongepowered/asm/launch/MixinBootstrap.java:63-69`：

```java
public static final String VERSION = "0.8.7";
```

模板 `src/main/resources/modid.mixins.json:2-14` 使用：

```json
{
  "required": true,
  "package": "com.example.mixin",
  "compatibilityLevel": "JAVA_17",
  "target": "DEFAULT",
  "injectors": { "defaultRequire": 1 }
}
```

FML 支持标准 Mixin 0.8.7 注入器、accessor/invoker、redirect、overwrite、local capture、config plugin 等。模板/构建均以 Java 17 为实际基线，见 `build.gradle:90-102`。

MixinExtras：

- `Launch.java:64-73` 在启动期调用 `MixinExtrasBootstrap.init()`。
- `MixinExtrasVersion.java:3-16` 的最新版为 **0.3.5**。
- `MixinExtrasServiceImpl.java:35-40` 注册 `ModifyExpressionValue`、`ModifyReceiver`、`ModifyReturnValue`、`WrapOperation`、`WrapWithCondition`。
- FML 自己在 `DefaultResourcePackMixin.java:47-64` 使用 `@WrapOperation`。
- FML 自己在 `EntityItemMixin.java:14-20` 使用 `@ModifyExpressionValue`。

结论：**`@WrapOperation` 与 `@ModifyExpressionValue` 已验证可用。**

## 5. AccessWidener

模板头：`src/main/resources/modid.accesswidener:1`：

```text
accessWidener v2 named
```

FML 强制以 named 读取，`FishModLoader.java:337-350`：

```java
AccessWidenerReader accessWidenerReader = new AccessWidenerReader(accessWidener);
accessWidenerReader.read(reader, "named");
```

因此命名空间必须是 **named**，不是 intermediary。类名使用 JVM internal name `/`，descriptor 同样使用 named 类名。

语法：

```text
accessWidener v2 named
accessible class net/minecraft/client/gui/inventory/GuiContainer
extendable class net/minecraft/client/gui/inventory/GuiContainer
accessible method owner/InternalName methodName (I)V
extendable method owner/InternalName methodName (Args)Return
accessible field owner/InternalName fieldName Ljava/lang/Object;
mutable field owner/InternalName fieldName Ljava/lang/Object;
```

v2 还接受 `transitive-accessible`、`transitive-extendable`、`transitive-mutable`。解析证据位于 access-widener 2.1.0 `AccessWidenerReader.java:109-139,182-227,250-266`。

作用：

- `accessible`：放宽 class/method/field 可见性。
- `extendable`：class 去 final 并公开；method 去 final 并至少 protected。
- `mutable`：field 去 final。
- field/method 条目必须包含完整 JVM descriptor。

## 6. 资源与本地化

`ModResourceManager.addResourcePackDomain` 将 namespace 加入资源域集合，见 `ModResourceManager.java:9-16`。`DefaultResourcePackMixin.java:101-114` 使默认资源包的 `getResourceDomains()` 返回该集合，并从：

```text
/assets/<namespace>/<resourcePath>
```

加载 classpath 资源。因此 mod 初始化时必须调用：

```java
ModResourceManager.addResourcePackDomain("polymorph");
```

1.6.4 原生语言格式是 `.lang`。FML 还额外支持 JSON：

- 原生路径：`assets/<modid>/lang/en_US.lang`、`zh_CN.lang`。
- FML JSON 路径：`assets/<modid>/lang/en_US.json`。
- `LanguageLoaderTrans.java:55-103` 读取 JSON object 的字符串键值。
- `LanguageResourceReloadEvent(Map translation, String languageKey)` 在每个语言文件名计算后发布，见 `LanguageLoaderTrans.java:38-42`。

程序化注册：

```java
@Subscribe
public void onLanguage(LanguageResourceReloadEvent event) {
    if ("zh_CN".equals(event.languageKey())) {
        event.translation().put("polymorph.select", "选择配方");
    } else if ("en_US".equals(event.languageKey())) {
        event.translation().put("polymorph.select", "Select recipe");
    }
}
```

或在初始化期：

```java
Translations.getLanguageMapFor("zh_CN")
    .put("polymorph.select", "选择配方");
Translations.getLanguageMapFor("en_US")
    .put("polymorph.select", "Select recipe");
```

`Translations.java:7-24` 保存这些表；`LanguageLoaderTrans.java:40-42` 在事件之后合并 `Translations`。

**高风险缺陷：** `ModResourceManager.java:30-32`：

```java
public static Set<String> getJsonNamespaces() {
    return namespaces; // 应为 jsonNamespaces
}
```

所以 `ableToJsonLang()` 写入的集合没有被读取。只要同时调用 `addResourcePackDomain(modid)`，JSON loader 仍会遍历该 namespace。最稳妥方案仍是 `.lang` 或事件直接填 map。

## 7. 客户端配置

FML 配置设施：

- `Codec.java:10-94`：Boolean、Double、Float、File、Integer、String JSON codec。
- `ConfigEntry.java:11-121`：默认值、注释、`FieldReference<T>` 双向绑定。
- `RangedConfigEntry.java:11-77`：Comparable 范围限制与 clamp。
- `ConfigCategory.java:11-101`：嵌套分类及 `_comment`。
- `ConfigRoot.java:14-100`：JSON 文件、UTF-8、`config_version`、旧版本重建默认配置。
- `ConfigRegistry.java:8-49`：配置路径和 reload callback。
- `ConfigEditor.java:25-35`：Swing `JFrame` 编辑器，不是 Minecraft GUI。
- `FishModLoader.CONFIG_DIR` 是 `config/`，见 `FishModLoader.java:73`。

`ModInitializer` 被 FML 扩展出 `createConfig()`，见 `ModInitializer.java:33-41`：

```java
default Optional<ConfigRegistry> createConfig() {
    return Optional.empty();
}
```

客户端和服务端 main 入口都会自动：

```java
modInitializer.createConfig().ifPresent(registry -> {
    FishModLoader.addConfigRegistry(registry);
    registry.reloadConfig();
});
```

见 `ClientEntrypointMixin.java:16-23`、`ServerEntrypointMixin.java:16-23`。

最小模式：

```java
private static final FieldReference<Boolean> SHOW_BUTTON =
    new FieldReference<>(true);

private static final ConfigRoot CLIENT_CONFIG = ConfigRoot.create(1)
    .addEntry(ConfigCategory.of("client")
        .addEntry(ConfigEntry.of("showRecipeButton", SHOW_BUTTON)
            .withComment("Show Polymorph recipe selector")));

@Override
public Optional<ConfigRegistry> createConfig() {
    return Optional.of(new ConfigRegistry(
        CLIENT_CONFIG, new File("polymorph-client.json")));
}
```

**风险：** FML 不区分 client/server config scope，也不自动同步。纯客户端配置类不得在 dedicated server 加载路径引用客户端 Minecraft 类。需要配置同步时使用网络包另行实现。

## 8. 模板现状与改包名

### 8.1 `fml.mod.json`

`src/main/resources/fml.mod.json:1-38`：

- `schemaVersion`：metadata schema，目前为 1。
- `id`：mod 唯一 ID。
- `version`：由 `processResources` 展开 `${version}`，见 `build.gradle:82-88`。
- `name/description/authors/contact/license/icon`：展示 metadata。
- `environment`：`*` 双端；也可 client/server。
- `entrypoints`：入口 key → 实现类列表。
- `mixins`：Mixin config 文件。
- `depends`：强依赖及版本约束。
- `suggests`：软依赖。
- `accessWidener`：JAR 内 AW 路径。

FML 本体明确调用的 key 只有：

- `preLaunch`：`Launch.java:70-74`。
- `main`、`client`：`ClientEntrypointMixin.java:16-23`。
- `main`、`server`：`ServerEntrypointMixin.java:16-23`。

`registry` **不是 FML 内建调用列表**。它由依赖中合并的 Glacier 提供：`RustedIronCore-1.5.0-sources.jar!/huix/glacier/mixin/stat/StatListMixin.java:14-17`：

```java
@Inject(method = "initStats", at = @At("RETURN"))
private static void injectGameRegistry(CallbackInfo ci) {
    FishModLoader.invokeEntrypoints(
        "registry", IGameRegistry.class, IGameRegistry::onGameRegistry);
}
```

FML metadata 会存储任意 key，见 `FishModLoader.java:149-161`；但只有存在调用方的 key 才执行。

### 8.2 改为 `com.github.postyizhan`

必须同步：

- 移动 `src/main/java/com/example/**` 到 `src/main/java/com/github/postyizhan/**`。
- 修改四个 Java 文件的 `package`。
- 修改 `ExampleMod.java:3`、`ExampleEvent.java:3`、`ExampleRegistryInit.java:3` 的 imports。
- `fml.mod.json:19,22` 两个入口类名。
- `modid.mixins.json:3` 的 Mixin package。
- `gradle.properties:12`：`maven_group=com.github.postyizhan`。
- 若同时把 mod ID 改为 `polymorph`：同步 `fml.mod.json:3,15,26,37`、`ExampleMod.java:12`、`build.gradle:57,62`、资源目录 `assets/modid`、`modid.mixins.json`、`modid.accesswidener`、`archives_base_name`。
- `build.gradle:57` 的 `accessWidenerPath` 必须与 metadata `accessWidener` 和真实文件名一致。
- Mixin 类列表仍写相对 `package` 的类名，无需写完整包名。

## Review Findings

- **blocker：** `SmeltRecipeRegistryEvent.java:3-5` 是空类且无触发点，不能作为熔炼注册底座。
- **high：** `ModResourceManager.java:30-32` 返回错误集合，`ableToJsonLang()` 单独调用无效。
- **high：** `ItemBlockRecipeRegistryMixin.java:52-57` 遍历时删除元素，配方修改可能抛 `ConcurrentModificationException`。
- **high：** 自动 Packet ID 从 134 顺序递增，客户端/服务端加载顺序差异会造成协议错位。
- **medium：** FML/RIC 网络回调没有主线程调度。
- **medium：** FML `PlayerLoggedInEvent` 有两个 HEAD 注入点，订阅逻辑应幂等。
- **medium：** 当前 RIC 1.5.0 没有 1.5.6 的通用 `Handlers.Screen`；GUI 覆盖层仍需自有 Mixin。
- **medium：** `registry` 是 RIC/Glacier 提供的入口，不是裸 FML 能力。

## Residual Risks

- 未执行 Gradle 构建，遵守只读约束；示例尚未由项目编译器验证。
- `mite-named.jar` 使用分层 named 包，而模板编译源码展示扁平映射 import；落地时应以 Loom 实际源码映射修正 imports。
- 未验证 RIC 1.5.6 与当前 FML 3.4.2、模板依赖图兼容，不能仅为 `Handlers.Screen` 直接升级。
- Packet 固定 ID `180` 仍需与最终整合包所有 mod 的注册表交叉检查。
- GUI overlay 的具体注入点需针对 MITE `GuiContainer`/HUD 实际 `javap` 和字节码另行确认。