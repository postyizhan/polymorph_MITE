# MITE 1.6.4 合成与熔炼真实 API 调研

> 目标文件：`D:/code/polymorph_MITE/.port/02-mite-crafting-api.md`  
> Ground truth：`D:/code/polymorph_MITE/FishModLoader/build/tmp/mite-named.jar`  
> 证据位置以 class 路径和 `javap -c` 字节码偏移表示。  
> 约束：本次侦查为只读，未实际写入目标文件；以下内容即完整交付物。

## 1. CraftingManager

### 1.1 完整签名

证据：`FishModLoader/build/tmp/mite-named.jar!/net/minecraft/item/crafting/CraftingManager.class`

```text
public class net.minecraft.item.crafting.CraftingManager {
  private static final net.minecraft.item.crafting.CraftingManager instance;
  private java.util.List recipes;
  public static final net.minecraft.item.crafting.CraftingManager getInstance();
  private net.minecraft.item.crafting.CraftingManager();
  private void checkRecipe(net.minecraft.item.Item, int);
  net.minecraft.item.crafting.ShapedRecipes addRecipe(net.minecraft.item.ItemStack, java.lang.Object...);
  net.minecraft.item.crafting.ShapedRecipes addRecipe(net.minecraft.item.ItemStack, boolean, java.lang.Object...);
  net.minecraft.item.crafting.ShapelessRecipes addShapelessRecipe(net.minecraft.item.ItemStack, java.lang.Object...);
  net.minecraft.item.crafting.ShapelessRecipes addShapelessRecipe(net.minecraft.item.ItemStack, boolean, java.lang.Object...);
  public static int getResultingDurabilityFromCombiningItems(net.minecraft.item.ItemStack, net.minecraft.item.ItemStack);
  public net.minecraft.item.crafting.CraftingResult findMatchingRecipe(
      net.minecraft.inventory.InventoryCrafting,
      net.minecraft.world.World,
      net.minecraft.entity.player.EntityPlayer);
  public java.util.List getRecipeList();
  private int getDefaultSkillsetForItem(net.minecraft.item.Item);
  public void addRecipes(java.lang.Object[][], int);
  public void addShapelessRecipes(java.lang.Object[][], int, boolean);
  public void addShapelessRecipes(java.lang.Object[][], int, boolean, boolean);
  static {};
}
```

描述符：

```text
recipes: Ljava/util/List;
findMatchingRecipe:
(Lnet/minecraft/inventory/InventoryCrafting;Lnet/minecraft/world/World;
 Lnet/minecraft/entity/player/EntityPlayer;)Lnet/minecraft/item/crafting/CraftingResult;
getRecipeList: ()Ljava/util/List;
```

`recipes` 在构造器中确定为 `ArrayList`：

```text
4:  aload_0
5:  new java/util/ArrayList
8:  dup
9:  invokespecial java/util/ArrayList."<init>":()V
12: putfield recipes:Ljava/util/List;
```

`getRecipeList()` 直接暴露内部列表：

```text
0: aload_0
1: getfield recipes:Ljava/util/List;
4: areturn
```

### 1.2 排序规则

构造器注册完所有内置配方后执行一次排序：

```text
6886: aload_0
6887: getfield recipes:Ljava/util/List;
6890: new net/minecraft/item/crafting/RecipeSorter
6898: invokestatic java/util/Collections.sort:(Ljava/util/List;Ljava/util/Comparator;)V
```

`RecipeSorter.compareRecipes`：

```text
0:  aload_1
1:  instanceof ShapelessRecipes
7:  aload_2
8:  instanceof ShapedRecipes
14: iconst_1
15: ireturn

16: aload_2
17: instanceof ShapelessRecipes
23: aload_1
24: instanceof ShapedRecipes
30: iconst_m1
31: ireturn

32: aload_2
33: invokeinterface IRecipe.getRecipeSize:()I
38: aload_1
39: invokeinterface IRecipe.getRecipeSize:()I
44: if_icmpge 49
47: iconst_m1
48: ireturn
...
66: iconst_0
67: ireturn
```

已验证排序含义：

- `ShapedRecipes` 排在 `ShapelessRecipes` 前。
- 同一类别按 `getRecipeSize()` 降序排列，大配方优先。
- 比较结果为 `0` 时，Java 对象排序的稳定性会保留原注册次序。
- 构造完成后 mod 再直接向 `getRecipeList()` 添加配方，不会自动重新排序。

### 1.3 findMatchingRecipe 完整逻辑

#### 特殊路径一：两个同类可修复物品合并耐久

先统计矩阵内非空栈。若恰好两个，且：

- `itemID` 相同；
- 两栈 `stackSize == 1`；
- `Item.isRepairable()`；
- 两件均受损；
- 品质相同；
- 均未附魔；
- 染色情况和颜色相同；

则构造新 `ItemStack`，调用 `getResultingDurabilityFromCombiningItems`，返回 `CraftingResult`。其 `recipe == null`，并设置经验豁免、品质覆盖和 `isRepair`。

关键原文：

```text
81:  iload 4
83:  iconst_2
84:  if_icmpne 386
87:  aload 5
89:  getfield ItemStack.itemID:I
92:  aload 6
94:  getfield ItemStack.itemID:I
97:  if_icmpne 386
...
118: getstatic Item.itemsList:[Lnet/minecraft/item/Item;
127: invokevirtual Item.isRepairable:()Z
130: ifeq 386
...
342: new CraftingResult
348: fload 8
350: fconst_2
351: fdiv
360: aconst_null
361: invokespecial CraftingResult."<init>":
     (LItemStack;F[ILnet/minecraft/item/crafting/IRecipe;)V
364: invokevirtual CraftingResult.setExperienceCostExempt
367: ... setQualityOverride
377: ... setRepair
383: aload 10
385: areturn
```

注意：若进入“两件相同可修复物品”分支但品质、附魔或染色条件不满足，会直接 `return null`，不会继续检查普通配方表：

```text
149: aconst_null
150: areturn
...
164: aconst_null
165: areturn
...
182: aconst_null
183: areturn
```

#### 特殊路径二：丝线/筋腱修理皮甲

