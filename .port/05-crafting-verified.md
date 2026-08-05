# MITE 合成系统复核

## Ground Truth

**已验证。** 本报告只使用 `/tmp/mitejar.txt` 指向的扁平命名空间 jar：

```text
/c/Users/postyizhan/.gradle/caches/fml-loom/minecraftMaven/net/minecraft/
minecraft-merged-empty-intermediate/1.6.4-MITE-loom.mappings.1_6_4_MITE.layered+
hash.1614893260-v2/minecraft-merged-empty-intermediate-1.6.4-MITE-loom.mappings.
1_6_4_MITE.layered+hash.1614893260-v2.jar
```

目标类均实际存在于 jar：

```text
net/minecraft/MITEContainerCrafting.class
net/minecraft/SlotCrafting.class
net/minecraft/CraftingManager.class
net/minecraft/ContainerWorkbench.class
net/minecraft/ContainerPlayer.class
net/minecraft/Container.class
net/minecraft/ICrafting.class
net/minecraft/GuiCrafting.class
```

项目接入位置：

- `D:/code/polymorph_MITE/build.gradle:57`：`accessWidenerPath = file("src/main/resources/modid.accesswidener")`
- `D:/code/polymorph_MITE/src/main/resources/modid.accesswidener:1`：当前只有 `accessWidener v2 named`
- `D:/code/polymorph_MITE/src/main/resources/modid.mixins.json:6`：当前仅注册 `ExampleMixin`

---

## 1. `MITEContainerCrafting.onCraftMatrixChanged`

### 完整字节码

```text
public void onCraftMatrixChanged(net.minecraft.IInventory);
  Code:
     0: aload_0
     1: invokestatic  #60  // CraftingManager.getInstance:()LCraftingManager;
     4: aload_0
     5: getfield      #28  // craft_matrix:LInventoryCrafting;
     8: aload_0
     9: getfield      #62  // player:LEntityPlayer;
    12: getfield      #68  // EntityPlayer.worldObj:LWorld;
    15: aload_0
    16: getfield      #62  // player:LEntityPlayer;
    19: invokevirtual #72  // CraftingManager.findMatchingRecipe:
                          // (LInventoryCrafting;LWorld;LEntityPlayer;)LCraftingResult;
    22: putfield      #74  // current_crafting_result:LCraftingResult;
    25: aload_0
    26: getfield      #74  // current_crafting_result
    29: aload_0
    30: getfield      #76  // previous_crafting_result
    33: invokestatic  #82  // CraftingResult.haveEquivalentItemStacks:
                          // (LCraftingResult;LCraftingResult;)Z
    36: ifne          58
    39: aload_0
    40: getfield      #62  // player
    43: invokevirtual #85  // EntityPlayer.clearCrafting:()V
    46: aload_0
    47: invokespecial #87  // getCraftingSlot:()LSlotCrafting;
    50: aload_0
    51: getfield      #62  // player
    54: aload_0
    55: invokevirtual #91  // SlotCrafting.setInitialItemStack:
                          // (LEntityPlayer;LMITEContainerCrafting;)V
    58: aload_0
    59: aload_0
    60: getfield      #74  // current_crafting_result
    63: putfield      #76  // previous_crafting_result
    66: return
```

### 逐行解释

- `0-19`：总是调用三参数 `findMatchingRecipe(craft_matrix, player.worldObj, player)`。
- `22`：将返回的 `CraftingResult` 写入 `current_crafting_result`。
- `25-36`：比较新旧 `CraftingResult`，但比较的不是配方身份。
- `39-55`：仅当两个结果的 `ItemStack` 不等价时：
  - 清除玩家当前合成进度；
  - 取得容器槽 `0`，强转 `SlotCrafting`；
  - 调用其 `setInitialItemStack` 重设结果及品质索引。
- `58-63`：无论有没有刷新结果槽，都把新结果赋给 `previous_crafting_result`。

`getCraftingSlot()` 的字节码证明它固定返回槽 `0`：

```text
private net.minecraft.SlotCrafting getCraftingSlot();
  Code:
     0: aload_0
     1: iconst_0
     2: invokevirtual #51  // Container.getSlot:(I)LSlot;
     5: checkcast     #53  // SlotCrafting
     8: areturn
```

