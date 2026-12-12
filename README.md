# IR_ElectricAge

> 基于 Immersive Railroading 的电力牵引层模组。
> An electric traction layer add-on for Immersive Railroading.

---

## 中文

### 自行编译其他版本
本仓库当前针对 **Minecraft 1.21.1 / NeoForge 21.1.267**。需要其他 Minecraft 版本时，请前往你偏好的平台下载对应版本的 [NeoForged MDK](https://projects.neoforged.net/neoforged/neoforge)，在其基础上自行适配并编译；同时需要对应版本的 Immersive Railroading 作为依赖。

不会操作的话，可以让 AI（如 Trae、ChatGPT、Claude 等）帮忙适配与编译。参考教学视频：<https://www.bilibili.com/video/BV16Rjz6dE3U/>

构建命令：`./gradlew build`，产物位于 `build/libs/`。

### 简介
`IR_ElectricAge` 为 [Immersive Railroading](https://www.curseforge.com/minecraft/mc-mods/immersive-railroading) 提供电力牵引层。受电弓（EC）与超级电容（CC）机车通过 IR 的 rolling stock 标签定义，供电轨道区段按维度在服务端管理；同时为 IR 增加电气化接触网支柱、道岔开关模型，以及可左键拖拽的开关控制。

### 依赖
- Minecraft **1.21.1**
- NeoForge **21.1.267** 及以上
- Immersive Railroading **1.11.0** 及以上（硬依赖）

### 下载与安装
在本仓库的 [Releases](https://github.com/xoao-zhu-dick/Minecraft_ImmersiveRailroading_PowerAge/releases) 页面下载以下两个文件，**都放进 `.minecraft/mods/` 文件夹**：

| 文件 | 说明 |
| --- | --- |
| `irelectricage-1.0.0.jar` | 模组本体（代码） |
| `irelectricage-pack-1.0.0.zip` | **追加包示例**：包含 IR 的 3D 模型、贴图与资源定义（`assets/immersiverailroading/electricage/...`），可作为自定义模型包的起点 |

### 关于 Mojang 与 EULA
Mojang 并未强制要求 Minecraft 模组必须开源。根据 [Mojang EULA](https://mojang.com/en-us/eula)：你可以分发自己从头创作的 Mod，只要不将其出售牟利，也不分发游戏客户端或服务端的修改版（Modded Version）。本项目遵守该 EULA，源码公开于 GitHub。

### 许可 / License
本模组声明的许可为 **All Rights Reserved**（见 `gradle.properties` 中的 `mod_license`）。仓库中 NeoForged MDK 模板自带的脚手架文件保留其原始 MIT 许可，详见 [`TEMPLATE_LICENSE.txt`](./TEMPLATE_LICENSE.txt)。如需更开放的许可（如 MIT / Apache-2.0），请联系维护者。

---

## English

### Building other versions yourself
This repository targets **Minecraft 1.21.1 / NeoForge 21.1.267**. For other Minecraft versions, download the matching [NeoForged MDK](https://projects.neoforged.net/neoforged/neoforge) from the platform of your choice, adapt and build it yourself; you will also need the corresponding version of Immersive Railroading as a dependency.

If you are not sure how, you can ask an AI (e.g. Trae, ChatGPT, Claude) to help with the adaptation and build. Tutorial video (Chinese): <https://www.bilibili.com/video/BV16Rjz6dE3U/>

Build command: `./gradlew build`; artifacts are in `build/libs/`.

### About
`IR_ElectricAge` is an electric traction layer add-on for [Immersive Railroading](https://www.curseforge.com/minecraft/mc-mods/immersive-railroading). Pantograph (EC) and supercapacitor (CC) locomotives are defined through IR rolling stock tags, and powered track segments are managed per dimension on the server side. It also adds electrified catenary support poles, switch models and left-click-draggable switch controls to IR.

### Dependencies
- Minecraft **1.21.1**
- NeoForge **21.1.267** or newer
- Immersive Railroading **1.11.0** or newer (hard dependency)

### Download & Install
Download both files from the [Releases](https://github.com/xoao-zhu-dick/Minecraft_ImmersiveRailroading_PowerAge/releases) page and place **both** into your `.minecraft/mods/` folder:

| File | Description |
| --- | --- |
| `irelectricage-1.0.0.jar` | The mod itself (code) |
| `irelectricage-pack-1.0.0.zip` | **Example addon pack**: contains IR 3D models, textures and resource definitions (`assets/immersiverailroading/electricage/...`); use it as a starting point for your own model packs |

### Mojang & EULA
Mojang does not require Minecraft mods to be open source. Per the [Mojang EULA](https://mojang.com/en-us/eula): you may distribute mods you create from scratch, as long as you do not sell them for money and do not distribute modded versions of the game client or server software. This project complies with the EULA and publishes its source on GitHub.

### License
This mod is declared under **All Rights Reserved** (see `mod_license` in `gradle.properties`). The NeoForged MDK scaffolding files bundled in this repository keep their original MIT license — see [`TEMPLATE_LICENSE.txt`](./TEMPLATE_LICENSE.txt). If you want a more permissive license (e.g. MIT / Apache-2.0), please contact the maintainer.