两个输入中一个是 `Item.sinew` 或 `Item.silk`，另一个是受损皮甲时，也直接生成 `CraftingResult`，`recipe == null`。修理材料的实际消耗量写入 `CraftingResult.consumption`。

```text
386: iload 4
388: iconst_2
389: if_icmpne 772
...
520: ... identify sinew/silk and leather armor
...
721: new CraftingResult
741: aconst_null
742: invokespecial CraftingResult."<init>":(..., IRecipe)V
745: invokevirtual setExperienceCostExempt
756: iload 12
758: invokevirtual CraftingResult.setConsumption:(I)LCraftingResult;
763: ... setRepair
769: aload 16
771: areturn
```

#### 普通配方路径

关键循环原文：

```text
772: aload_1
773: invokevirtual InventoryCrafting.getEventHandler:()LContainer;
776: astore 8
778: iconst_0
779: istore 7
781: iload 7
783: aload_0
784: getfield recipes:Ljava/util/List;
787: invokeinterface java/util/List.size:()I
792: if_icmpge 896

795: aload_0
796: getfield recipes:Ljava/util/List;
799: iload 7
801: invokeinterface java/util/List.get:(I)Ljava/lang/Object;
806: checkcast IRecipe
809: astore 9

811: aload 9
813: aload_1
814: aload_2
815: invokeinterface IRecipe.matches:(LInventoryCrafting;LWorld;)Z
820: ifeq 890
```

匹配后先过滤容器禁用配方：

```text
823: aload 8
825: instanceof MITEContainerCrafting
831: aload 8
833: checkcast MITEContainerCrafting
836: aload 9
838: invokevirtual MITEContainerCrafting.isRecipeForbidden:(LIRecipe;)Z
841: ifeq 847
844: goto 890
```

然后生成结果并立即返回：

```text
847: aload 9
849: aload_1
850: invokeinterface IRecipe.getCraftingResult:(LInventoryCrafting;)LCraftingResult;
855: astore 10
857: aload 10
859: ifnonnull 864
862: aconst_null
863: areturn
...
887: aload 10
889: areturn
890: iinc 7, 1
893: goto 781
896: aconst_null
897: areturn
```

**结论：遇到多个匹配时，原版只取 `recipes` 中第一个匹配且未被 `isRecipeForbidden` 排除的配方。不会收集后续候选。**

另一个重要语义：第一个匹配配方若 `getCraftingResult()` 返回 `null`，或其结果被 `isCraftingResultForbidden()` 排除，会直接返回 `null`，而不是继续尝试后续冲突配方。

## 2. 配方类型完整签名

证据均来自 `FishModLoader/build/tmp/mite-named.jar!/net/minecraft/item/crafting/`。

### IRecipe

```text
public interface net.minecraft.item.crafting.IRecipe {
  public abstract boolean matches(InventoryCrafting, World);
  public abstract CraftingResult getCraftingResult(InventoryCrafting);
  public abstract int getRecipeSize();
  public abstract ItemStack getRecipeOutput();
  public abstract ItemStack[] getComponents();
  public abstract IRecipe setDifficulty(float);
  public abstract IRecipe scaleDifficulty(float);
  public abstract float getUnmodifiedDifficulty();
  public abstract void setIncludeInLowestCraftingDifficultyDetermination();
  public abstract boolean getIncludeInLowestCraftingDifficultyDetermination();
  public abstract void setSkillsets(int[]);
  public abstract void setSkillset(int);
  public abstract int[] getSkillsets();
  public abstract void setMaterialToCheckToolBenchHardnessAgainst(Material);
  public abstract Material getMaterialToCheckToolBenchHardnessAgainst();
}
```

### ShapedRecipes

```text
public class net.minecraft.item.crafting.ShapedRecipes implements IRecipe {
  private int recipeWidth;
  private int recipeHeight;
  private ItemStack[] recipeItems;
  private ItemStack recipeOutput;
  public final int recipeOutputItemID;
  private boolean field_92101_f;
  protected float difficulty;
  private boolean include_in_lowest_crafting_difficulty_determination;
  private int[] skillsets;
  private Material material_to_check_tool_bench_hardness_against;
  private static boolean prevent_adding_of_next_recipe;
  private static boolean skip_next_string_or_sinews_that_can_be_anywhere_check;
  public ShapedRecipes(int, int, ItemStack[], ItemStack, boolean);
  public ItemStack getRecipeOutput();
  public boolean matches(InventoryCrafting, World);
  private boolean checkMatch(InventoryCrafting, int, int, boolean);
  public CraftingResult getCraftingResult(InventoryCrafting);
  public int getRecipeSize();
  public ShapedRecipes func_92100_c();
  public ItemStack[] getComponents();
  public IRecipe setDifficulty(float);
  public IRecipe scaleDifficulty(float);
  public float getUnmodifiedDifficulty();
  public void setIncludeInLowestCraftingDifficultyDetermination();
  public boolean getIncludeInLowestCraftingDifficultyDetermination();
  public void setSkillsets(int[]);
  public void setSkillset(int);
  public int[] getSkillsets();
  public void setMaterialToCheckToolBenchHardnessAgainst(Material);
  public Material getMaterialToCheckToolBenchHardnessAgainst();
}
```

`matches` 搜索所有可放置偏移，并先尝试镜像，再尝试非镜像：

```text
26: aload_0 ... iconst_1 ... invokespecial checkMatch
35: ifeq 40
38: iconst_1
39: ireturn
40: aload_0 ... iconst_0 ... invokespecial checkMatch
49: ifeq 54
52: iconst_1
53: ireturn
```

### ShapelessRecipes

```text
public class net.minecraft.item.crafting.ShapelessRecipes implements IRecipe {
  private final ItemStack recipeOutput;
  private final java.util.List recipeItems;
  private float difficulty;
  private boolean include_in_lowest_crafting_difficulty_determination;
  private int[] skillsets;
  private boolean propagate_tag_compound;
  private Material material_to_check_tool_bench_hardness_against;
  public ShapelessRecipes(ItemStack, java.util.List, boolean);
  public ItemStack getRecipeOutput();
  public boolean matches(InventoryCrafting, World);
  public CraftingResult getCraftingResult(InventoryCrafting);
  public int getRecipeSize();
  public ShapelessRecipes propagateTagCompound();
  public ShapelessRecipes setDifficulty(int);
  public ItemStack[] getComponents();
  public IRecipe setDifficulty(float);
  public IRecipe scaleDifficulty(float);
  public float getUnmodifiedDifficulty();
  public void setIncludeInLowestCraftingDifficultyDetermination();
  public boolean getIncludeInLowestCraftingDifficultyDetermination();
  public void setSkillsets(int[]);
  public void setSkillset(int);
  public int[] getSkillsets();
  public void setMaterialToCheckToolBenchHardnessAgainst(Material);
  public Material getMaterialToCheckToolBenchHardnessAgainst();
}
```

