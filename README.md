# AKUN LiquidGlass 3D 悬浮窗（Root / 免 Root）

> 本项目基于 **[jia812328/LiquidGlassFloat](https://github.com/jia812328/LiquidGlassFloat)** 的原始 **v6.8 源码**（MIT License）修改并重新编译。原始源码与版权归原作者所有；本仓库的修改、适配与发布由 **CHDBJ** 维护，不代表原作者官方版本，也不代表原作者对本次修改的认可。
>
> 原始仓库：<https://github.com/jia812328/LiquidGlassFloat>（main 分支）

## 当前版本

| 项目 | 免 Root 版 (`noroot/`) | Root 版 (`root/`) |
| --- | --- | --- |
| 当前版本 | **v4.8**（versionCode 30） | **v6.12**（versionCode 46） |
| 包名 | `com.yuanbao.imguitpl.noroot` | `com.yuanbao.imguitpl` |
| 渲染方式 | 单窗口 `TextureView` + `libakun_imgui.so` | 原生 `SurfaceControl` + `imgui-test.sh` |
| 背景模式 | 双独立 FBO 高斯模糊 | 实时手机屏幕模糊 |
| 陀螺仪 | `SensorManager` | NDK `ASensorManager` |
| `minSdk / targetSdk` | `21 / 33` | `21 / 26` |

## 下载

- 最新 APK、源码包和校验文件见 **[Releases](https://github.com/CHDBJ/AKUN-/releases)**。
- 更新内容见 [CHANGELOG.md](CHANGELOG.md)。
- Root 底层录制适配说明见 [ROOT_LOWLEVEL_ADAPTER_TEMPLATE.md](ROOT_LOWLEVEL_ADAPTER_TEMPLATE.md)。

## 本仓库相对原始源码的更新

- 桌面图标、内置壁纸、自定义壁纸/头像、录屏磁贴、长按快捷方式和 3 秒倒计时。
- 两版“录屏设置”：分辨率（原始 / 1080P / 720P / 480P）、码率（1~50 Mbps）、帧数、录制时长（不限 / 1 / 3 / 5 / 10 / 30 / 60 分钟）、锁屏时停止录制。
- 免 Root 版支持麦克风录音（默认关闭，需要录音权限），并加入编码器参数降级重试；系统内声音未启用。
- 修复免 Root 版“实时帧率”显示不准：改用真实帧间隔统计，不再使用被钳制到 `0.033s` 的动画帧间隔。
- Root 底层录制模式：先用本机 `screenrecord` 分段抓屏，再用 NDK `MediaExtractor` / `MediaMuxer` 无损合并；不经过 `MediaProjection`，不会弹系统录屏授权，可超过系统单次 3 分钟限制。
- 修复 Root 录制约 5 分钟到点没有文件的问题：合并改用文件描述符数据源（`AMediaExtractor_setDataSourceFd`）。本机用现有 5 分钟分段验证过，合并结果为 `299.95 秒 / H.264 / 1156×2510`，可正常播放。
- 灵动岛位置自定义：外观页和调节页新增“灵动岛左右”和“灵动岛上下”滑块。左右 `0~100%`（50 为居中）；上下 `-100%~100%`，0 为初始位置，负值可继续上移，正值可下移；位置会持久化保存，恢复默认会回到顶部居中。
- 兼容处理：Android 6~9 存储权限、Android 13+ 麦克风前台服务类型、Android 10+ MediaStore 保存；Root 底层参数不支持时会自动回退重试。

## 已知限制

- Root 底层模式暂不支持麦克风和系统内声音；帧率设置是否生效取决于本机 `screenrecord` 是否支持 `--max-fps`；分段切换处会有很短的抓屏空档。
- 免 Root 版每次开始录制仍需系统录屏授权；系统内声音、触摸白点和导航键点击未实现。
- 带 `FLAG_SECURE` 的页面仍会黑屏，这是系统限制。
- 测试环境为 Xiaomi Redmi 2510DRK44C / Android 16（API 36）；其他 Android 版本和机型未完整实机验证。
- 灵动岛位置等新增 UI 功能的实机验证视设备状态而定；Root 分段合并流程已在本机完成验证。

## 目录结构

```text
AKUN-/
├── README.md
├── CHANGELOG.md
├── LICENSE
├── THIRD_PARTY_NOTICES.md
├── ROOT_LOWLEVEL_ADAPTER_TEMPLATE.md
├── root/                       # Root 版源码 (Java + JNI + Android.mk)
└── noroot/                     # 免 Root 版源码 (Java + JNI + Android.mk)
```

## 编译

参考环境：**Android NDK r26d**、Android SDK Platform 35、Build-Tools 34/35、JDK 11+。Root 版原生链接需要 `-lmediandk`，已写入 `root/jni/Android.mk`。

```bash
# 免 Root 版原生库
$NDK_HOME/ndk-build -C noroot -j4

# Root 版原生存活程序
$NDK_HOME/ndk-build -C root -j4
cp root/libs/arm64-v8a/imgui-test.sh root/app/src/main/assets/imgui-test.sh
```

Java/资源先后使用 aapt2、javac、d8 编译，再打包、zipalign 4K 对齐、apksigner 签名；Root 版可参考：

```text
--version-code 46 --version-name 6.12 --min-sdk-version 21 --target-sdk-version 26
```

本仓库不包含私钥签名文件；APK 由本仓库维护者构建并发布在 Releases。

## 开源与署名

- 原始项目采用 **MIT License**，许可全文见 [LICENSE](LICENSE)。
- Dear ImGui、stb_image、LiquidGlass-Cpp 等第三方组件的来源与许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 后续加入的壁纸、头像、图标等图片素材不在此 MIT 许可范围内；如需公开再分发，请确认拥有相应授权或替换为可授权素材。
