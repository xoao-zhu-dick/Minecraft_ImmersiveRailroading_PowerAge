# 接触网标记同步 + 架线杆朝向修复

## Context

两个问题：

1. **接触网高度修改后右键轨道视觉不更新；更新 jar 后标记看起来丢失。**
   根因：服务端 `TrackMarkerSavedData`（每维度持久化）是唯一权威数据，但客户端 `ClientTrackMarkerCache` 只由本地右键“乐观写入”，**没有任何服务端→客户端同步**（代码里就是 TODO）。因此：
   * 客户端物品 NBT 高度一旦与服务端不一致，右键后客户端按旧高度重绘；
   * 重启 / 换 jar 后客户端缓存为空，轨道看起来“没数据”（服务端数据其实还在）。

2. **架线杆要朝向最近接触网节点；同距离时按玩家视线方向决定；`base` 贴柱、`pose` 对准节点。**
   现状：`CatenaryPoleItem` 取排序后的第一个节点（无同距离二次判定）；`SupportAssemblyRenderer` 不旋转、只把杆挂在柱顶；jar 内 `stick/pole` 的 OBJ 还是**旧版**（无 `o base` / `o pose`），而 `models/obj` 下是新版（含这两个对象）。已在资源目录确认：`cable1` / `circuit1` 新旧一致，只有两根 pole 模型不同。

用户已确认：采用「base 贴柱 + pose 精确对准节点（沿杆长拉伸）」；用 `models/obj` 的新 pole 模型覆盖 jar 内旧模型。

***

## Part 1 — 接触网标记服务端→客户端同步

### 新增 `track/TrackMarkerSync.java`（common）

* `Payload(boolean replace, List<Entry> entries) implements CustomPacketPayload`
  * `Entry(BlockPos pos, String trackType, String catenaryId, float height)`；`trackType == "ORIGINAL"` 表示删除。
  * `TYPE = new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(MODID, "track_markers"))`
  * `STREAM_CODEC = StreamCodec.of(...)`，手写 `write/read`（`writeBoolean` / `writeVarInt` / `writeBlockPos` / `writeUtf` / `writeFloat`）。
* `registerPayloads(RegisterPayloadHandlersEvent event)`：
  `event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (payload, ctx) -> ctx.enqueueWork(() -> ClientTrackMarkerCache.accept(payload)));`
  （`ClientTrackMarkerCache` 没有引用任何客户端专属类，专用服务端加载也安全；同时注册可保证服务端有 codec 可编码。）
* `sendFull(ServerPlayer)`：取 `TrackMarkerSavedData.get(level).snapshot()`，`replace=true`，`PacketDistributor.sendToPlayer`。
* `broadcast(ServerLevel, BlockPos, TrackMarker or null)`：单条增量，`replace=false`，`PacketDistributor.sendToPlayersInDimension`。
* 事件处理：
  * `PlayerLoggedInEvent` → `sendFull`
  * `PlayerChangedDimensionEvent` → `sendFull`（新维度）
  * `PlayerRespawnEvent` → `sendFull`

### 修改

* `IRElectricAge` 构造器：
  * `modEventBus.addListener(TrackMarkerSync::registerPayloads);`
  * `NeoForge.EVENT_BUS.addListener(...)` 注册上面三个玩家事件。
* `track/TrackMarkerManager`：
  * `applyMarker` / `setElectrified` 真正改变数据后调用 `TrackMarkerSync.broadcast(...)`（删除时传 `null`）。
  * 新增 `snapshot(ServerLevel)` 转发 `TrackMarkerSavedData.snapshot()`。
* `item/CatenaryWrenchItem.useOn`：删除客户端 `ClientTrackMarkerCache.apply(...)` 乐观分支（去掉对应 import），只保留服务端 `applyMarker`；视觉完全由同步包驱动。
* `client/ClientTrackMarkerCache`：
  * 删除 `apply(BlockPos, WrenchSettings)`（不再使用）。
  * 新增 `accept(TrackMarkerSync.Payload)`：`replace` 时先 `clear()`；`ORIGINAL` 删除，否则写入 `TrackMarker`。

效果：右键后服务端立即广播 → `CatenaryRenderer` 的 `CachedGeometry` 因 marker 不等而重建；登录/换维度/重生/换 jar 后由全量快照恢复，不再“丢数据”。

***

## Part 2 — 最近节点选择 + 架线杆 base/pose 定位

### 2.1 节点选择（服务端 + 客户端共用）

`support/WireNodeFinder`：

* 现有 `find(ServerLevel, BlockPos)` 改为调用核心 `find(Level, BlockPos, Map<BlockPos, TrackMarker>)`（`WireGeometry.buildPaths` 本就接受 `Level`）。
* 新增 `nearest(List<Candidate>, Vec3 look)`：
  * 最近距离 `d0`；把所有 `distance <= d0 + 0.05` 的候选视为“同距离”；
  * 用 `look` 的水平分量（`x,z`；长度过小则退化为最近）与候选水平方向做点积，取最大者；
  * 无候选返回 `null`。