普通无序匹配复制 `recipeItems`，每个矩阵输入按 `itemID` 和 subtype 找一个组件并删除，最终要求列表为空：

```text
161: new java/util/ArrayList
165: aload_0
166: getfield recipeItems:Ljava/util/List;
169: invokespecial ArrayList."<init>":(Ljava/util/Collection;)V
...
239: aload 9
241: getfield ItemStack.itemID:I
244: aload 12
246: getfield ItemStack.itemID:I
249: if_icmpne 290
...
279: aload 6
281: aload 12
283: invokevirtual ArrayList.remove:(Ljava/lang/Object;)Z
...
312: aload 6
314: invokevirtual ArrayList.isEmpty:()Z
317: ireturn
```

### CraftingResult

```text
public class net.minecraft.item.crafting.CraftingResult {
  public ItemStack item_stack;
  private final float difficulty;
  public boolean is_experience_cost_exempt;
  public EnumQuality quality_override;
  public final int[] applicable_skillsets;
  public final IRecipe recipe;
  public int consumption;
  private boolean is_repair;
  public CraftingResult(ItemStack, float, int[], IRecipe);
  public static boolean haveEquivalentItemStacks(CraftingResult, CraftingResult);
  public float getUnmodifiedDifficulty();
  public float getQualityAdjustedDifficulty(EnumQuality);
  public static float getQualityAdjustedDifficulty(float, EnumQuality);
  public CraftingResult setExperienceCostExempt();
  public CraftingResult setQualityOverride(EnumQuality);
  public CraftingResult setConsumption(int);
  public CraftingResult setRepair();
  public boolean isRepair();
}
```

构造器默认 `consumption = 1`，并保存真实 `IRecipe` 引用：

```text
4:  aload_0
5:  iconst_1
6:  putfield consumption:I
...
20: aload_3
21: putfield applicable_skillsets:[I
24: aload_0
25: aload 4
27: putfield recipe:LIRecipe;
```

### RecipeHelper

```text
public class net.minecraft.item.crafting.RecipeHelper {
  public RecipeHelper();
  public static void addRecipe(IRecipe, boolean);
  public static boolean hasAsComponent(IRecipe, ItemStack);
  public static boolean hasAsComponent(IRecipe, java.lang.Class);
}
```

`addRecipe` 会计算难度、登记 `Item.recipes[]`、标记产物/组件，并设置工具台材料要求：

```text
10: aload_0
11: invokeinterface IRecipe.getComponents:()[LItemStack;
17: aload_0
18: invokeinterface IRecipe.getRecipeOutput:()LItemStack;
...
36: aload 4
38: getfield Item.recipes:[LIRecipe;
...
368: aload_0
369: fload 5
371: invokeinterface IRecipe.setDifficulty:(F)LIRecipe;
...
500: aload_0
501: aload 4
503: invokevirtual Item.getHardestMetalMaterial:()LMaterial;
506: invokeinterface IRecipe.setMaterialToCheckToolBenchHardnessAgainst
```

### RecipeSorter

```text
class net.minecraft.item.crafting.RecipeSorter implements java.util.Comparator {
  final CraftingManager a;
  RecipeSorter(CraftingManager);
  public int compareRecipes(IRecipe, IRecipe);
  public int compare(java.lang.Object, java.lang.Object);
}
```

### RecipesMITE

```text
public class net.minecraft.item.crafting.RecipesMITE {
  private static final Object[][] nugget_based_items;
  private static final Object[][] plank_or_ingot_based_items;
  private static final Object[][] chain_based_items;
  private static final Object[][] arrow_dismantling_based_items;
  private static final Object[][] shard_or_nugget_based_items;
  private static final Object[][] fishing_rod_based_items;
  private static final Object[][] carrot_on_a_stick_dismantling_based_items;
  private static final Object[][] ingot_based_items;
  private static final Object[][] bucket_of_stone_dismantling_based_items;
  public RecipesMITE();
  public static void addCraftingRecipes(CraftingManager);
  public static void addFurnaceRecipes(FurnaceRecipes);
  static {};
}
```

## 3. 配方唯一标识与网络同步

### 3.1 已验证：IRecipe 没有唯一标识

`IRecipe` 完整签名中没有：

- `id`
- `name`
- `ResourceLocation`
- 注册键
- 序列化键

`ShapedRecipes` 的 `recipeOutputItemID` 只是产物 item ID，多个冲突配方可拥有同一值，不能作为配方 ID。

MITE 1.6.4 也没有 1.21 `RecipeHolder.id()`。现代 Polymorph 明确依赖它：

- `polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/server/wrapper/RecipeWrapper.java:29`
- `polymorph_plus-26.1.2/common/src/main/java/com/illusivesoulworks/polymorph/common/network/client/CPacketPlayerRecipeSelection.java:38`

```java
public ResourceLocation getId() {
  return this.recipe.id();
}
```

```java
public record CPacketPlayerRecipeSelection(ResourceLocation recipe)
```

### 3.2 候选方案评估

#### (a) `CraftingManager.getRecipeList()` 全局索引

优点：

- 当前进程内定位直接。
- 网络负载小，一个 `int`。
- 客户端和服务端拥有完全相同的 mod 集、版本、加载顺序时可工作。

风险：

- `getRecipeList()` 返回可变内部 `List`。
- mod 加载顺序、配方插入顺序、客户端专属 mod、服务端专属 mod均可能造成索引漂移。
- 构造器排序只运行一次；mod 后插入行为不统一。
- 加减一个无关配方也会移动后续索引。
- 跨重启通常能复现，但没有 API 契约保证。
- 把索引持久化进存档后，mod 升降级会指向另一个配方，属于高风险数据腐化。

