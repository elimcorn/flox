# Flox v0.3.0 交付说明（阶段 2：播放、字幕、弹幕增强与 1B 欠账清零）

- **应用名称**：Flox
- **包名**：`com.flox.tv`
- **版本号**：`v0.3.0`（`versionCode = 300`）
- **交付产物**：
  1. `Flox-0.3.0-APKs-arm64-armv7.zip`（内含 `Flox-0.3.0-arm64-v8a.apk` 9.8 MB、`Flox-0.3.0-armeabi-v7a.apk` 8.4 MB，均已用正式密钥签名并通过 `apksigner` 验签）
  2. `Flox-0.3.0-source.zip`（完整可编译源码包，**严格不包含任何签名密钥或密码**）
  3. `Flox-release-signing-key.zip`（**单独交付的正式签名密钥包**，内含 `flox-release.jks` 与 `FLOX_SIGNING_KEY_INFO.txt`）
  4. `DELIVERY_NOTES_v0.3.0.md`（本交付说明）

---

## 升级安装须知（签名变更重要提醒）

- **从 v0.1.0 或 v0.2.0 升级到 v0.3.0：必须先卸载旧版本，再安装 v0.3.0，无法直接覆盖安装。**
  - 原因：v0.1.0 / v0.2.0 使用的是 Android 默认 debug 签名；v0.3.0 起已正式启用全新生成的固定发布签名密钥 `flox-release.jks`（SHA-256：`5f90a0a2dc6e06cdc8fee4c1dd0f2efe34e34a95bd9c87e49e0fca9218879297`）。Android 系统禁止不同签名的同包名 APK 覆盖安装。
- **从 v0.3.0 起升级到后续版本（v0.4.0+）：可直接覆盖安装，保留全部账号、线路、记忆与设置数据**（只要后续构建继续使用本次单独交付的 `flox-release.jks`）。

---

## 12 项需求逐条验收对照

### 一、阶段 1B 欠账清零（1–6）

1. **`leanback` 改为 `required="false"`** — **已实现**
   - 已在 `app/src/main/AndroidManifest.xml` 中设置 `<uses-feature android:name="android.software.leanback" android:required="false" />`。
   - `aapt2 dump badging` 实测确认双架构 APK 均输出 `uses-feature-not-required: name='android.software.leanback'`，同时保留 `LEANBACK_LAUNCHER` 入口。

2. **生成正式签名密钥并单独交付** — **已实现**
   - 已生成 PKCS12 正式密钥 `flox-release.jks`（RSA 2048-bit，别名 `flox_release`，有效期至 `2054-05-07`）。
   - `app/build.gradle.kts` 通过环境变量 `FLOX_KEYSTORE_PATH` / `FLOX_KEYSTORE_PASSWORD` / `FLOX_KEY_ALIAS` / `FLOX_KEY_PASSWORD` 读取，源码与仓库中不留存密钥文件或明文密码。
   - 双架构 Release APK 均已通过 `apksigner verify --print-certs` 校验，证书 SHA-256 为 `5f90a0a2dc6e06cdc8fee4c1dd0f2efe34e34a95bd9c87e49e0fca9218879297`。

3. **依赖升级至当前稳定版并跑通全部单元测试** — **已实现**
   - `gradle/libs.versions.toml` 已升级：AGP `8.9.1`、Kotlin `2.1.21`、KSP `2.1.21-2.0.1`、Compose BOM `2025.12.01`、Media3 `1.9.2`、Room `2.7.1`、Coroutines `1.10.2`、Serialization `1.8.1`、Navigation `2.9.0`、Lifecycle `2.9.0`、Activity `1.10.1`、DataStore `1.1.4`、Core-KTX `1.16.0`、TV Material `1.0.1`。
   - 执行 `./gradlew testDebugUnitTest`：**5 个测试类共 16 项单元测试全部通过（0 failures, 0 errors）**。

4. **关键请求遇 5xx（含 520）自动重试 2 次（间隔递增）+ 保留状态码；多线路故障切换扩至全部 5xx** — **已实现**
   - `core/data/.../EmbyApi.kt` 的拦截器对 Emby 关键请求（含 `PlaybackInfo`、`Items` 等）在遇到 `response.code in 500..599`（含 Cloudflare `520`）时自动重试 2 次，退避间隔递增（`600ms` → `1500ms`）；若仍失败，直接原样返回响应由 Retrofit 抛出 `HttpException`，播放页报错文案明确保留真实状态码（如 `HTTP 520`）。
   - 多线路自动故障切换触发条件同步扩展为全部 `500..599`（以及网络超时/连接异常），切换后自动在备用线路重发请求且不丢登录态。

