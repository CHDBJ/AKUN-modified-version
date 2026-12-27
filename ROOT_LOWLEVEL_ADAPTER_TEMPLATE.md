# Root 底层录制适配模板

当前 Root 版底层录制针对本机（Redmi 2510DRK44C / Android 16）实现，路线是：

```
Root 原生进程
  ├─ 读取 filesDir/root_rec_cfg（码率、分辨率、帧率、时长）
  ├─ /system/bin/screenrecord 分段抓屏（每段最多 179 秒，避开 AOSP 180 秒硬上限）
  ├─ 停止后 MediaExtractor + MediaMuxer 无损合并为单个 MP4
  └─ 不经过 MediaProjection，因此不弹系统录屏授权
```

## 源码位置

- `root版本/jni/src/Android_draw/draw_Gui.cpp`
  - `ReadRootRecConfig()`：读取 Java 下发的 `root_rec_cfg`
  - `ProbeRootScreenRecordHelp()`：探测系统 `screenrecord` 是否支持 `--max-fps`
  - `BeginRootSegment()`：启动单个抓屏分段
  - `UpdateRootScreenRecord()`：监控分段退出、自动续录、到时停止
  - `MergeRootMp4Segments()`：用 NDK `AMediaExtractor` / `AMediaMuxer` 合并分段；
    分段必须用 `open()` + `AMediaExtractor_setDataSourceFd()` 读取，
    Android 16 上 `AMediaExtractor_setDataSource(path)` 会返回 `-10002`（已实测）
  - `StartRootScreenRecord()` / `StopRootScreenRecord()`：
    对外入口（通过 `rec_cmd` 的 `start` / `stop` 控制）
- `root版本/app/src/main/java/com/yuanbao/imguitpl/`
  - `RecSettings.java`：设置项与 `root_rec_cfg` 写入
  - `RecordingSettingsActivity.java`：设置界面
  - `RootRecordGuardService.java`：锁屏停止录制守护（前台服务）
  - `RecordingControl.java` / `Bin.java`：命令文件和状态文件协议
- 构建：`root版本/jni/Android.mk` 已加入 `-lmediandk`；
  手工链接也必须带 `-lmediandk`。

## 换设备 / 换 Android 版本怎么改

1. **screenrecord 路径或参数不同**：改 `BeginRootSegment()` 中的
   `/system/bin/screenrecord` 与参数列表。优先保留
   `--bit-rate`、`--size`、`--time-limit`；`--max-fps` 只在探测到支持时才传。
2. **单段上限不同**：改 `segLimit`（当前 179 秒）。不要超过系统
   `screenrecord --time-limit` 的上限，否则每段会提前退出。
3. **厂商没有 screenrecord 或裁掉参数**：可只替换
   `BeginRootSegment()` / `UpdateRootScreenRecord()` 的抓屏实现，
   输出仍按 `seg_000.mp4`、`seg_001.mp4`… 写到临时目录；
   合并部分可以继续复用 `MergeRootMp4Segments()`。
4. **要换成自研 SurfaceFlinger + MediaCodec 内核**：保持以下接口不变：
   - `rec_cmd` 的 `start` / `stop` 命令
   - `rec_state` 状态文件（`1 已录秒数` / `0`）
   - 分段文件名和最终 `/sdcard/Movies/ScreenRec/AKUN_*.mp4`
   外部 Java 层就不用改。
5. **API 兼容**：当前合并代码使用 API 21 即可用的
   `AMediaExtractor` / `AMediaMuxer` / `AMediaFormat`；视频合并只处理视频轨，
   声音由 Java 侧的 `RootAudioService` 采集后与合并后的视频再混流。
   带 `FLAG_SECURE` 的窗口仍会黑屏。

## 兼容回退

首次分段立即失败且没有任何有效视频时，底层录制会自动回退到
原始分辨率、≤8 Mbps、不传 `--max-fps` 再试一次，避免因为某个
编码器不支持所选参数而整次录不了。

## 已知限制

- 分段切换时会有很短的抓屏空档（不是逐帧无缝）。
- Root 声音来源支持关闭、麦克风、系统内声音（仅 Android 10+）；麦克风与系统内声音不能同时选择。
  系统内声音每次开始录制会额外请求一次 MediaProjection 授权；麦克风只请求录音权限。
- Root 的“锁屏时停止录制”由 `RootRecordGuardService` 监听锁屏广播实现；
  仅在打开该开关并启动悬浮窗/录制时生效。
- 帧率是否可调取决于本机 `screenrecord` 是否支持 `--max-fps`；
  不支持时跟随屏幕刷新率。