结论：仅适合单次连接内、经过服务端下发完整配方表校验后的临时会话 ID，不适合作为持久 ID。

#### (b) 基于 recipe 内容的确定性哈希

可编码字段：

- 实现类名。
- `getComponents()`：按 shaped 位置保序；shapeless 必须排序规范化。
- 每个组件的 `itemID`、subtype、stackSize、NBT。
- `getRecipeOutput()` 的 `itemID`、subtype、stackSize、NBT。
- `getRecipeSize()`。
- `getUnmodifiedDifficulty()`。
- `getSkillsets()`。
- `getMaterialToCheckToolBenchHardnessAgainst()` 的稳定材料标识。
- 对已知实现，shaped 还应编码宽高和镜像语义；这些字段是 private，需要 accessor/mixin。

优点：

- 与列表顺序无关。
- 多人双方内容一致时天然一致。
- 重进入存档、重排配方后仍能恢复选择。
- 可检测 client/server 配方内容差异。

风险：

- `IRecipe` 只暴露组件数组，不暴露 shaped 宽高；仅靠接口可能把 `1x3` 与 `3x1` 哈希成相同值。
- 自定义 mod recipe 可能有额外匹配状态、world 条件、动态结果，接口字段无法完整表达。
- NBT 规范化、浮点编码、shapeless 排序必须严格一致。
- 内容完全相同的两个不同注册来源会产生相同哈希。
- 哈希碰撞虽概率低，但必须保留碰撞桶并做结构二次比较。

结论：最适合做稳定指纹和存档恢复键，但不能单独保证区分所有自定义 `IRecipe` 实例。

#### (c) 自建 `IRecipe -> id` 注册表

做法：启动配方注册结束后遍历 `getRecipeList()`，为实例建立 `IdentityHashMap<IRecipe, RecipeId>` 和反向表。

优点：

- 运行时准确区分内容完全相同的两个实例。
- 不要求修改第三方 `IRecipe` 实现。
- 网络处理可只接受服务端生成的 ID并在服务端重新验证 `matches()`。
- 能覆盖所有自定义实现。

风险：

- 若 ID 仅按遍历顺序分配，退化为方案 (a)。
- 单纯实例 ID 跨重启不稳定，不能直接持久化。
- mod 在注册表冻结后动态增删配方，需要重新建表和重新握手。
- 客户端不能自行猜测服务端 ID，必须握手同步。
- 弱引用/重载周期需要明确，否则旧实例表可能泄漏。

### 3.3 推荐方案

推荐 **(c) 运行时注册表 + (b) 内容指纹的组合方案**：

1. 服务端为每个实际 `IRecipe` 实例分配会话 ID。
2. ID 的稳定主体使用规范化内容指纹。
3. 同指纹实例使用碰撞序号或服务端临时 ordinal 区分。
4. 登录/打开容器时由服务端下发候选 `(sessionId, fingerprint, preview ItemStack)`。
5. 客户端选择时只回传 `windowId + sessionId/fingerprint`。
6. 服务端必须重新取得当前容器、重新执行 `matches()`、`isRecipeForbidden()`、`isCraftingResultForbidden()`，不得信任客户端结果。
7. 持久化只保存 fingerprint 和可选结构摘要；重启后重新解析，无法唯一命中时回退默认第一配方。

理由：

- 纯索引无法满足多 mod 和存档持久化。
- 纯内容哈希无法区分内容相同或隐藏状态不同的自定义 recipe。
- 组合方案兼顾运行时身份、网络安全和跨重启恢复。

严重度：**高**。若直接把列表索引持久化，mod 集变化后可能静默选择错误配方。

## 4. FurnaceRecipes

### 4.1 完整签名

```text
public class net.minecraft.item.crafting.FurnaceRecipes {
  private static final FurnaceRecipes smeltingBase;
  private java.util.Map smeltingList;
  public static final FurnaceRecipes smelting();
  private FurnaceRecipes();
  public void addSmelting(int, ItemStack);
  public ItemStack getSmeltingResult(ItemStack, int);
  public java.util.Map getSmeltingList();
  public boolean doesSmeltingRecipeExistFor(ItemStack);
  static {};
}
```

### 4.2 Map 的实际 key/value 类型

字段泛型被擦除，描述符只有：

```text
smeltingList: Ljava/util/Map;
```

但字节码已明确类型：

```text
public void addSmelting(int, ItemStack);
0: aload_0
1: getfield smeltingList:Ljava/util/Map;
4: iload_1
5: invokestatic java/lang/Integer.valueOf:(I)Ljava/lang/Integer;
8: aload_2
9: invokeinterface java/util/Map.put:(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
```

读取时：

```text
16: aload_0
17: getfield smeltingList:Ljava/util/Map;
20: iload_3
21: invokestatic Integer.valueOf:(I)Ljava/lang/Integer;
24: invokeinterface Map.get:(Ljava/lang/Object;)Ljava/lang/Object;
29: checkcast net/minecraft/item/ItemStack
```

**已验证：`smeltingList` 本质为 `Map<Integer, ItemStack>`。key 只有输入 `itemID`，不含 subtype、NBT 或 recipe 对象。**

`addSmelting` 使用 `Map.put`。相同 `itemID` 再注册会覆盖旧值，不会形成多个候选。

### 4.3 特殊沙子逻辑

`getSmeltingResult(input, heat)` 对沙子硬编码：

- `heat == 1` 且输入至少 4 个：砂岩。
- 其他足够热的情况：玻璃。
- 两者都消耗 4 个沙子。

```text
33: iload_3
34: getstatic Block.sand
40: if_icmpne 94
43: iload_2
44: iconst_1
...
68: new ItemStack
72: iload_2
73: iconst_1
77: getstatic Block.sandStone
83: getstatic Block.glass
```

这不是同一热度下可选的冲突结果，而是由热度唯一决定。

### 4.4 结论

**MITE 原生熔炉系统不能为同一当前输入和当前热度产生多个候选结果。**

因此，若移植范围只覆盖原生 `FurnaceRecipes`，Polymorph 的“熔炉冲突选择”没有实际意义，应明确不移植该部分。只有同时重构 `FurnaceRecipes` 为一对多注册系统、或兼容某个自行实现多结果熔炼的第三方 mod 时，才需要熔炉 UI/网络选择。