等价比较只比较结果物品栈：

```text
public static boolean haveEquivalentItemStacks(CraftingResult, CraftingResult);
  Code:
     0: aload_0
     1: ifnonnull     8
     4: aconst_null
     8: aload_0
     9: getfield      #29  // item_stack
    12: aload_1
    13: ifnonnull     20
    16: aconst_null
    20: aload_1
    21: getfield      #29  // item_stack
    24: invokestatic  #47  // ItemStack.areItemStacksEqual
    27: ireturn
```

**结论：** 两个不同配方若生成完全相等的 `ItemStack`，原版会跳过 `clearCrafting()` 和 `setInitialItemStack()`。仅替换 `current_crafting_result` 不足以强制结果槽切换。

矩阵变化入口也已验证。`InventoryCrafting` 的减栈和设栈都会回调容器：

```text
36: aload_0
37: getfield      #27  // eventHandler
40: aload_0
41: invokevirtual #63  // Container.onCraftMatrixChanged

public void setInventorySlotContents(int, ItemStack);
  Code:
     0: aload_0
     1: getfield      #25  // stackList
     4: iload_1
     5: aload_2
     6: aastore
     7: aload_0
     8: getfield      #27  // eventHandler
    11: aload_0
    12: invokevirtual #63  // Container.onCraftMatrixChanged
    15: return
```

---

## 2. `SlotCrafting.setInitialItemStack`

### 访问权限

**已验证为 `protected`，不是 `public`：**

```text
protected void setInitialItemStack(
    net.minecraft.EntityPlayer,
    net.minecraft.MITEContainerCrafting);
```

### 完整字节码

```text
protected void setInitialItemStack(EntityPlayer, MITEContainerCrafting);
  Code:
     0: aload_0
     1: aload_2
     2: getfield      #462 // container.current_crafting_result
     5: putfield      #330 // this.crafting_result
     8: aload_0
     9: getfield      #330 // crafting_result
    12: ifnull        38
    15: aload_0
    16: getfield      #330
    19: getfield      #533 // CraftingResult.item_stack
    22: ifnull        38
    25: aload_0
    26: getfield      #330
    29: getfield      #533 // item_stack
    32: invokevirtual #80  // ItemStack.getItem
    35: ifnonnull     59
    38: aload_0
    39: iconst_0
    40: aload_1
    41: invokespecial #524 // setCraftingResultIndex(0, player)
    44: aload_0
    45: getfield      #634 // Slot.inventory
    48: aload_0
    49: getfield      #637 // Slot.slotNumber
    52: aconst_null
    53: invokeinterface #388, 3 // IInventory.setInventorySlotContents
    58: return
    59: aload_0
    60: getfield      #330
    63: getfield      #533 // item_stack
    66: invokevirtual #342 // ItemStack.copy
    69: astore_3
    70: aload_3
    71: invokevirtual #80  // ItemStack.getItem
    74: astore        4
    76: aload_0
    77: getfield      #634 // Slot.inventory
    80: aload_0
    81: getfield      #637 // Slot.slotNumber
    84: aload_3
    85: invokeinterface #388, 3 // setInventorySlotContents(slotNumber, copy)
    90: aload         4
    92: invokevirtual #423 // Item.hasQuality
    95: ifeq          150
    98: aload_0
    99: getfield      #330
   102: getfield      #501 // quality_override
   105: ifnonnull     132
   108: aload_0
   109: aload_1
   110: aload         4
   112: aload_0
   113: getfield      #330
   116: getfield      #511 // applicable_skillsets
   119: invokevirtual #528 // EntityPlayer.getMinCraftingQuality
   122: invokevirtual #520 // EnumQuality.ordinal
   125: aload_1
   126: invokespecial #524 // setCraftingResultIndex
   129: goto          156
   132: aload_0
   133: aload_0
   134: getfield      #330
   137: getfield      #501 // quality_override
   140: invokevirtual #520 // EnumQuality.ordinal
   143: aload_1
   144: invokespecial #524 // setCraftingResultIndex
   147: goto          156
   150: aload_0
   151: iconst_0
   152: aload_1
   153: invokespecial #524 // setCraftingResultIndex(0, player)
   156: return
```

**解释：**

