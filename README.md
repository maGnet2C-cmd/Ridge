# 迹野 · Ridge 1.1.0

一款以个人热力图为核心的 Android 运动日志。把跑步、骑行和徒步轨迹叠在一张地图上，按日期和运动类型筛选，看看哪些路常走、哪些地方只去过一次。

运动记录保存在手机上。可以从 Garmin Connect 同步，也可以直接导入文件。离线查看轨迹无需账号。

**Android 10+** · Java 17 · Material 3 · SQLite · 个人非商业使用

## 界面预览

| 本周运动与今日建议 | 个人热力图 | 运动详情 |
| :---: | :---: | :---: |
| ![首页显示本周距离和今日运动建议](docs/images/home.png) | ![按运动类别查看多条示例轨迹](docs/images/heatmap.png) | ![单次运动路线与数据汇总](docs/images/detail.png) |

截图来自应用的自动化测试，使用模拟记录、示例路线和测试天气。点击图片可查看大图。

## 可以做什么

- **回看常走路线**。在全屏地图上切换运动细线与热度渐变，调整配色、线宽和透明度，导出当前视图为 PNG。支持离线轨迹、深浅色街道、有字或无字底图、等高线和骑行地图。
- **回收自己的路线记忆**。「我的路段」入口只在「我的」页最上方。它会从历史轨迹中自动识别反复经过至少 3 次的路段，包括同一条路线里的重复子路段；列表默认只显示超过 1 km 的跑步路段和超过 5 km 的骑行路段（步行、徒步沿用 300 m 的识别下限），显示距离、爬升与经过次数，可重命名或隐藏。识别结果和经过记录保存在本机 SQLite，普通打开直接读取数据库；每次增量同步后会自动检查并更新路段数据。城市会自动识别，并在筛选栏最左侧提供“城市”筛选。配置 AI 后，会结合路段关键 GPS 点和附近地名自动起名（每个名称不超过 10 个字）。详情页提供带底图可交互地图、累计爬升和带年份的经过记录，点击任意经过记录可跳转到对应运动详情。「同路时光机」在运动详情里自动寻找最相似的历史路线，按里程叠加轨迹并对比配速、心率、功率和分段差异；启用 AI 时还会生成只基于对比数据的解读。
- **复盘单次训练**。全屏查看路线，比较每公里跑步分段或每 5 公里骑行分段。按原始文件提供的数据展示海拔、心率分布、功率、步频或踏频。
- **管理运动记录**。导入 FIT、GPX 或 ZIP，按文件内容去重，导出和恢复本机备份。支持佳明中国区或国际区单账号、手动增量同步、历史下载和可选的启动时自动增量同步（默认关闭）。
- **参考个人能力**。同步佳明心率分区，从骑行记录提取带日期的 FTP。首页结合近 30 天训练量和所选城市的天气，给出跑步、骑行、步行或休息建议。
- **按需启用 AI**。支持 OpenAI、Claude 和 DeepSeek。内置运动分析 Agent 根据单次运动数据与个人能力档案生成结构化短评，档案更新后自动刷新缓存，点卡片可确认重新生成。每日建议会参考近期负荷、天气和过往建议，由 AI 直接生成并避免与原建议重复；同路对比只发送对比数值，不含轨迹、日期或活动名称。每日计划的 AI 功能有单独开关。

## 第一次使用

1. 打开应用，选择「先用示例数据体验」，或从「我的 → 本机数据」导入运动文件。
2. 如需同步佳明，按账号区域创建 [中国区](https://connect.garmin.cn/app/settings/personalApiToken) 或 [国际区](https://connect.garmin.com/app/settings/personalApiToken) Personal API Key，在应用内连接。首次读取最近 3 条活动。
3. 在「我的 → 今日运动建议」选择天气城市。需要 AI 时，在「我的 → AI 运动分析」填写供应商密钥并验证。

## 构建与测试

使用 JDK 17、Android SDK 35 和 Build Tools 35.0.0。仓库包含 Gradle 8.10.2 Wrapper，首次构建需要联网下载依赖。

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

调试安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。Robolectric 测试截图输出到 `app/build/shots/`。使用 `./gradlew assembleRelease` 生成未签名发布包。自行签名后无法覆盖使用其他证书安装的版本，换包前请导出备份。

## 隐私与限制

密钥通过 Android Keystore 加密存储。导出的备份含原始位置数据，未加密，不包含密钥和 AI 总结。请妥善保管。

在线地图服务会收到请求区域和 IP，天气服务会收到搜索词或城市中心坐标。启用 AI 后，所选供应商会收到相关运动汇总、心率配置和可用的 FTP 等数据，可能产生费用；启用「我的路段」AI 命名后，还会收到路线关键 GPS 点和附近地名。附近城市与地名通过 [Photon](https://photon.komoot.io/) 查询（失败时依次使用 [Nominatim](https://nominatim.openstreetmap.org/) 和 [BigDataCloud](https://www.bigdatacloud.com/)），其中 Photon、Nominatim 基于 OpenStreetMap。运动分析与同路对比仍不会向 AI 发送活动名称、日期、原始轨迹或佳明密钥。

FTP 来自已有运动记录，可能滞后。训练建议仅供参考。应用用于查看已有运动，不录制实时 GPS。

## 项目导航

| 模块 | 主要文件 |
| --- | --- |
| 页面与交互 | [MainActivity](app/src/main/java/app/ridge/MainActivity.java) |
| 运动导入与存储 | [FilesIO](app/src/main/java/app/ridge/FilesIO.java) · [Store](app/src/main/java/app/ridge/Store.java) |
| 佳明同步与能力档案 | [Sync](app/src/main/java/app/ridge/Sync.java) · [Fitness](app/src/main/java/app/ridge/Fitness.java) |
| 地图与轨迹渲染 | [TrailView](app/src/main/java/app/ridge/TrailView.java) · [Tiles](app/src/main/java/app/ridge/Tiles.java) |
| 每日建议与 AI 分析 | [Daily](app/src/main/java/app/ridge/Daily.java) · [Coach](app/src/main/java/app/ridge/Coach.java) |
| 自动化测试 | [RidgeTest](app/src/test/java/app/ridge/RidgeTest.java) |

## 数据与服务

运动数据解析使用 [Garmin FIT SDK](https://developer.garmin.com/fit/get-the-sdk/)，同步使用 [Garmin Connect Personal API](https://developer.garmin.com/gc-developer-program/personal/swagger-docs/)。地图数据及样式来源包括 [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright)、[OpenFreeMap](https://openfreemap.org/)、[OpenMapTiles](https://openmaptiles.org/)、[OpenTopoMap](https://opentopomap.org/) 和 [CyclOSM](https://www.cyclosm.org/)。轨迹显示参考 [Dérive](https://github.com/erik/derive)。天气与城市搜索来自 [Open-Meteo](https://open-meteo.com/)；路段 AI 命名的附近地名来自 [Photon](https://photon.komoot.io/)（备用 [Nominatim](https://nominatim.openstreetmap.org/)），基于 OpenStreetMap 数据。各项服务和数据适用其各自的许可及使用条款。