严重度：**中**。照搬 1.21 Furnace Polymorph 会增加无效状态、网络包和 NBT复杂度。

## 5. 容器层

### 5.1 完整签名

#### Container

```text
public abstract class net.minecraft.inventory.Container {
  public java.util.List inventoryItemStacks;
  public java.util.List inventorySlots;
  public int windowId;
  private short transactionID;
  private int field_94535_f;
  private int field_94536_g;
  private final java.util.Set field_94537_h;
  protected java.util.List crafters;
  private java.util.Set playerList;
  int[] stack_sizes_before;
  private boolean unlock_next_tick;
  public final EntityPlayer player;
  public final World world;
  public boolean slot_was_locked_this_tick;
  public Slot slot_that_did_not_accept_item;
  public static final int REPAIR_FAIL_NOT_ENOUGH_XP;
  public static final int REPAIR_FAIL_NEEDS_HARDER_ANVIL;
  public int repair_fail_condition;
  public boolean crafting_result_shown_but_prevented;
  public Container(EntityPlayer);
  protected Slot addSlotToContainer(Slot);
  public void onCraftGuiOpened(ICrafting);
  public void removeCraftingFromCrafters(ICrafting);
  public java.util.List getInventory();
  public void detectAndSendChanges();
  public boolean enchantItem(EntityPlayer, int);
  public Slot getSlotFromInventory(IInventory, int);
  public Slot getSlot(int);
  public ItemStack transferStackInSlot(EntityPlayer, int);
  public final ItemStack slotClick(int, int, int, boolean, EntityPlayer);
  public boolean func_94530_a(ItemStack, Slot);
  private final void retrySlotClick(int, int, boolean, boolean, EntityPlayer);
  public void onContainerClosed(EntityPlayer);
  public void onCraftMatrixChanged(IInventory);
  public void putStackInSlot(int, ItemStack);
  public void putStacksInSlots(ItemStack[]);
  public void updateProgressBar(int, int);
  public short getNextTransactionID(InventoryPlayer);
  public boolean getCanCraft(EntityPlayer);
  public void setCanCraft(EntityPlayer, boolean);
  public abstract boolean canInteractWith(EntityPlayer);
  protected boolean mergeItemStack(ItemStack, int, int, boolean);
  public static int func_94529_b(int);
  public static int func_94532_c(int);
  public static int func_94534_d(int, int);
  public static boolean func_94528_d(int);
  protected void func_94533_d();
  public static boolean func_94527_a(Slot, ItemStack, boolean);
  public static void func_94525_a(java.util.Set, int, ItemStack, int);
  public boolean canDragIntoSlot(Slot);
  public static int calcRedstoneFromInventory(IInventory);
  public void recordSlotStackSizes();
  public void lockSlotsThatChanged();
  public void onUpdate();
  public void unlockAllSlots();
  public void unlockNextTick();
  private final boolean handleMiddleMouseClick(EntityPlayer, int, boolean);
}
```

#### ContainerWorkbench

```text
public class ContainerWorkbench extends MITEContainerCrafting {
  private int x;
  private int y;
  private int z;
  public ContainerWorkbench(EntityPlayer, int, int, int);
  public int getMatrixSize();
  public void createSlots();
  public boolean canInteractWith(EntityPlayer);
  public ItemStack transferStackInSlot(EntityPlayer, int);
  public boolean isRecipeForbidden(IRecipe);
  public int getBlockMetadata();
}
```

`getMatrixSize()` 返回 `3`；构造 `3x3` `InventoryCrafting`。槽 0 是 `SlotCrafting`。

#### ContainerPlayer

```text
public class ContainerPlayer extends MITEContainerCrafting {
  public ContainerPlayer(EntityPlayer);
  public int getMatrixSize();
  public void createSlots();
  public boolean canInteractWith(EntityPlayer);
  public ItemStack transferStackInSlot(EntityPlayer, int);
  public boolean isRecipeForbidden(IRecipe);
}
```

#### ContainerFurnace

```text
public class ContainerFurnace extends Container {
  private TileEntityFurnace furnace;
  private int lastCookTime;
  private int lastBurnTime;
  private int lastItemBurnTime;
  private int last_sent_heat_level;
  private boolean prevent_sizzle_sound;
  private int sizzle_sound_cooldown;
  public static final int SLOT_INDEX_INPUT;
  public static final int SLOT_INDEX_FUEL;
  public ContainerFurnace(EntityPlayer, TileEntityFurnace);
  public void onCraftGuiOpened(ICrafting);
  public void detectAndSendChanges();
  public void updateProgressBar(int, int);
  public boolean canInteractWith(EntityPlayer);
  public boolean canPlayerAddItemToSmelt(Item);
  public ItemStack transferStackInSlot(EntityPlayer, int);
  public TileEntityFurnace getTileEntityFurnace();
}
```

#### InventoryCrafting

```text
public class InventoryCrafting implements IInventory {
  private ItemStack[] stackList;
  private int inventoryWidth;
  private Container eventHandler;
  public InventoryCrafting(Container, int, int);
  public int getSizeInventory();
  public ItemStack getStackInSlot(int);
  public ItemStack getStackInRowAndColumn(int, int);
  public String getCustomNameOrUnlocalized();
  public boolean hasCustomName();
  public ItemStack getStackInSlotOnClosing(int);
  public ItemStack decrStackSize(int, int);
  public void setInventorySlotContents(int, ItemStack);
  public void setInventory(ItemStack[]);
  public ItemStack[] getInventory();
  public int getInventoryStackLimit();
  public void onInventoryChanged();
  public boolean isUseableByPlayer(EntityPlayer);
  public void openChest();
  public void closeChest();
  public boolean isItemValidForSlot(int, ItemStack);
  public Container getEventHandler();
  public void destroyInventory();
  public boolean hasDamagedItem();
}
```

#### SlotCrafting

