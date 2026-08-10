# Phase A 任务：polymorph mod 骨架与基础设施

工作目录：`D:/code/polymorph_MITE`

## 背景

这是 Minecraft 1.6.4-MITE + FishModLoader 3.4.2 + RustedIronCore 1.5.0 的 mod 移植项目。
目前项目是从模板创建的，包含 `com.example` 的示例代码，需要全部替换为 polymorph mod 骨架。

**扁平命名空间**（必须遵守）：MITE 的 jar 是扁平的。
- ✅ `net.minecraft.MITEContainerCrafting`
- ✅ `net.minecraft.GuiContainer`
- ✅ `net.minecraft.GuiScreen`
- ❌ 不要用 `net.minecraft.client.gui.GuiContainer` 等分层路径

## 你的任务

完成 Phase A：删除示例代码，建立新包结构与基础设施，确保 `./gradlew build` 通过。

---

## 步骤 1：修改构建配置

### `gradle.properties`
把以下两行：
```
maven_group=com.example
archives_base_name=modid
```
改为：
```
maven_group=com.github.postyizhan
archives_base_name=polymorph
```

### `build.gradle`
有两处需要改：
1. `accessWidenerPath = file("src/main/resources/modid.accesswidener")` → `polymorph.accesswidener`
2. `"modid" {` → `"polymorph" {`

---

## 步骤 2：替换资源文件

### 删除旧文件
- `src/main/resources/modid.accesswidener`
- `src/main/resources/modid.mixins.json`
- `src/main/resources/assets/modid/` 目录（含 icon.png）

### 创建 `src/main/resources/fml.mod.json`（覆盖旧文件）
```json
{
  "schemaVersion": 1,
  "id": "polymorph",
  "version": "${version}",
  "name": "Polymorph",
  "description": "Recipe conflict selector for MITE 1.6.4",
  "authors": [
    "postyizhan"
  ],
  "contact": {
    "sources": "https://github.com/postyizhan/polymorph-MITE"
  },
  "license": "LGPL-3.0-or-later",
  "icon": "assets/polymorph/icon.png",
  "environment": "*",
  "entrypoints": {
    "main": [
      "com.github.postyizhan.polymorph.Polymorph"
    ],
    "client": [
      "com.github.postyizhan.polymorph.PolymorphClient"
    ]
  },
  "mixins": [
    "polymorph.mixins.json"
  ],
  "depends": {
    "fishmodloader": ">=3.4.0",
    "minecraft": "1.6.4-mite",
    "java": ">=17",
    "rusted_iron_core": ">=1.3.5"
  },
  "accessWidener": "polymorph.accesswidener"
}
```

### 创建 `src/main/resources/polymorph.mixins.json`
```json
{
  "required": true,
  "package": "com.github.postyizhan.polymorph.mixin",
  "compatibilityLevel": "JAVA_17",
  "target": "DEFAULT",
  "minVersion": "0.8.3",
  "mixins": [
    "MITEContainerCraftingMixin"
  ],
  "client": [
    "GuiContainerMixin",
    "GuiScreenMixin"
  ],
  "injectors": {
    "defaultRequire": 1
  }
}
```

### 创建 `src/main/resources/polymorph.accesswidener`
```
accessWidener v1 named

# GuiContainer fields needed by SelectorRenderer static helper
accessible field  net/minecraft/GuiContainer itemRenderer Lnet/minecraft/RenderItem;
accessible field  net/minecraft/GuiScreen fontRenderer Lnet/minecraft/FontRenderer;
accessible method net/minecraft/GuiContainer drawItemStackTooltip (Lnet/minecraft/ItemStack;II)V
```

---

## 步骤 3：创建新包结构与 Java 源文件

所有文件均在 `src/main/java/com/github/postyizhan/polymorph/` 下。

### `Polymorph.java`
```java
package com.github.postyizhan.polymorph;

import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.ModResourceManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Polymorph implements ModInitializer {
    public static final String MOD_ID = "polymorph";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ModResourceManager.addResourcePackDomain(MOD_ID);
        LOGGER.info("Polymorph initialized");
    }
}
```

### `PolymorphClient.java`
```java
package com.github.postyizhan.polymorph;

import net.fabricmc.api.ClientModInitializer;

public class PolymorphClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Polymorph.LOGGER.info("Polymorph client initialized");
    }
}
```

### `mixin/MITEContainerCraftingMixin.java`
空桩，阶段 B 再实现：
```java
package com.github.postyizhan.polymorph.mixin;

import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.MITEContainerCrafting;

@Mixin(MITEContainerCrafting.class)
public abstract class MITEContainerCraftingMixin {
    // Phase B: @Redirect findMatchingRecipe
}
```

### `mixin/GuiContainerMixin.java`
TAIL inject 验证 mixin 生效，阶段 C 再充实：
```java
package com.github.postyizhan.polymorph.mixin;

import net.minecraft.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiContainer.class)
public abstract class GuiContainerMixin {

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void onDrawScreenTail(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        // Phase C: delegate to SelectorRenderer
    }
}
```

### `mixin/GuiScreenMixin.java`
空桩，阶段 C 再实现：
```java
package com.github.postyizhan.polymorph.mixin;

import net.minecraft.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GuiScreen.class)
public abstract class GuiScreenMixin {
    // Phase C: handleMouseInput HEAD for scroll wheel
}
```

---

## 步骤 4：删除旧 example 源文件

删除整个 `src/main/java/com/example/` 目录及其所有内容。

---

## 步骤 5：创建占位 icon

需要在 `src/main/resources/assets/polymorph/` 下放一个 `icon.png`。
最简单的方式：用 bash 生成一个 1x1 透明 PNG（最小合法 PNG）：

```bash
# 最小合法的 1x1 透明 PNG（base64）
mkdir -p src/main/resources/assets/polymorph
printf '\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00\x1f\x15\xc4\x89\x00\x00\x00\nIDATx\x9cc\x00\x01\x00\x00\x05\x00\x01\r\n-\xb4\x00\x00\x00\x00IEND\xaeB`\x82' > src/main/resources/assets/polymorph/icon.png
```

---

## 步骤 6：验收

```bash
cd D:/code/polymorph_MITE && ./gradlew build 2>&1
```

**验收标准**：`BUILD SUCCESSFUL`。

常见失败排查：
- `NoSuchFieldError` / accesswidener 找不到字段 → 先注释掉 accesswidener 中对应行，确认字段名后再加回来
- mixin target 找不到 → 检查类名（扁平命名空间），`net.minecraft.GuiContainer` 不是 `GuiContainer` 也不是 `net.minecraft.client.gui.GuiContainer`
- `defaultRequire: 1` 要求每个列出的 mixin 类至少有 1 个 injector → 空桩 mixin 不会有 injector 计数问题（它们本身没有 @Inject/@Redirect，所以不受 defaultRequire 约束）；真正受约束的是已有 @Inject 但 target 找不到的情况
- 如果 accesswidener 报字段/方法不存在，先用 `javap -p net.minecraft.GuiContainer` 确认字段名（jar 路径：`~/.gradle/caches/fml-loom/minecraftMaven/.../minecraft-merged-empty-intermediate-*.jar`）

如果 build 失败，诊断并修复，直到 BUILD SUCCESSFUL。

完成后输出：
1. BUILD 结果（成功/失败）
2. 创建/删除的文件列表