5. **明文流量仅放行用户填写的服务器地址，取消全局放行** — **已实现（附 Android 系统机制说明）**
   - 已移除 `AndroidManifest.xml` 中的 `android:usesCleartextTraffic="true"`，接入 `res/xml/network_security_config.xml`（信任系统与用户 CA）。
   - 由于 Android 静态 XML `network_security_config.xml` 无法动态声明用户在运行时输入的任意局域网 IP / 自建域名，Flox 在应用层实现了 `CleartextAllowlist` + `ScopedCleartextInterceptor`，挂载到**全部 5 个 OkHttp 客户端**（Emby API、登录测速探测、Coil 图片加载、Media3 `EmbyRedirectHttpDataSource`、弹幕客户端）：仅允许用户已配置的 Emby 服务器线路（及其返回的 302 媒体直链目标）、用户配置的弹幕源地址以及 `localhost/127.0.0.1` 使用明文 HTTP；任何未登记主机的 `http://` 请求会被直接拦截并抛出 `IOException`（已通过 `CleartextAllowlistTest` 单测验证）。

6. **补演职员详情页** — **已实现**
   - `MediaDetailScreen` 新增横向「演职员」卡片行，点击任意演职员进入 `PersonDetailScreen`。
   - `PersonDetailScreen` 展示演职员头像、出生日期/出生地、个人简介，以及该演职员在当前媒体库中的 5 列参演/参与作品网格；点击作品可进入影片详情页，长按遥控器确认键弹出操作菜单支持直接跳转播放、收藏或标为已看。

---

### 二、阶段 2 新功能（7–12）

7. **FFmpeg 软解扩展（硬件不支持自动走软解）** — **已实现**
   - 集成 `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1`，双架构 APK 均已打包 `libffmpegJNI.so`。
   - `PlaybackSessionManager` 配置 `DefaultRenderersFactory` 开启 `EXTENSION_RENDERER_MODE_ON` 与 `setEnableDecoderFallback(true)`：硬件解码器不支持的音频（如 DTS/TrueHD/AC-3/E-AC-3/FLAC/ALAC 等）及视频编码自动回落到 FFmpeg 软解，不再直接报错或无声。

8. **libass 特效字幕（含 MKV 内封字体提取）+ PGS 图形字幕完善** — **已实现**
   - 集成 `io.github.peerless2012:ass-media:0.4.0`（内含原生 `libass.so` 与 `libasskt.so`）。
   - `PlaybackSessionManager` 通过 `DefaultExtractorsFactory().withAssMkvSupport(AssSubtitleParserFactory(assHandler), assHandler)` 接入 `AssMatroskaExtractor`，自动提取 MKV 容器内封字体附件注册给 `libass`，并在 `PlaybackScreen` 叠加 `AssSubtitleView` 按原样式渲染 ASS/SSA 特效字幕。
   - 同步在 `PlaybackScreen` 接入 Media3 `SubtitleView` 并监听 `Player.Listener.onCues`，完善 PGS 图形位图字幕及 SRT/VTT/TTML 文本字幕的完整渲染与样式控制。

9. **双字幕 + 字幕样式与延迟持久化** — **已实现**
   - 播放页右侧抽屉「双字幕/样式」支持独立选择「主字幕」（Media3 / libass）与「副字幕」（基于 `SecondarySubtitleParser` 解析 SRT/WebVTT/ASS 并在主字幕上方独立叠层显示）。
   - 支持调整并持久化：字号（`18–34 sp`）、颜色（白/黄/天蓝/浅绿）、描边样式（黑色描边/柔和阴影/半透明底框/无描边）、底部位置（`4%–18%`）以及副字幕延迟偏移（`±0.5s` / 归零，写入 DataStore 持久化；说明：主字幕延迟受限于 Media3 原生轨道时钟暂未做轨级偏移，当前延迟偏移作用于副字幕轨）。

