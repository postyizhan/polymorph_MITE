# Polymorph for MITE

配方冲突选择器，面向 **Minecraft 1.6.4 MITE**，运行于 [FishModLoader](https://minecraftistooeasy.github.io/)。

当多个配方匹配同一份工作台输入时，在结果槽旁给出候选列表，由玩家决定合成哪一个，而不是任由
配方注册顺序决定。兼容 retroEMI（软依赖，未安装时功能不受影响）。

## 上游与署名

本项目是 [Polymorph](https://github.com/illusivesoulworks/polymorph) 向 MITE 1.6.4 的移植，
参考实现为其分支 [Polymorph+](https://github.com/Aminoquiz/polymorph_plus) 的 `26.1.2` 版本。

- 原作：**Illusive Soulworks**，Copyright © 2020-2022
- Polymorph+ 分支维护：**amine (aminoquiz)**

以下内容自上游逐字节复制，版权归原作者，文件名与目录结构原样保留以便对上游 diff：

- `src/main/resources/assets/polymorph/textures/gui/sprites/` 下 6 张 GUI 贴图

移植过程中的改动（相对上游）：

- 重写渲染层以适配 1.6.4 的 `Tessellator` 与扁平命名空间，上游的 `GuiGraphics` 与 sprite 图集在此不存在
- 重写网络层，改用 Rusted Iron Core 的 `PacketReader` 注册自定义封包收发
- 候选栏宽度做了钳制，避免与 retroEMI 侧边栏重叠（上游允许溢出 GUI 边界）

## 许可

**LGPL-3.0-or-later**，与上游一致。完整条款见 [LICENSE](LICENSE)。

作为 LGPL 派生作品，本仓库保留上游版权声明，并在上方列出所做修改。

## 构建

```bash
./gradlew build
```

产物在 `build/libs/`。构建需要 JDK 17 或更高版本。
