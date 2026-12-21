# Flox v0.1.0（阶段 1A：核心播放闭环）交付说明

- **版本号**：`v0.1.0`（`versionCode = 100`）
- **包名**：`com.flox.tv`
- **最低系统版本**：`minSdk 24`（Android 7.0+），`targetSdk 35`
- **构建产物**：
  - `Flox-0.1.0-arm64-v8a.apk`（64 位 Android TV / Google TV）
  - `Flox-0.1.0-armeabi-v7a.apk`（32 位老旧电视盒子）
  - `Flox-0.1.0-source.zip`（完整原创多模块源码 + GitHub Actions CI）

## 一、已实现清单（对照 v1.4 需求清单编号）

- **0.1–0.9 硬约束**：仅 Android TV + Emby；全原创代码与矢量素材；分 ABI 双包；能力运行时检测；零硬编码凭据；遥控器全程可达（兼容无菜单键）；无假数据占位。
- **1.1–1.7 技术栈与构建**：Kotlin + Jetpack Compose for TV + 单 Activity 类型安全 Navigation；Media3 ExoPlayer 1.5.0；OkHttp + Retrofit + kotlinx.serialization；Coil 双层缓存 + `onTrimMemory` 释放；Room 账号/线路库 + DataStore 设置与持久化 DeviceId；Android Keystore AES-256-GCM 凭据加密；Gradle Wrapper + GitHub Actions CI + Release R8 混淆与资源裁剪。
- **2.3-b / 2.5 / 2.8 手动登录与异常处理**：服务器地址自动补全协议/默认端口（8096/8920）并探测 `/System/Info/Public`；遥控器快捷芯片（`http://`、`https://`、`192.168.`、`:8096`、`:8920`）；`AuthenticateByName` 登录与 401 静默重登；不可达/超时/证书错误/账号密码错误均给出明确中文提示。
- **3.1 / 3.2 / 3.5 / 3.7 首页核心**：继续观看、最新电影、最新剧集并行拉取；单栏目失败独立重试；焦点卡片 150ms 防抖切换全屏背景图 + 渐变遮罩与顶部摘要；继续观看点击直达续播；骨架屏占位。
- **4.1 / 4.2 / 4.4 媒体库浏览**：展示全部可见库，不支持的库类型优雅提示不崩溃；5 列海报墙分页加载。
- **5.1 / 5.2 详情与分集**：全屏背景、海报、媒体参数标识（4K/HDR/杜比/编码/音轨/字幕）；剧集分季切换与全量分页拉取，内置第三方 Emby 服务器 `Items?ParentId=` 分集兜底。
- **6.1–6.4 / 6.7 / 6.9 / 6.11–6.15 播放核心**：运行时检测硬件解码/HDR/音频直通并构造 `DeviceProfile`；纯函数播放决策引擎（含单元测试）与 `DirectPlay -> DirectStream -> Transcode` 自动三级降级；自定义 `EmbyRedirectHttpDataSource` 支持跨协议 302 重定向、外部域名剥离 `X-Emby-Token`、403/410 过期自动重取 302 续播；强制 `SurfaceView` 保障硬件 HDR 合成；实时播放诊断面板；Sessions 播放/10 秒周期/暂停/拖动/停止上报，转码停止自动调用 `DELETE /Videos/ActiveEncodings` 释放服务端转码进程；倍速、快进快退、剧集连播下一集。
- **7.1 / 7.2 音轨与基础字幕**：内封多音轨与内封/Emby 外挂字幕播放中即时切换（不断流）。
- **11.1 / 11.2 / 11.6 / 11.9 基础设置**：账号退出/切换、缓冲三档预设、杜比视界 Profile 7 三档策略枚举、音频直通总开关与 AC-3/E-AC-3/DTS/TrueHD 分编码手动覆写、Overscan 安全区 0%–5% 微调、自动连播开关、版本与开源许可。
- **16.1–16.5 安全与清单**：Keystore 加密不落日志；最小权限集；`android.software.leanback` 与 `touchscreen=false` 声明。

## 二、未实现清单（按 v1.4 第 18 节阶段规划排期）

- **阶段 1B 计划**：扫码局域网添加（2.3-a）、谁在看与账号外观（2.2/2.6）、多线路测速与失效自动切换（2.4）、首页 SWR 缓存与栏目自定义（3.4/3.6）、筛选排序记忆/合集/收藏/全局搜索/长按菜单（4.3/4.5–4.8）、多版本选择与演职员详情（5.3/5.5）。
- **阶段 2 计划**：FFmpeg 软解扩展、libass 特效字幕（含 MKV 附件字体提取）、PGS 完善、双字幕、字幕样式调节、dandanplay 弹幕全套、跳过片头片尾、音轨/字幕/版本选择记忆。
- **阶段 3 计划**：OMDb/MDBList 评分、豆瓣榜单、预告片、TMDB 补全、跨服务器版本、ISO/BDMV 原盘（评估 libmpv）、trickplay 进度条预览图、刷新率切换、配置备份恢复、应用内更新、TV 主屏频道（API 26+）、独立进程崩溃报告。

## 三、已知问题与待实机验证项

- 本次 APK 在 Linux 无头环境完成编译、R8 混淆与 JUnit 单元测试（`ServerUrlNormalizerTest`、`PlaybackDecisionEngineTest` 全部通过），**尚未连接真实 Android TV 电视/盒子与真实 Emby 服务器进行实机播放与对比测速**。
- 与 Flow 0.10.7 的同条件速度对比数据（14.10）将在真机安装阶段 1A/1B 后实测记录并逐项优化。