* 新增便捷方法 `nearest(Level, BlockPos, Map<...>, Vec3 look)`。

调用点：

* `item/CatenaryPoleItem.place`：`WireNodeFinder.nearest(WireNodeFinder.find(level, anchor), player.getLookAngle())`。
* `client/SupportGhostRenderer`：用 `ClientTrackMarkerCache.snapshot()` + `player.getLookAngle()` 找同一个节点，让预览与真实放置一致。

### 2.2 OBJ 锚点解析

`client/ObjModelRenderer`：

* `parseObj` 记录 `o` 对象名：
  * `o base`：记下 `baseStart`；遇到 `o pose` 时记下 `baseEnd`；
  * `o pose` 后的第一个 `v` 记为 `poseIndex`。
* `finishMesh` 增加这三个索引参数，并在整体居中/落底偏移后计算：
  * `base` 点 = base 顶点中 `minZ` 面（容差 1e-3）的质心；
  * `pose` 点 = 该顶点偏移后的坐标；
  * `radius = max(sizeX, sizeZ) / 2`。
  * 存入 `Mesh`；MQO 或无命名对象时标记为无效。
* 新增 public API：
  * `public static Anchor anchor(String modelPath)`（`record Anchor(baseX/baseY/baseZ, poseX/poseY/poseZ, radius)`，无锚点返回 `null`）
  * `public static float horizontalRadius(String modelPath)`

### 2.3 组装渲染

`client/SupportAssemblyRenderer`：

* `render(...)` 增加参数 `Vec3 nodeLocal`（相对渲染原点；可为 `null`）。
* 柱子（pole）仍按 0 偏移绘制；`columnRadius = ObjModelRenderer.horizontalRadius(pole.model()) * pole.scale()`。
* 每根 rod：
  * 若 `nodeLocal != null` 且 `anchor(rod.model()) != null` → 按下列变换绘制：
    * 设缩放 `s = rod.scale()`；`B=(base*s)`，`P=(pose*s)`；
    * 节点水平距离 `h`、水平单位方向 `u`；
    * `base` 目标点 `B' = (u.x*radius, nodeLocal.y + (B.y - P.y), u.z*radius)`；
    * `scaleZ = (h - radius) / (P.z - B.z)`（clamp 到 `[0.05, 64]`）；
    * `yaw = atan2(u.x, u.z)`；
    * 变换顺序：`translate(B')` → `mulPose(Axis.YP.rotation(yaw))` → `scale(1,1,scaleZ)` → `scale(s,s,s)` → `translate(-baseX,-baseY,-baseZ)` → `renderWorld(...)`。
    * 这样 `base` 根部面贴在柱侧、`pose` 顶点精确落在节点，且只做水平转向 + 沿杆长拉伸。
  * 否则退回现有逻辑（`mastTop - maxY * scale` 挂柱顶）。
* `client/SupportPoleRenderer`：`nodeLocal = pole.node() - pos`（`node` 无效时传 `null`），传给 `render`。
* `client/SupportGhostRenderer`：按 2.1 求节点后传 `node - anchor`。

### 2.4 模型资源

* 用 `models/obj/pole_n_1.obj`、`pole_p_1.obj`、对应 `.mtl` 覆盖
  `src/main/resources/assets/immersiverailroading/electricage/stick/pole/` 下的旧文件。
* 把两个 mtl 的 `map_Kd` 从绝对路径改为 `jiaxiangan.png`（同目录已有该贴图）。
* `cable1` / `circuit1` / `wire_h_1` 不动（已验证几何一致）。

***

## 关键文件

* 新增：`src/main/java/com/xoao/electricage/track/TrackMarkerSync.java`
* 修改：
  * `IRElectricAge.java`
  * `track/TrackMarkerManager.java`
  * `item/CatenaryWrenchItem.java`
  * `client/ClientTrackMarkerCache.java`
  * `support/WireNodeFinder.java`
  * `client/ObjModelRenderer.java`
  * `client/SupportAssemblyRenderer.java`
  * `client/SupportPoleRenderer.java`
  * `client/SupportGhostRenderer.java`
  * `resources/.../stick/pole/pole_n_1.obj|mtl`、`pole_p_1.obj|mtl`

## 验证

1. `cd build\tmp\manual; javac "@javac.args"`（无编译错误）。
2. `powershell -ExecutionPolicy Bypass -File .\package.ps1` 生成 `build\libs\irelectricage-1.0.0.jar`。
3. **完全重启游戏/服务器**（有类改动，不能热换）。
4. 功能检查：
   * 用扳手改高度后右键轨道：电线立刻变化（无需重登）。
   * 重进世界 / 重开服务器 / 换 jar：原有接触网仍在。
   * 换维度后只显示当前维度标记。
   * 在轨道旁放架线杆：杆的根部贴柱、末端 pose 对准最近节点；两侧节点等距时，人朝哪边看就选哪边。
   * 手持工具时预览与实际放置姿态一致。