- 先把容器的 `current_crafting_result` 绑定到槽的 `crafting_result`。
- 无结果、无结果栈或栈无有效 `Item`：索引归零，结果库存槽清空。
- 正常结果：复制 `item_stack` 后写入结果库存，避免直接暴露配方持有的栈。
- 有品质的物品：
  - 无 `quality_override`：初始索引取玩家最低可合成品质；
  - 有 override：使用 override 的 ordinal。
- 无品质物品：索引为 `0`。

---

## 3. `CraftingManager.findMatchingRecipe`

完整方法字节码范围为 `0..897`，共 393 行 `javap` 输出。以下按不丢失控制分支的字节码区间列出。

### 初始化及矩阵扫描：`0..81`

```text
0: aload_3
1: ifnull 19
4: aload_3
5: getfield EntityPlayer.openContainer
8: ifnull 19
11: aload_3
12: getfield EntityPlayer.openContainer
15: iconst_0
16: putfield Container.repair_fail_condition
19: iconst_0
20: istore 4
22: aconst_null
23: astore 5
25: aconst_null
26: astore 6
28: iconst_0
29: istore 7
31: iload 7
33: aload_1
34: invokevirtual InventoryCrafting.getSizeInventory
37: if_icmpge 81
40: aload_1
41: iload 7
43: invokevirtual InventoryCrafting.getStackInSlot
46: astore 8
48: aload 8
50: ifnull 75
53: iload 4
55: ifne 62
58: aload 8
60: astore 5
62: iload 4
64: iconst_1
65: if_icmpne 72
68: aload 8
70: astore 6
72: iinc 4, 1
75: iinc 7, 1
78: goto 31
```

先清零玩家打开容器的 `repair_fail_condition`，再统计非空栈并保留前两个。

### 特殊路径一：同物品耐久合并，`81..385`

进入条件：

```text
81: iload 4
83: iconst_2
84: if_icmpne 386
87..97: 两个 itemID 必须相同
100..115: 两个 stackSize 必须都为 1
118..130: Item.itemsList[itemID].isRepairable() 必须为真
```

硬性早退：

```text
133..150: 任一物品未损坏 -> return null
151..165: 品质对象不相同 -> return null
166..183: 任一物品有附魔 -> return null
184..232: 染色情况不一致或染色值不同 -> return null
```

品质能力检查及结果构造：

```text
233: first.getItem().getLowestCraftingDifficultyToProduce()
243..293:
  若物品有品质且 player != null，
  first.quality > player.getMaxCraftingQuality(...) 时
  player.openContainer.repair_fail_condition = 1

296..324:
  new ItemStack(first.itemID, 1, first.getItemSubtype())
      .setItemDamage(getResultingDurabilityFromCombiningItems(first, second))

326..341: 若 first 已染色，复制其染色
342..375:
  new CraftingResult(result, difficulty / 2,
      item.getSkillsetsThatCanRepairThis(), null)
      .setExperienceCostExempt()
      .setQualityOverride(first.getQuality())
377..385: setRepair(); return result
```

注意该特殊结果的 `CraftingResult.recipe == null`。

### 特殊路径二：丝线/筋腱修皮甲，`386..771`

进入条件：

```text
386: 非空栈数必须为 2
392..433: 至少一个栈的 Item 是 Item.sinew 或 Item.silk
436..517: 另一个必须是 stackSize == 1 且已损坏的 leather ItemArmor
520..559: 分离 repair_material 与 armor
```

能力早退：

```text
561..613:
  armor.item.hasQuality()
  && player != null
  && armor.quality 高于 player.getMaxCraftingQuality(...)
  -> return null
```

修复量计算及结果：

```text
614..635:
  damage = armor.getItemDamage()
  repairUnit = armor.getMaxDamage() / armor.item.getRepairCost()

637..674:
  consumption = damage / repairUnit
  若有余数则 consumption++
  若 consumption > 1 且 consumption * repairUnit <= damage，则 consumption--

674..691:
  consumption = min(consumption, repairMaterial.stackSize)

693..719:
  repairedDamage = max(damage - consumption * repairUnit, 0)
  resultStack = armor.copy().setItemDamage(repairedDamage)

721..761:
  new CraftingResult(resultStack, consumption * 50.0F,
      armor.item.getSkillsetsThatCanRepairThis(), null)
      .setExperienceCostExempt()
      .setQualityOverride(armor.getQuality())
      .setConsumption(consumption)

763..771: setRepair(); return result
```