```text
public class SlotCrafting extends Slot {
  private final IInventory craftMatrix;
  private EntityPlayer thePlayer;
  private int amountCrafted;
  public CraftingResult crafting_result;
  public int crafting_result_index;
  public SlotCrafting(EntityPlayer, IInventory, IInventory, int, int, int);
  public boolean isItemValid(ItemStack);
  public ItemStack decrStackSize(int);
  protected void onCrafting(ItemStack, int);
  protected void onCrafting(ItemStack);
  public void onPickupFromSlot(EntityPlayer, ItemStack);
  public boolean canTakeStack(EntityPlayer);
  public boolean canPlayerCraftItem(EntityPlayer);
  public void onSlotClicked(EntityPlayer, int, Container);
  private void tryIncrementCraftingResultIndex(EntityPlayer);
  protected int getMinCraftingResultIndex(EntityPlayer);
  protected int getMaxCraftingResultIndex(EntityPlayer);
  public boolean checkCraftingResultIndex(EntityPlayer);
  private void setCraftingResultIndex(int, EntityPlayer);
  private void modifyStackForRightClicks(EntityPlayer);
  private void updatePlayerCrafting(EntityPlayer);
  public int getNumCraftingResults(EntityPlayer);
  public void setInitialItemStack(EntityPlayer, MITEContainerCrafting);
}
```

#### MITEContainerCrafting

```text
public abstract class MITEContainerCrafting extends Container {
  public InventoryCrafting craft_matrix;
  public IInventory craft_result;
  public CraftingResult current_crafting_result;
  private CraftingResult previous_crafting_result;
  public MITEContainerCrafting(EntityPlayer);
  public abstract int getMatrixSize();
  public abstract void createSlots();
  private SlotCrafting getCraftingSlot();
  public void onCraftMatrixChanged(IInventory);
  public void onContainerClosed(EntityPlayer);
  public abstract boolean canInteractWith(EntityPlayer);
  public abstract ItemStack transferStackInSlot(EntityPlayer, int);
  public boolean func_94530_a(ItemStack, Slot);
  public void onUpdate();
  public boolean isRecipeForbidden(IRecipe);
  public boolean isCraftingResultForbidden(CraftingResult);
  public IRecipe getRecipe();
}
```

### 5.2 结果槽刷新链路

矩阵写入或扣减时直接通知容器：

```text
InventoryCrafting.setInventorySlotContents:
0:  aload_0
1:  getfield stackList:[LItemStack;
...
7:  aload_0
8:  getfield eventHandler:LContainer;
11: aload_0
12: invokevirtual Container.onCraftMatrixChanged:(LIInventory;)V
```

`decrStackSize()` 两个分支也都会调用：

```text
36: aload_0
37: getfield eventHandler:LContainer;
40: aload_0
41: invokevirtual Container.onCraftMatrixChanged:(LIInventory;)V
```

`MITEContainerCrafting.onCraftMatrixChanged`：

```text
0:  aload_0
1:  invokestatic CraftingManager.getInstance
4:  aload_0
5:  getfield craft_matrix:LInventoryCrafting;
8:  aload_0
9:  getfield player:LEntityPlayer;
12: getfield EntityPlayer.worldObj:LWorld;
15: aload_0
16: getfield player:LEntityPlayer;
19: invokevirtual CraftingManager.findMatchingRecipe
22: putfield current_crafting_result:LCraftingResult;
```

若新旧结果栈不等价：

```text
25: current_crafting_result
30: previous_crafting_result
33: invokestatic CraftingResult.haveEquivalentItemStacks
36: ifne 58
39: player.clearCrafting()
47: invokespecial getCraftingSlot
50: player
54: aload_0
55: invokevirtual SlotCrafting.setInitialItemStack
```

`SlotCrafting.setInitialItemStack` 保存完整结果，并把其 `item_stack.copy()` 写入 `craft_result`：

```text
0: aload_0
1: aload_2
2: getfield MITEContainerCrafting.current_crafting_result
5: putfield SlotCrafting.crafting_result
...
59: aload_0
60: getfield crafting_result
63: getfield CraftingResult.item_stack
66: invokevirtual ItemStack.copy
...
76: aload_0
77: getfield inventory
84: aload_3
85: invokeinterface IInventory.setInventorySlotContents
```

拾取时从 `crafting_result.consumption` 取每格消耗量：

```text
0: aload_0
1: getfield crafting_result
4: getfield CraftingResult.consumption:I
7: istore_3
...
102: craftMatrix
106: slot index
108: iload_3
109: invokeinterface IInventory.decrStackSize:(II)LItemStack;
```

### 5.3 `crafting_result_index` 不是冲突配方索引

已验证它用于：

- `Item.hasQuality()` 时选择 `EnumQuality.ordinal()`；
- `ItemRunestone` 时选择 subtype；
- 普通物品若 `getNumCraftingResults() > 1`，字节码只报错：

```text
85: new StringBuilder
92: ldc "onSlotClicked: multiple crafting results not handled for"
...
102: invokevirtual StringBuilder.toString
105: invokestatic Minecraft.setErrorMessage
```

因此不能借用 `SlotCrafting.crafting_result_index` 保存 Polymorph 的配方选择。

### 5.4 容器禁用过滤

基础 `MITEContainerCrafting.isRecipeForbidden()` 会在世界禁用硬币时排除硬币配方：

```text
0: aload_1
1: invokeinterface IRecipe.getRecipeOutput
6: invokevirtual ItemStack.getItem
9: instanceof ItemCoin
15: aload_0
16: getfield world
19: invokevirtual World.areCoinsEnabled
25: iconst_1
26: ireturn
```

`ContainerWorkbench` 和 `ContainerPlayer` 还会排除特定金属刀、锦标赛砂岩变体，再调用父类过滤。

候选枚举必须复现这些过滤，不能只调用 `IRecipe.matches()`。

## 6. TileEntityFurnace

### 6.1 完整签名