10. **弹幕全套（dandanplay 协议）** — **已实现**
    - **多源配置**：设置页支持填写多行/逗号分隔的 dandanplay 协议弹幕源地址（默认 `https://api.dandanplay.net`），按顺序自动故障回退。
    - **自动匹配与手动纠正记忆**：优先按剧名 + 季 + 集调用 `/api/v2/match` 及 `/api/v2/search/episodes` 自动匹配；匹配不到或匹配错误时，可在播放页抽屉「弹幕」Tab 手动搜索剧名/集数并点击绑定，绑定结果（`dandanAnimeId`、`danmakuSourceUrl`）按剧集持久化，换集自动沿用。
    - **播放中实时控制与屏蔽**：支持播放中一键开关、调节密度（3/6/9/12 轨）、速度（0.8x–1.6x）、透明度（50%–100%）、字号（16–28 sp）、顶部显示区域（25%/45%/65%，严格限制在画面上方不遮挡底部字幕），以及设置页持久化屏蔽词实时过滤。
    - **流畅渲染与拖动同步**：`DanmakuOverlay` 基于 `withFrameNanos` 驱动原生 Android `Canvas` + `Paint` 绘制（避免逐帧 Compose 重组），监听 `seekVersion` 与播放时钟偏差，拖动进度条后立即清轨重索引同步。

11. **跳过片头片尾** — **已实现**
    - `EmbyRepository.getResolvedSegments` 按优先级解析：① 服务器 `/Items/{id}/MediaSegments` 接口 → ② 媒体 `Chapters` 章节名启发式识别（Intro/Opening/OP/片头、Outro/Credits/ED/片尾）→ ③ 本季手动标记（Room `SeasonSegmentEntity`）。
    - 播放页抽屉「片头片尾」Tab 支持在当前播放时间一键标记「片头开始 / 片头结束 / 片尾开始 / 片尾结束」并按季持久化。
    - 进入片头/片尾区间时自动弹出可聚焦的「跳过片头 / 跳过片尾」按钮，且支持在设置页或播放抽屉开启「自动跳过片头 / 自动跳过片尾」。

12. **选择记忆（跨集沿用）** — **已实现**
    - `PlaybackStateDatabase` 升级至 v2，按 `itemId` 与 `seriesId` 双键持久化：播放版本（`mediaSourceId`）、音轨（语言与标题）、主字幕（语言/标题/关闭状态）、副字幕（轨索引与语言）、弹幕开关与绑定源/番剧 ID。
    - 下次打开同影片或切换同一剧集的下一集时自动恢复上述全部选择。

---

## 原生库来源、版本与许可证说明

| 原生库 | Maven 坐标与版本 | 上游仓库 | 包含 `.so` 文件 | 许可证 |
| --- | --- | --- | --- | --- |
| FFmpeg 软解扩展 | `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | `https://github.com/jellyfin/jellyfin-androidx-media` | `libffmpegJNI.so` | **GPL-3.0-or-later** |
| libass 特效字幕引擎 | `io.github.peerless2012:ass-media:0.4.0` | `https://github.com/peerless2012/libass-android` | `libass.so`, `libasskt.so`, `libc++_shared.so` | **MIT**（包装层）/ **ISC**（`libass` 本体） |

完整第三方许可证列表见源码根目录 `THIRD_PARTY_LICENSES.md`。

---

## 性能与真机实测说明（如实告知）

- **冷启动耗时 / 起播耗时 / 弹幕开启时帧率**：**未实测**。
  - 原因：当前构建环境为无物理 Android TV 设备与真实 Emby 媒体服务器的 Linux 沙盒，无法采集真机冷启动毫秒数、起播耗时及 4K + 弹幕叠加下的实际渲染帧率。
  - 本次已完成的自动化校验：全部 16 项单元测试通过、R8 Release 混淆与资源裁剪编译通过、`aapt2 dump badging` 校验双架构原生库与 `leanback required=false` 通过、`apksigner verify` 正式证书验签通过。建议在你的实机 TV 盒子上配合播放页「诊断」浮层实测验证。

---

## 阶段 3 排除确认

本次严格按要求**未包含**阶段 3 功能（评分榜单、预告片、ISO 原盘、进度条缩略图预览、刷新率自动切换、配置备份恢复、应用内更新）。