此特殊结果同样 `recipe == null`。

### 普通配方循环：`772..897`

```text
772: aload_1
773: invokevirtual InventoryCrafting.getEventHandler
776: astore 8
778: iconst_0
779: istore 7
781: iload 7
783: aload_0
784: getfield recipes
787: invokeinterface List.size
792: if_icmpge 896
795: aload_0
796: getfield recipes
799: iload 7
801: invokeinterface List.get
806: checkcast IRecipe
809: astore 9
811: aload 9
813: aload_1
814: aload_2
815: invokeinterface IRecipe.matches
820: ifeq 890
823: aload 8
825: instanceof MITEContainerCrafting
828: ifeq 847
831: aload 8
833: checkcast MITEContainerCrafting
836: aload 9
838: invokevirtual MITEContainerCrafting.isRecipeForbidden
841: ifeq 847
844: goto 890
847: aload 9
849: aload_1
850: invokeinterface IRecipe.getCraftingResult
855: astore 10
857: aload 10
859: ifnonnull 864
862: aconst_null
863: areturn
864: aload 8
866: instanceof MITEContainerCrafting
869: ifeq 887
872: aload 8
874: checkcast MITEContainerCrafting
877: aload 10
879: invokevirtual MITEContainerCrafting.isCraftingResultForbidden
882: ifeq 887
885: aconst_null
886: areturn
887: aload 10
889: areturn
890: iinc 7, 1
893: goto 781
896: aconst_null
897: areturn
```

### 等价 Java 伪代码

```java
CraftingResult findMatchingRecipe(
    InventoryCrafting matrix, World world, EntityPlayer player) {

  if (player != null && player.openContainer != null) {
    player.openContainer.repair_fail_condition = 0;
  }

  scan non-null stacks into count, first, second;

  if (count == 2
      && same item ID
      && both stackSize == 1
      && item.isRepairable()) {
    if (!both damaged) return null;
    if (first.getQuality() != second.getQuality()) return null;
    if (first.isItemEnchanted() || second.isItemEnchanted()) return null;
    if (dyed state/color differs) return null;

    float difficulty = item.getLowestCraftingDifficultyToProduce();
    if (quality exceeds player's repair ability) {
      player.openContainer.repair_fail_condition = 1;
    }

    ItemStack output = combinedDurabilityStack(first, second);
    return new CraftingResult(
        output, difficulty / 2, item.getSkillsetsThatCanRepairThis(), null)
        .setExperienceCostExempt()
        .setQualityOverride(first.getQuality())
        .setRepair();
  }

  if (count == 2 && one is silk/sinew
      && the other is one damaged leather armor) {
    if (armor quality exceeds player ability) return null;

    int unit = armor.getMaxDamage() / armor.item.getRepairCost();
    int consumption = calculateAndCapMaterialConsumption(unit);
    ItemStack output = armor.copy()
        .setItemDamage(max(armorDamage - consumption * unit, 0));

    return new CraftingResult(
        output, consumption * 50.0F,
        armor.item.getSkillsetsThatCanRepairThis(), null)
        .setExperienceCostExempt()
        .setQualityOverride(armor.getQuality())
        .setConsumption(consumption)
        .setRepair();
  }

  Container handler = matrix.getEventHandler();

  for (int i = 0; i < recipes.size(); ++i) {
    IRecipe recipe = (IRecipe) recipes.get(i);
    if (!recipe.matches(matrix, world)) continue;

    if (handler instanceof MITEContainerCrafting
        && ((MITEContainerCrafting) handler).isRecipeForbidden(recipe)) {
      continue;
    }

    CraftingResult result = recipe.getCraftingResult(matrix);
    if (result == null) return null;

    if (handler instanceof MITEContainerCrafting
        && ((MITEContainerCrafting) handler)
            .isCraftingResultForbidden(result)) {
      return null;
    }

    return result;
  }
  return null;
}
```

---

## 4. 候选枚举方案

### (a) 自行遍历 `getRecipeList()`

**优点：**