```text
public class TileEntityFurnace extends TileEntity implements ISidedInventory {
  private static final int[] slots_top;
  private static final int[] slots_bottom;
  private static final int[] slots_sides;
  public static final int INPUT;
  public static final int FUEL;
  public static final int OUTPUT;
  public static final int HEAT_LEVEL_WOOD_AND_CHARCOAL;
  public static final int HEAT_LEVEL_COAL;
  public static final int HEAT_LEVEL_LAVA;
  public static final int HEAT_LEVEL_BLAZE_ROD;
  private ItemStack[] furnaceItemStacks;
  public int furnaceBurnTime;
  public int heat_level;
  public int currentItemBurnTime;
  public int furnaceCookTime;
  public TileEntityFurnace();
  public int getSizeInventory();
  public ItemStack getStackInSlot(int);
  public ItemStack decrStackSize(int, int);
  public ItemStack getStackInSlotOnClosing(int);
  public void setInventorySlotContents(int, ItemStack);
  public String getUnlocalizedInvName();
  public void readFromNBT(NBTTagCompound);
  public void writeToNBT(NBTTagCompound);
  public int getInventoryStackLimit();
  public int getCookProgressScaled(int);
  public int getBurnTimeRemainingScaled(int);
  public boolean isBurning();
  public boolean isFlooded();
  public boolean isSmotheredBySolidBlock();
  public void updateEntity();
  public static int getHeatLevelRequired(int);
  public static int[] getSkillsetsThatCanSmelt(Item);
  private boolean canSmelt(int);
  public void smeltItem(int);
  public int getItemBurnTime(ItemStack);
  public int getItemHeatLevel(ItemStack);
  public boolean isItemFuel(ItemStack);
  public boolean isUseableByPlayer(EntityPlayer);
  public void openChest();
  public void closeChest();
  public boolean isItemValidForSlot(int, ItemStack);
  public int[] getSlotsForFace(int);
  public boolean canInsertItem(int, ItemStack, int);
  public boolean canExtractItem(int, ItemStack, int);
  public BlockFurnace getFurnaceBlock();
  public int getMaxHeatLevel();
  public boolean acceptsLargeItems();
  public void destroyInventory();
  public ItemStack getInputItemStack();
  public ItemStack getFuelItemStack();
  public ItemStack getOutputItemStack();
  public int getFuelHeatLevel();
  static {};
}
```

### 6.2 NBT

读取字段：

```text
Items                    NBTTagList
BurnTime                 short -> furnaceBurnTime
CookTime                 short -> furnaceCookTime
CurrentItemBurnTime      short -> currentItemBurnTime
heat_level               byte  -> heat_level
```

原文：

```text
85:  aload_0
86:  aload_1
87:  ldc "BurnTime"
89:  invokevirtual NBTTagCompound.getShort
92:  putfield furnaceBurnTime:I
...
105: aload_0
106: aload_1
107: ldc "CurrentItemBurnTime"
109: invokevirtual getShort
112: putfield currentItemBurnTime:I
115: aload_0
116: aload_1
117: ldc "heat_level"
119: invokevirtual getByte
122: putfield heat_level:I
```

`writeToNBT` 对称写回，并把每个非空栈写入 `Items` 列表。

没有保存任何 recipe ID 或结果选择。

### 6.3 熔炼推进

`updateEntity()` 服务端逻辑：

- 水淹或被固体闷住时熄火、清零 cook time。
- 每 tick 将 `furnaceBurnTime` 减 1。
- 无燃烧且 `canSmelt(getFuelHeatLevel())` 时消耗燃料，设置 burn time 和 `heat_level`。
- 燃烧且 `canSmelt(heat_level)` 时 `furnaceCookTime++`。
- 达到 200 tick 时调用 `smeltItem(heat_level)`。

原文：

```text
280: aload_0
281: invokevirtual isBurning:()Z
284: ifeq 336
287: aload_0
288: aload_0
289: getfield heat_level:I
292: invokespecial canSmelt:(I)Z
295: ifeq 336
298: aload_0
299: dup
300: getfield furnaceCookTime:I
303: iconst_1
304: iadd
305: putfield furnaceCookTime:I
308: aload_0
309: getfield furnaceCookTime:I
312: sipush 200
315: if_icmpne 341
318: aload_0
319: iconst_0
320: putfield furnaceCookTime:I
323: aload_0
324: aload_0
325: getfield heat_level:I
328: invokevirtual smeltItem:(I)V
```

`canSmelt` 唯一调用：

```text
42: invokestatic FurnaceRecipes.smelting
45: aload_0
46: invokevirtual getInputItemStack
49: iload_1
50: invokevirtual FurnaceRecipes.getSmeltingResult:(LItemStack;I)LItemStack;
```

`smeltItem` 再取同一个唯一结果，复制/堆叠到输出槽，然后扣输入。

## 7. MITE 特有机制及候选计算影响

### 7.1 技能 skillset

`IRecipe` 自带 `int[] skillsets`。`CraftingResult` 保存为 `applicable_skillsets`。

`EntityPlayer.hasSkillsForCraftingResult`：

```text
18: aload_0
19: aload_1
20: getfield CraftingResult.applicable_skillsets:[I
23: invokevirtual EntityPlayer.hasAnyOfTheseSkillsets:([I)Z
26: ireturn
```

`SlotCrafting.canPlayerCraftItem` 在技能启用时阻止无技能玩家拿取：

```text
26: aload_1
27: getfield EntityPlayer.worldObj
30: invokevirtual World.areSkillsEnabled
33: ifeq 69
36: aload_1
37: aload_0
38: getfield crafting_result
41: invokevirtual EntityPlayer.hasSkillsForCraftingResult
44: ifne 69
...
67: iconst_0
68: ireturn
```

影响：

- `IRecipe.matches()` 不检查玩家技能。
- `CraftingManager.findMatchingRecipe()` 也不按技能过滤。
- 技能影响结果品质、制作时间、经验成本和是否允许拾取。
- Polymorph 候选 UI应区分“形状匹配候选”和“玩家当前可制作候选”。推荐保留无技能候选但标记锁定；服务端选定后仍调用原生 `canPlayerCraftItem`。

### 7.2 难度 difficulty 和品质

`RecipeHelper.addRecipe` 根据组件制作难度计算配方难度，并调用：

```text
368: aload_0
369: fload 5
371: invokeinterface IRecipe.setDifficulty:(F)LIRecipe;
```

`ShapedRecipes`/`ShapelessRecipes.getCraftingResult()` 把难度、技能和 recipe 实例打包：

```text
67: new CraftingResult
71: aload_2
72: aload_0
73: getfield difficulty:F
76: aload_0
77: getfield skillsets:[I
80: aload_0
81: invokespecial CraftingResult."<init>"
```

