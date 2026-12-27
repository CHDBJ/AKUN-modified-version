# 更新说明

> 本仓库基于 **[jia812328/LiquidGlassFloat](https://github.com/jia812328/LiquidGlassFloat)** 的原始源码（v6.8 源码包，MIT License）继续开发与适配，原始项目的代码与版权归原作者所有。本次更新是在原始源码基础上新增功能、修复问题并重新编译，未替换原项目的开源许可与署名。
>
> 原始源码仓库：<https://github.com/jia812328/LiquidGlassFloat>（main 分支，v6.8 起始）
>
> 本仓库：<https://github.com/CHDBJ/AKUN->

## Root 版 v6.14（versionCode 48）

**相对 v6.8 原始源码的累计更新**

- 桌面图标、内置壁纸、自定义壁纸/头像、录屏磁贴、长按快捷方式和 3 秒倒计时。
- 主界面新增“打开录制文件”入口：优先打开 `Movies/ScreenRec` 最新视频，找不到时打开录制文件夹。Root 关闭声音录制完成后也会触发媒体扫描，方便新文件被索引。
- 新增“录屏设置”：分辨率（原始/1080P/720P/480P）、码率（1~50 Mbps）、帧数、录制时长（不限/1/3/5/10/30/60 分钟）、锁屏时停止录制。
- 录屏“声音来源”新增：关闭、麦克风、系统内声音（Android 10+）。Root 底层录屏在声音开启时仍保留 `screenrecord` 分段抓屏，并在应用侧采集声音后与视频合并，再保存到 `Movies/ScreenRec`。
- Root 麦克风模式：通过 `RECORD_AUDIO` 权限 + 前台服务录制 AAC 音频；关闭声音时仍然不请求系统录屏授权。
- Root 系统内声音模式：按确认方案，每次开始录制会额外请求一次系统 MediaProjection 授权，用它采集其他应用播放的媒体声音；部分应用可拒绝被录，DRM/通话等受保护音频可能录不到。麦克风与系统内声音不能同时选择。
- Root 有声音录制时，分段合并会保留分段之间的实际时间空档，音频时间轴按首次视频开始时间对齐并裁到视频时长；没有声音时维持原来的分段顺延合并。
- Root 底层录制模式：使用本机 `/system/bin/screenrecord` 分段抓屏（每段约 179 秒），停止后用 NDK `MediaExtractor` + `MediaMuxer` 无损合并，超过系统单次 3 分钟上限；不经过 `MediaProjection`，不会弹出系统录屏授权。参数不支持时会自动降级重试。
- **修复 5 分钟到点没有保存文件**：NDK 读取分段时改用文件描述符数据源（`AMediaExtractor_setDataSourceFd`），解决路径方式读取返回错误的问题。已用现有 5 分钟分段验证：合并产物为 `H.264 / 1156×2510`、时长约 `299.95 秒`、可正常播放。
- 灵动岛位置自定义：外观页/调节页新增“灵动岛左右”（0~100%，50% 为居中）与“灵动岛上下”滑块；上下以初始位置为 0，负值可继续上移到屏幕顶部，正值可下移。位置保存到配置文件，恢复默认会回到顶部居中；菜单展开位置和触摸热区会跟随新位置。
- 修正灵动岛上下范围：初始位置不再被当成最顶端，现在默认位置上方仍有可调空间，同时保留足够的下移距离。
- 已知限制：麦克风与系统内声音不能同时选择；系统内声音仅 Android 10+ 且可能需要额外授权；帧率设置是否生效取决于系统 `screenrecord` 是否支持 `--max-fps`；分段切换处会有很短的抓屏空档；`FLAG_SECURE` 页面仍会黑屏。

## 免 Root 版 v4.10（versionCode 32）

**相对 v4.4 原始源码的累计更新**

- 桌面图标、内置壁纸、自定义壁纸/头像、录屏磁贴、长按快捷方式和 3 秒倒计时。
- 主界面新增“打开录制文件”入口：优先打开 `Movies/ScreenRec` 最新视频，找不到时打开录制文件夹。
- 修复“实时帧率”显示不准：界面不再用被钳制到 `0.033s` 的动画帧间隔计算 FPS，改为单独统计真实帧间隔并平滑显示。
- 新增“录屏设置”：分辨率、码率、帧数、录制时长、锁屏时停止录制；声音来源支持关闭、麦克风、系统内声音（Android 10+）。
- 系统内声音复用现有 MediaProjection 录屏授权：通过 `AudioPlaybackCapture` + `AudioRecord` 采集其他应用播放的媒体声音并编码 AAC，录制结束后与视频合并，再通过 MediaStore 保存到 `Movies/ScreenRec`；合并失败时回退保存无声视频。部分应用可能拒绝被录，DRM/通话等受保护音频可能录不到；麦克风与系统内声音不能同时选择。
- 录屏引擎携带编码器降级重试：高帧率或非标准分辨率不被支持时，会自动回退到 30fps、原始分辨率和较低码率，避免直接启动失败。
- 兼容处理：Android 6~9 的存储权限流程、Android 13+ 通知/麦克风前台服务类型、Android 10+ MediaStore 保存。
- 灵动岛位置自定义：与 Root 版相同的左右/上下滑块和持久化；初始位置上方仍可继续上移，下方可下移。
- 已知限制：系统内声音仅 Android 10+，且受应用 opt-out / 受保护音频限制；触摸白点和导航键点击未实现；每次开始录制仍需系统录屏授权；`FLAG_SECURE` 页面仍会黑屏。

## 本次资产

- `LiquidGlass-Root-v6.14.apk`
- `LiquidGlass-NoRoot-v4.10.apk`
- `AKUN-LiquidGlass-3D-FloatingMenu-v6.14.zip`：完整源码包（root/、noroot/ 与文档）
- `ROOT_LOWLEVEL_ADAPTER_TEMPLATE.md`：Root 底层录制适配说明与模板
- `README.md`：仓库说明
- `AUDIO_REFERENCES.md`：音频功能参考项目、许可证与归属说明
- `LICENSE` / `THIRD_PARTY_NOTICES.md`（原项目与第三方组件许可声明）
- `SHA256SUMS.txt`

## 构建与兼容性

- 目标设备：已验证环境为 Xiaomi Redmi 2510DRK44C / Android 16（API 36）；Root 底层录制分段合并流程已在本机验证。
- 灵动岛位置新范围：上下滑块 -100%~100%，0 为初始位置；左右 0~100%，50 为居中。
- Root 版：minSdk 21 / targetSdk 26；免 Root 版：minSdk 21 / targetSdk 33。
- 免 Root 版仍需系统录屏授权；两版均未在旧 Android 版本上做完整实机验证。
- 两版新增的系统内声音依赖 Android 10+ `AudioPlaybackCapture`；Root 系统内声音会额外请求 MediaProjection 授权用于采集声音，Root 麦克风模式不请求该授权。