- `getRecipeList()` 是 `public`，字节码为直接返回内部 `recipes`：
  ```text
  0: aload_0
  1: getfield #22 // recipes
  4: areturn
  ```
- 不改变全局 `findMatchingRecipe` 语义。
- 对其他 mod 风险较低。其他 mod 对 `findMatchingRecipe` 的注入仍正常工作。
- 工作量为 `O(recipeCount)`，与原版最坏情况同阶。枚举所有候选必然不能像原版一样在首个结果处退出。
- 2x2/3x3矩阵小，主要成本是每个 `IRecipe.matches`。

**不能完全复现原版：**

- `getRecipeList()` 不包含两个合成管理器内建的特殊修理结果。
- 特殊修理的 `CraftingResult.recipe == null`，不能表示为普通 `IRecipe` 候选。
- 原版 `isRecipeForbidden(recipe)` 为真时是 `continue`。
- 原版 `getCraftingResult()==null` 是立即 `return null`。
- 原版 `isCraftingResultForbidden(result)` 为真也是立即 `return null`，不是继续。
- 因此“对两个 forbidden 都过滤后继续”的实现与原版不等价。
- 直接枚举不会执行 `repair_fail_condition` 的清零/置位副作用。

**可接受实现：**

- 候选列表定义为“普通注册配方候选”时，遍历列表并调用：
  `matches -> isRecipeForbidden -> getCraftingResult -> isCraftingResultForbidden`。
- `isRecipeForbidden` 可以过滤后继续。
- 为避免向 UI 暴露非法结果，`isCraftingResultForbidden` 可以过滤，但需明确这是 Polymorph 的枚举语义，不是原版首项解析语义。
- 另调用一次原版 `findMatchingRecipe`，若返回 `recipe == null && isRepair()`，将其作为不可切换的 synthetic repair candidate。

### (b) 注入 `findMatchingRecipe`

**风险：**

- 方法控制流长达 `0..897`，含两个 MITE 特殊路径和容器副作用。
- 改成“返回选中项”会改变所有调用者，不限玩家合成容器。
- 与其他 mod 的 `@Inject`、`@Redirect`、`@Overwrite` 冲突概率高。
- 若在普通循环处注入，局部变量及字节码序号脆弱。
- 若 `@Inject(HEAD, cancellable=true)` 重写整个方法，必须复制全部特殊修理逻辑，后续 MITE/FML 修改无法自然继承。
- 性能没有本质优势。枚举候选仍需遍历全部配方。

### 推荐

**推荐 (a)。** 独立候选枚举器只负责发现，不修改 `CraftingManager`。特殊修理通过一次原版调用识别，并作为唯一 synthetic 候选处理。

不要 mixin `findMatchingRecipe` 改全局行为。强制选中配方应在具体玩家容器的 `onCraftMatrixChanged` 调用点处理。

---

## 5. 服务端强制玩家选择

### 最小侵入路径

目标：`net.minecraft.MITEContainerCrafting.onCraftMatrixChanged`。

推荐两个注入点：

1. `@Redirect` 原方法中的唯一 `CraftingManager.findMatchingRecipe(...)` 调用。
2. `@Inject(method="onCraftMatrixChanged", at=@At("HEAD"))`，仅在选择刚变化时强制破坏旧结果等价缓存。

示意：

```java
@Redirect(
    method = "onCraftMatrixChanged",
    at = @At(
      value = "INVOKE",
      target = "Lnet/minecraft/CraftingManager;findMatchingRecipe(" +
               "Lnet/minecraft/InventoryCrafting;" +
               "Lnet/minecraft/World;" +
               "Lnet/minecraft/EntityPlayer;)" +
               "Lnet/minecraft/CraftingResult;"))
private CraftingResult polymorph$selectResult(
    CraftingManager manager,
    InventoryCrafting matrix,
    World world,
    EntityPlayer player) {
  // 无有效选择或特殊修理时调用原方法。
  // 有有效普通选择时重新验证 matches/forbidden，再返回其 CraftingResult。
}
```

选择包到达服务端后：

```java
selectedRecipe = validatedSelection;
forceResultRefresh = true;
container.onCraftMatrixChanged(container.craft_matrix);
container.detectAndSendChanges();
```

HEAD 注入：