品质调整会把高于 average 的每级品质难度乘 2：

```text
29: fload_3
30: fconst_2
31: fmul
32: fstore_3
```

影响：

- 难度不改变 `matches()`，所以不改变原始冲突集合。
- 它改变玩家可达到品质、制作周期和经验成本。
- 两个组件相同但 difficulty/skillsets 不同的 recipe 必须视为不同候选；内容哈希必须编码这些字段。

### 7.3 工具台材料/硬度

`RecipeHelper.addRecipe` 会为金属等产物调用：

```text
500: aload_0
501: aload 4
503: invokevirtual Item.getHardestMetalMaterial
506: invokeinterface IRecipe.setMaterialToCheckToolBenchHardnessAgainst
```

实际消费点在：

`mite-named.jar!/net/minecraft/client/entity/EntityPlayerSP.class`  
方法：`private float getBenchAndToolsModifier(Container)`

```text
45: aload_2
46: invokevirtual ContainerWorkbench.getRecipe:()LIRecipe;
49: astore 6
...
64: aload 6
66: invokeinterface IRecipe.getMaterialToCheckToolBenchHardnessAgainst
71: astore 7
...
82: aload_2
83: invokevirtual ContainerWorkbench.getBlockMetadata
86: invokestatic BlockWorkbench.getToolMaterial:(I)LMaterial;
```

随后按工作台工具材料返回速度修正：

```text
flint / obsidian -> 0.2F
copper / silver / gold -> 0.3F
iron -> 0.4F
ancient_metal -> 0.5F
mithril -> 0.6F
adamantium -> 0.7F
```

已验证结论：

- 工具台 subtype 决定 `BlockWorkbench.getToolMaterial(metadata)`。
- recipe 的材料字段参与客户端制作速度修正。
- 现有字节码证据未显示该字段直接从候选集合中排除 recipe。
- 因此不能把“工作台较软”简单实现为候选不匹配；应继续让原生制作周期/阻止逻辑决定最终行为。

未能确认：

- `getBenchAndToolsModifier` 后半段是否还会比较所需材料与工作台材料 durability。当前截取证据确认了字段读取和按台材质返回 modifier，但未完整证明所有比较分支。
- 该项应在实现前对 `EntityPlayerSP.getBenchAndToolsModifier` 做完整方法反汇编复核。

### 7.4 耐久合并与特殊修理

这是 `findMatchingRecipe` 在扫描 `recipes` 之前执行的硬编码路径。

影响：

- 这些结果没有 `IRecipe`，`CraftingResult.recipe == null`。
- 不能纳入普通 `IRecipe -> id` 注册表。
- 同样的输入可能在进入普通配方扫描前就被特殊修理路径截获。
- Polymorph 候选计算应先执行或显式复刻两条特殊修理逻辑，再决定是否枚举普通 recipe。
- 建议把这种结果表示为内部 synthetic key，例如 `mite:repair/combine`、`mite:repair/leather`，但这属于移植层自建标识，不是 MITE 原生 API。

### 7.5 MITE 容器/世界规则

候选还受以下过滤影响：

- 世界是否启用硬币。
- `ContainerWorkbench` / `ContainerPlayer.isRecipeForbidden()`。
- `MITEContainerCrafting.isCraftingResultForbidden()`，例如地图 ID耗尽。
- damaged item 输入只有 `CraftingResult.isRepair()` 才允许拾取。
- 玩家在蛛网内、经验不足、技能不足、repair fail 状态时不能取结果。
- `CraftingResult.haveEquivalentItemStacks` 只比较输出栈，不比较 recipe 身份。两个冲突 recipe 输出相同栈时，切换 recipe 不会触发原生结果槽重初始化。

最后一点对移植是高风险：选择发生变化时必须强制调用结果槽刷新，不能依赖 `haveEquivalentItemStacks`。

## 8. 推荐接入点

1. 在 `CraftingManager.findMatchingRecipe` 普通列表循环处注入“收集所有匹配且未禁用的 recipe”。
2. 特殊修理路径保持最高优先级，除非明确设计 synthetic candidate。
3. 把选择状态放到 `MITEContainerCrafting` 的 mixin 附加字段，不复用 `SlotCrafting.crafting_result_index`。
4. 选择变化后重新生成 `CraftingResult`，更新：
   - `MITEContainerCrafting.current_crafting_result`
   - `SlotCrafting.crafting_result`
   - `craft_result` 槽
   - 玩家 crafting progress
5. C2S 包必须包含 `windowId` 和服务端分配的会话 recipe ID。
6. 服务端处理选择时重新验证矩阵、容器类型、recipe 匹配、禁用规则和当前 window。
7. 不移植原生熔炉配方选择；`FurnaceRecipes` 没有冲突候选模型。

## 9. Review Findings

- **blocker**：`CraftingManager.findMatchingRecipe` 当前遇到首个匹配即返回。若只在返回值之后注入，无法发现冲突；必须改循环或独立重扫 `getRecipeList()`。
- **high**：`IRecipe` 没有稳定 ID。持久化全局列表索引会在 mod 集或注册顺序变化后选错配方。
- **high**：`CraftingResult.haveEquivalentItemStacks` 不比较 recipe。相同输出栈的冲突配方切换不会自动刷新。
- **high**：特殊耐久合并和皮甲修理返回 `recipe == null`，普通注册表方案必须显式处理。
- **high**：客户端选择必须由服务端重新验证，不能接受客户端提供的输出 `ItemStack`。
- **medium**：`SlotCrafting.crafting_result_index` 是品质/subtype 索引，不能当 recipe 索引。
- **medium**：`FurnaceRecipes` 是 `Map<Integer, ItemStack>`，相同输入只能有一个注册结果；原生熔炉 Polymorph 无业务意义。
- **medium**：技能、难度、工作台材质不属于纯输入形状；候选模型需保留完整 `CraftingResult` 语义。
- **residual risk**：未完整确认 `EntityPlayerSP.getBenchAndToolsModifier` 后半段对所需材料与工具台 durability 的全部比较。
- **residual risk**：第三方 mod 的自定义 `IRecipe` 可能含接口未暴露的动态状态，纯内容哈希不能完整表示。