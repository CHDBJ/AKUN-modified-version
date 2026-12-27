# 音频功能参考与归属

本项目的 Root / 免 Root 音频录制与合并功能参考了以下开源项目的公开实现思路和 Android API 用法。参考项目本身的代码不随本项目分发；`InternalAudioCapture.java`、`Mp4AudioMuxer.java`、`RootAudioService.java` 等音频类由本项目按自身结构实现，并在源码注释中标明参考来源。

| 参考项目 | 许可证 | 参考内容 |
| --- | --- | --- |
| [AOSP `ScreenInternalAudioRecorder.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/screenrecord/ScreenInternalAudioRecorder.java) | Apache-2.0 | MediaProjection → AudioPlaybackCapture → AudioRecord 的系统内声音采集流程与编码管线 |
| [AOSP `ScreenRecordingMuxer.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/screenrecord/ScreenRecordingMuxer.java) | Apache-2.0 | 录制后合并音视频轨道的思路 |
| [AOSP `screenrecord.cpp`](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/cmds/screenrecord/screenrecord.cpp) | Apache-2.0 | Root 底层屏录工具的行为与参数（其本身没有音频参数） |
| [Zash60/Zrec](https://github.com/Zash60/Zrec) — `RecordingEngine.kt` | MIT | MediaProjection + VirtualDisplay + AudioPlaybackCapture + MediaCodec + MediaMuxer 的最小完整内录管线 |
| [yepgoryo/CaptureCap](https://github.com/yepgoryo/CaptureCap) — `AudioPlaybackRecorder.kt` | MIT | 系统内声音采集与录屏服务集成 |
| [IcradleInnovationsLtd/FluxRecorder](https://github.com/IcradleInnovationsLtd/FluxRecorder) — `AudioRecorder.kt`、`MediaMuxerWrapper.kt` | MIT | 麦克风/系统内声音音源选择、AAC 编码与音视频封装 |
| [goken-bit/Vex](https://github.com/goken-bit/Vex) — `PlaybackCaptureSource.kt`、`PcmMixer.kt`、`Mp4Muxer.kt` | Apache-2.0 | AudioPlaybackCapture、PCM 混音及 MP4 封装参考 |
| [hms-douglas/kapture](https://github.com/hms-douglas/kapture) — `InternalAudioRecorder.java`、`ScreenMicRecorder.java` | Apache-2.0 | 屏幕录制中的内录/麦克风采集接入参考 |
| [NoneBaiano/OpenRecorder](https://github.com/NoneBaiano/OpenRecorder) | GPL-3.0 | 仅作功能与界面设计参考；未复制其代码（GPL 与本项目 MIT 不兼容） |

参考的 Android 官方文档：

- [录制视频和音频播放内容（AudioPlaybackCapture）](https://developer.android.com/media/platform/av-capture)
- [AudioPlaybackCaptureConfiguration](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration)

以上参考项目不构成对本项目的背书。