```java
@Inject(method = "onCraftMatrixChanged", at = @At("HEAD"))
private void polymorph$invalidateEquivalentResult(
    IInventory ignored, CallbackInfo ci) {
  if (forceResultRefresh) {
    previous_crafting_result = null;
    forceResultRefresh = false;
  }
}
```

这能保证非空新结果与 `null` 不等价，从而执行：

```text
clearCrafting()
getCraftingSlot()
SlotCrafting.setInitialItemStack(...)
```

### `@Shadow` / accessor / AccessWidener

Mixin 内可直接 shadow 私有字段，不需要 AccessWidener：

```java
@Shadow private CraftingResult previous_crafting_result;
@Shadow private SlotCrafting getCraftingSlot() {
  throw new AssertionError();
}
```

推荐实现只需 shadow `previous_crafting_result`。`getCraftingSlot()` 不必调用，因为原方法会完成刷新。

若使用 accessor：

```java
@Mixin(MITEContainerCrafting.class)
public interface MITEContainerCraftingAccessor {
  @Accessor("previous_crafting_result")
  void polymorph$setPreviousCraftingResult(CraftingResult value);

  @Invoker("getCraftingSlot")
  SlotCrafting polymorph$invokeGetCraftingSlot();
}
```

若坚持 AccessWidener，条目应为：

```text
accessible field net/minecraft/MITEContainerCrafting previous_crafting_result Lnet/minecraft/CraftingResult;
accessible method net/minecraft/MITEContainerCrafting getCraftingSlot ()Lnet/minecraft/SlotCrafting;
accessible method net/minecraft/SlotCrafting setInitialItemStack (Lnet/minecraft/EntityPlayer;Lnet/minecraft/MITEContainerCrafting;)V
```

**建议不添加这些 AW 条目。** Mixin shadow/accessor 范围更小。

### 服务端校验

选择包不能信任客户端。服务端必须重新确认：

- 当前 `openContainer` 是目标 `MITEContainerCrafting`。
- `windowId` 与包一致。
- 选择的配方仍在注册表中。
- `recipe.matches(craft_matrix, world)` 为真。
- `!container.isRecipeForbidden(recipe)`。
- `recipe.getCraftingResult(matrix) != null`。
- `!container.isCraftingResultForbidden(result)`。
- 特殊修理结果保持原版优先，不允许用普通选择绕过它。

---

## 6. 客户端候选与同步架构

### `Container.detectAndSendChanges`

```text
0..12: 遍历 inventorySlots
15..45: 读取 Slot.getStack 与 inventoryItemStacks 缓存
46..51: ItemStack.areItemStacksEqual(old, current)
54..78: 不同则复制并更新缓存
79..121: 对每个 ICrafting 调 sendSlotContents(container, slot, copy)
130: return
```

`ICrafting` 只有：

```text
sendContainerAndContentsToPlayer(Container, List)
sendSlotContents(Container, int, ItemStack)
sendProgressBarUpdate(Container, int, int)
```

它没有任意候选列表同步能力。自定义候选/选择状态需要自定义包，或自行编码到 progress-bar 通道；推荐自定义包。

### 重要 MITE 特例：服务端不增量发送结果槽

`ServerPlayer.sendSlotContents`：

```text
0: aload_1
1: iload_2
2: invokevirtual Container.getSlot
5: instanceof SlotCrafting
8: ifne 38
...
22: new Packet103SetSlot
...
38: return
```

**结论：** `SlotCrafting` 会直接跳到返回。服务端的普通 `detectAndSendChanges()` 不会用 `Packet103SetSlot` 增量同步合成结果槽。

完整窗口初始化仍会发送：

```text
sendContainerAndContentsToPlayer:
4: new Packet104WindowItems
...
16: NetServerHandler.sendPacketToPlayer
```

客户端处理 `Packet103SetSlot` / `Packet104WindowItems` 时调用：

```text
EntityClientPlayerMP.openContainer.putStackInSlot(...)
EntityClientPlayerMP.openContainer.putStacksInSlots(...)
```

### 客户端会自己计算

`GuiCrafting` 构造器明确创建客户端 `ContainerWorkbench`：

```text
0: aload_0
1: new ContainerWorkbench
5: aload_1
...
11: invokespecial ContainerWorkbench.<init>
14: invokespecial InventoryEffectRenderer.<init>
```

