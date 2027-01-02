<p align="center">
  <img src="docs/assets/hero-banner.png" alt="Google 相册位置地图模块 — Photos Location Map" width="100%">
</p>

# Google 相册位置地图模块

**Photos Location Map** · 给最新版 Google 相册使用的 LSPosed / Vector 位置地图模块

**简体中文** | [English](README_EN.md)

> [!IMPORTANT]
> **适配范围：本项目仅针对最新版本的 Google 相册。** 模块的每个新版本都会在发布说明中明确写出该版本适配的 Google 相册版本。
>
> **当前版本 v1.3.0 适配：** Google 相册 **8.4.0.1038368332**（versionCode `52841751`）。

> 封面和下方模式图是用高德实际瓦片制作的示意图，不是手机截图；图上的圆形标记为装饰性示意。

如在使用过程中遇到问题请提交至 [Issues](https://github.com/MyYJH/Google_Photos-amap/issues)。

## 项目简介

这是一个实验性的 **LSPosed / Vector 模块**。它在 Google 相册的地图界面上叠加高德地图瓦片，并重新绘制由 Google 相册提供的照片标记，让原本无法加载的 Google 地图区域改用高德地图显示。

- 不修改 Google 相册 APK、账号、照片或备份。
- 不替换 Play Services；只是通过 Hook 读取原地图的相机、标记和模式状态。
- 不需要高德开放平台 API Key。
- 仅适配 **Google 相册最新版本**；当前验证版本为 **8.4.0.1038368332**。

> [!NOTE]
> 本模块替换的是**地图显示**，不是把 Google Maps SDK 整体换成高德 Android SDK。Google 相册内部的 `GoogleMap` / `Marker` 是经过混淆的私有实现，直接替换成高德 SDK 会造成大量 API 失配；当前方案保留了原控件的相机、手势与 Google 相册数据回调，只替换实际绘制的地图和照片点。这是一个可运行的折中方案。

## 功能

### 地点地图页

- 在高德 2x 高清道路地图上，再叠一层高德透明注记层，显示城市、区县、道路名和 POI。
- 重新绘制 Google 相册的照片标记：普通点、选中照片的缩略图标记、照片聚类的显示逻辑都保留可见。
- 经纬度从 Google 相册使用的 WGS-84 转换为高德的 GCJ-02，使照片点和国内高德地图对齐。
- 保留原地图手势：平移、双指缩放、旋转等；地图跟随原地图相机的中心、缩放和方位角。
- 自动跟随 Google 相册顶部 `⋯ → 地图图层` 的默认 / 卫星 / 地形切换。

### 三种地图模式

![三种地图模式：默认、卫星、地形](docs/assets/modes.jpg)

| 模式 | 实现 |
| --- | --- |
| **默认** | 高德 2x 高清道路瓦片（无文字）+ 高德 1x 透明路网/注记层 |
| **卫星** | 高德卫星影像 + 高德透明路网/注记层 |
| **地形** | 高德道路地图 + Esri `World_Shaded_Relief` 山体阴影（50% 透明）+ 高德注记层 |

高德公开栅格瓦片没有独立的地形图源，因此地形模式使用 Esri 全球山体阴影叠加在高德地图上实现地形观感。地形模式左下角会标注 `高德地图 · 地形阴影 © Esri`；当 `server.arcgisonline.com` 无法访问时，会退化显示高德道路地图，不会影响基本使用。

### 其他

- **无需 API Key**：直接请求高德地图瓦片服务，不依赖高德开放平台控制台。
- **节省地图流量**：接管地图后，底层 GoogleMap 会被切到 `MAP_TYPE_NONE`，让 Google 不再加载地图瓦片；相机、手势、照片标记和 Google 相册自身的数据请求仍继续工作。
- **启动后即可使用**：安装、启用作用域并强行停止 Google 相册后生效；无需清除 Google 相册数据。
- **不写入 Google 相册数据**：模块只读地图状态并在视图上叠加绘制。

## 安装与启用

**环境要求**

- 支持 **libxposed API 102** 的 LSPosed / Vector 框架。已在 **Vector v2.2** 上验证。
- **固定作用域**：模块在 `META-INF/xposed/scope.list` 中只声明 `com.google.android.apps.photos`，并设置 `staticScope=true`；LSPosed / Vector 管理器中作用域固定为 Google 相册。
- 当前仅适配 **Google 相册 8.4.0.1038368332**（versionCode `52841751`）。
- 建议在 Android 17 / API 37 设备上使用；其他系统版本未经验证。

**步骤**

1. 从 [Releases](https://github.com/MyYJH/Google_Photos-amap/releases/latest) 下载并安装最新 APK。
2. 打开 **LSPosed / Vector 管理器 → 模块**，启用「Google 相册位置地图」。
3. 作用域无需手动勾选：模块已通过 `staticScope` 固定为 **Google 相册**：`com.google.android.apps.photos`。
4. 在系统应用信息中 **强行停止** Google 相册，然后重新打开。
5. 进入：**合集 → 位置 → 你的地图**。地图加载后即可看到高德地图。
6. 查看照片详情页时，带位置的照片卡片也会显示高德地图。

> 已安装本模块早期版本的用户可以直接覆盖安装后续版本；正式 Release 使用同一测试签名密钥。自己从源码构建时如果没有设置签名密钥，会使用临时生成的密钥，此时可能需要先卸载旧版再安装。

## 排查

先确认模块已注入 Google 相册进程：

```powershell
adb logcat -d -s PhotosAMap:I | Select-Object -Last 120
```

正常时，地点地图页会出现：

```text
PhotosAMap: loaded Google Photos process; targetVersionCode=52841751
PhotosAMap: hooks installed
PhotosAMap: GoogleMap wrapper created -> state@...
PhotosAMap: AMap overlay attached: ...
```

照片详情页还会出现：

```text
PhotosAMap: photo-detail MapView hook installed
PhotosAMap: GoogleMap wrapper created -> state@...
PhotosAMap: first marker captured; state@...
PhotosAMap: photo-detail AMap overlay attached: ...
```

常见情况：

- **没有 `hooks installed`**：模块未启用、作用域没有勾选 Google 相册，或启用后没有强行停止 Google 相册。
- **有 `hooks installed`，但没有 `GoogleMap wrapper created`**：当前打开的页面没有创建地图对象，或者 Google 相册版本不是适配版本。
- **地图页正常、但详情页仍显示原样**：确认使用的是 v1.3.0 或更新版本，并查看是否有 `photo-detail MapView hook installed`。
- **地图是浅色底，但瓦片缺失**：首次打开需要逐块下载，等几秒；确认设备能访问 `*.is.autonavi.com`。
- **地形模式没有山体阴影**：检查设备是否能访问 `server.arcgisonline.com`；不能访问时会显示普通高德道路图。
- **模块完全没有加载**：请确认 Vector 日志中是否出现 `Failed to load class ...HookEntry`；如出现，开启 LSPosed/Vector 日志并附上异常堆栈。

## 实现说明

本模块针对精确适配的 Google 相册版本安装 Hook。当前版本的混淆类名和调用关系如下（仅用于说明实现）：

模块使用现代 **libxposed API 102**；`META-INF/xposed/module.prop` 声明 `staticScope=true`，`META-INF/xposed/scope.list` 只包含 Google 相册，因此 LSPosed / Vector 管理器中该模块的作用域是固定的，不能再选其他应用。

```text
MapExploreActivity
 └─ MapExploreFragment (Laoag)
     ├─ SupportMapFragment → 地图就绪回调 → byag（GoogleMap 的混淆包装）
     ├─ byag.a()  → CameraPosition
     ├─ byag.b(bybh) → bybg（添加 Marker）
     ├─ bybg.f(LatLng) → 更新 Marker 位置
     ├─ bybg.j(bxbj) → 更新 Marker 图标
     ├─ bybg.d() → 移除 Marker
     └─ byag.c() → 清空地图
```

照片详情页：

```text
LocalPhotosActivity（照片查看器）
 └─ 详情 RecyclerView
     ├─ com.google.android.gms.maps.MapView (photos_mediadetails_location_map_view)
     │   └─ com.google.maps.api.android.lib6.lite.m（Maps Lite Mode 渲染器）
     └─ 位置卡片、“在地图中打开”

MapView.a(byam) → 包装 byam 回调 → 捕获 byag
→ 按照 MapView 绑定对应的 MapState → 添加高德覆盖画布
```

`MapOverlay` 在 Google 的渲染器上方绘制一块透明覆盖层，读取 `byag.a()` 的相机信息，在本地换算坐标并请求高德瓦片。触摸事件不消费，继续交给原 Google 地图处理；因此 Google 相册自身的照片网格、标记点击和数据加载逻辑不受影响。

为了让地图被高德接管后不再继续请求 Google 地图瓦片，模块会把 `byag.e(...)` 的“地图类型”调用改写成 `0`（`GoogleMap.MAP_TYPE_NONE`），并对没有主动调用 `e(int)` 的 MapView（例如照片详情页）在相机就绪后补设一次 `MAP_TYPE_NONE`。相机、手势、标记和相机事件仍由原 `GoogleMap` 对象处理。

主要源文件：

| 文件 | 作用 |
| --- | --- |
| `HookEntry.java` | Xposed 入口；定位混淆类、安装 Hook、绑定多个 MapView |
| `MapOverlay.java` | 高德瓦片、注记和地形阴影的下载/缓存与绘制；照片点绘制 |
| `MapRegistry.java` | 按 `byag` / `bybg` 对象保存相机、标记、MapView 绑定状态 |
| `Geo.java` | WGS-84 → GCJ-02 坐标转换 |
| `IconUtil.java` | 捕获原 Marker 图标 |
| `SettingsActivity.java` | 模块安装说明页 |

## 已知限制

- **仅支持最新版 Google 相册**：当前只对 **8.4.0.1038368332** 的混淆类名和布局做了适配；Google 相册升级后可能需要重新分析并发布模块新版本。
- **这是地图覆盖，不是完整的高德 Android SDK 替换**。原地图控件仍在底层负责相机、手势和 Google 相册数据回调。
- 省流量优化停止的是 Google 地图瓦片加载；Google 相册用于照片、标记和账号的数据请求仍会照常联网，因此不能视为完全断网。
- 照片标记点击仍由底层 Google 地图命中。GCJ-02 纠偏后，点击位置可能和视觉位置略有偏差；可以通过照片列表选择照片。
- 高德瓦片最多使用 18 级；更高缩放会把 18 级瓦片放大，可能略糊。
- 默认模式的注记来自高德 1x 透明路网图块（高德 2x 图块本身不带文字），在画布上放大，文字可读但不如原生 2x 文字锐利。
- 地形阴影来自 Esri，不是高德自己的地形数据，并且依赖网络访问 `server.arcgisonline.com`。
- 路线规划、地点搜索不在本模块范围内。
- 高德国内标准道路地图在境外、港澳台等区域的覆盖有限。
- 仅针对 Android 17 验证；其他 Android 版本未测试。
- 本项目与 Google、高德、Esri 均无关联，不是其官方产品。

## 从源码构建

GitHub Actions 会自动执行 [`scripts/build-apk.sh`](scripts/build-apk.sh)，并上传 APK Artifact。

```bash
# 需要 JDK 17 + Android SDK（build-tools 提供 aapt2、d8、zipalign、apksigner）
bash scripts/build-apk.sh
# 输出：dist/photos-amap-lsposed-v1.3.0.apk
```

构建只依赖 Android SDK 自带工具、JDK 和仓库内的 `libs/libxposed-api-102.jar`，不使用 Gradle 联网下载插件。

**签名说明：** 官方 Release 使用固定的项目签名密钥签名，密钥不在仓库中；GitHub Actions 通过仓库 Secret `SIGNING_KEYSTORE_BASE64` 在构建时解码使用。没有配置该 Secret 时（例如 fork 或本地构建），构建脚本会临时生成一个密钥，产出的 APK 可安装，但签名与官方 Release 不同。

## 网络请求与声明

- 高德地图、注记和卫星瓦片会发送到 `*.is.autonavi.com` 与 `*.autonavi.com`；地形模式还会请求 `server.arcgisonline.com`。这些请求会暴露当前浏览的大致地图区域。
- Google 相册内的照片、账号、备份数据仍由 Google 相册处理；本模块不收集、不上传、不保存这些数据。
- 本模块不是 Google 或高德官方产品。Google、Google 相册、高德地图、Esri 的名称与商标归其各自权利人所有。
- 使用高德瓦片、Esri 服务和本项目时，请自行遵守相应服务条款及当地法律。

## 致谢

- [GCJFIX](https://github.com/chnzzy/GCJFIX)：为本项目中 Google 相册照片坐标与国内地图坐标对齐的思路提供了参考。
- [reseam-photos-patches](https://github.com/onec526/reseam-photos-patches)：其 Google 相册地图兼容性工作帮助厘清了地图覆盖层的实现方向。
- 感谢 LSPosed、Vector、Android 和高德地图相关开源与地图服务的作者。

## 已验证设备

- **已测试机型：** Google Pixel 10 Pro
- **Android Build 号：** `CP4A.261105.040.A1`