`ContainerWorkbench` 继承 `MITEContainerCrafting`。父构造器：

```text
6: new InventoryCrafting
26: new InventoryCraftResult
37: invokevirtual createSlots
41: aload_0
42: getfield craft_matrix
45: invokevirtual onCraftMatrixChanged
```

`MITEContainerCrafting.onUpdate()` 也在非 `EntityOtherPlayerMP` 时调用：

```text
0: aload_0
1: getfield player
4: instanceof EntityOtherPlayerMP
7: ifeq 11
10: return
11: aload_0
12: aconst_null
13: invokevirtual onCraftMatrixChanged
```

**已验证结论：**

- 工作台客户端确实拥有自己的 `ContainerWorkbench`。
- 客户端容器会自行运行 `findMatchingRecipe`。
- 玩家 2x2 的 `ContainerPlayer` 同样继承该逻辑。
- 因此客户端可以用本地矩阵和本地配方表自行枚举普通候选。
- 不需要每次由服务端发送完整候选列表，前提是客户端和服务端配方注册顺序及世界相关 `matches` 状态一致。
- 服务端选中的“配方身份”不是矩阵固有状态，仍必须服务器到客户端同步，否则客户端会恢复首个匹配结果。
- 推荐网络模型：客户端本地枚举候选；C2S 发送选择请求；服务端验证；S2C 回传已接受的稳定 recipe ID/索引。矩阵变化时清除或重新验证选择。

**高严重度架构风险：** 因服务端刻意不增量发送 `SlotCrafting`，若只在服务端 redirect 而不把选中身份同步到客户端，客户端结果槽会继续显示本地首项。双方结果槽和合成过程会分叉。

**未能确认：** `IRecipe` 本身没有注册 ID API。稳定配方 ID 应由移植层建立，不能长期依赖 `getRecipeList()` 下标；其他 mod 改变注册顺序时下标可能不一致。

---

## 7. 结果槽坐标

### 玩家 2x2：`ContainerPlayer.createSlots`

```text
0: aload_0
1: new SlotCrafting
...
17: iconst_0
18: sipush 144
21: bipush 36
23: invokespecial SlotCrafting.<init>(..., III)
```

结果槽：

```text
xDisplayPosition = 144
yDisplayPosition = 36
```

### 工作台 3x3：`ContainerWorkbench.createSlots`

```text
0: aload_0
1: new SlotCrafting
...
17: iconst_0
18: bipush 124
20: bipush 35
22: invokespecial SlotCrafting.<init>(..., III)
```

结果槽：

```text
xDisplayPosition = 124
yDisplayPosition = 35
```

---

## Review Findings

- **blocker**：`MITEContainerCrafting.onCraftMatrixChanged` 只按输出栈等价性决定是否刷新。切换到相同输出的另一配方必须主动使 `previous_crafting_result` 失效。
- **blocker**：`ServerPlayer.sendSlotContents` 排除 `SlotCrafting`。仅服务端切换配方会导致客户端仍显示本地首项。
- **high**：简单遍历 recipe list 无法覆盖耐久合并、丝线/筋腱修皮甲；它们是 `CraftingManager` 内建路径且 `CraftingResult.recipe == null`。
- **high**：把 `isCraftingResultForbidden` 当作“跳过继续”与原版不等价。原版在首个匹配结果被禁止时直接返回 `null`。
- **medium**：用 recipe-list 下标作网络 ID 对 mod 注册顺序敏感。需要稳定 ID 或服务器确认后的映射。
- **low**：枚举全部配方比原版首项返回更贵，但矩阵很小，通常可通过“矩阵内容签名变化时才重算”控制成本。

## Residual Risks

- 未反汇编所有第三方 mod 注入，无法保证它们没有修改 `matches`、注册顺序或 `findMatchingRecipe`。
- `IRecipe.matches(matrix, world)` 可能读取客户端与服务端不同的世界状态。涉及此类配方时，服务端候选/选择确认是最终权威。
- 本次为只读侦查，未修改 `D:/code/polymorph_MITE/.port/05-crafting-verified.md`，由运行时按指定输出路径持久化本报告。
- 按绝对约束未运行 Gradle 构建或测试。