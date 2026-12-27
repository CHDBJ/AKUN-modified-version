package com.yuanbao.imguitpl.noroot;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.util.Log;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Remuxes a video-only MP4 with a separately captured AAC track.
 *
 * Design reference (not copied verbatim):
 * - AOSP SystemUI ScreenRecordingMuxer.java (Apache-2.0)
 * - IcradleInnovationsLtd/FluxRecorder MediaMuxerWrapper.kt (MIT)
 * - NoneBaiano/OpenRecorder RecordingMuxer.java (GPL-3.0, design reference only)
 * See THIRD_PARTY_NOTICES.md.
 */
public final class Mp4AudioMuxer {
    private static final String TAG = "AKUN_MUX";
    private static final int VIDEO_BUFFER_BYTES = 8 * 1024 * 1024;

    private Mp4AudioMuxer() {}

    /**
     * @param videoStartMs wall-clock time when the first video frame timeline was started
     * @param audioStartMs wall-clock time when the audio capture timeline was started
     */
    public static boolean mux(File video, File audio, File output,
                              long videoStartMs, long audioStartMs) {
        if (video == null || audio == null || output == null
                || !video.exists() || video.length() == 0
                || !audio.exists() || audio.length() == 0) {
            return false;
        }
        MediaExtractor videoEx = null;
        MediaExtractor audioEx = null;
        MediaMuxer muxer = null;
        boolean success = false;
        try {
            videoEx = new MediaExtractor();
            videoEx.setDataSource(video.getAbsolutePath());
            int videoTrack = findTrack(videoEx, "video/");
            if (videoTrack < 0) return false;
            videoEx.selectTrack(videoTrack);
            MediaFormat videoFormat = videoEx.getTrackFormat(videoTrack);

            audioEx = new MediaExtractor();
            audioEx.setDataSource(audio.getAbsolutePath());
            int audioTrack = findTrack(audioEx, "audio/");
            if (audioTrack < 0) return false;
            audioEx.selectTrack(audioTrack);
            MediaFormat audioFormat = audioEx.getTrackFormat(audioTrack);

            if (output.exists() && !output.delete()) {
                Log.w(TAG, "cannot replace old output " + output);
                return false;
            }
            muxer = new MediaMuxer(output.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(videoFormat);
            int outAudio = muxer.addTrack(audioFormat);
            muxer.start();

            ByteBuffer buffer = ByteBuffer.allocateDirect(VIDEO_BUFFER_BYTES);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long lastVideoUs = -1L;
            while (true) {
                int size = videoEx.readSampleData(buffer, 0);
                if (size < 0) break;
                long pts = videoEx.getSampleTime();
                if (pts < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = pts;
                info.flags = videoEx.getSampleFlags()
                        & ~MediaCodec.BUFFER_FLAG_END_OF_STREAM;
                muxer.writeSampleData(outVideo, buffer, info);
                lastVideoUs = pts;
                videoEx.advance();
            }
            if (lastVideoUs < 0L) return false;

            long videoEndUs = lastVideoUs;
            try {
                if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    long d = videoFormat.getLong(MediaFormat.KEY_DURATION);
                    if (d > videoEndUs) videoEndUs = d;
                }
            } catch (Throwable ignored) {}

            // audio PTS is relative to audioStartMs; video PTS is relative to
            // videoStartMs. Shift the audio timeline to the video timeline.
            long shiftUs = (videoStartMs - audioStartMs) * 1000L;
            while (true) {
                int size = audioEx.readSampleData(buffer, 0);
                if (size < 0) break;
                long pts = audioEx.getSampleTime();
                if (pts < 0) break;
                long outPts = pts - shiftUs;
                if (outPts < 0) {
                    audioEx.advance();
                    continue;
                }
                if (outPts > videoEndUs + 20000L) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = outPts;
                info.flags = audioEx.getSampleFlags()
                        & ~MediaCodec.BUFFER_FLAG_END_OF_STREAM;
                muxer.writeSampleData(outAudio, buffer, info);
                audioEx.advance();
            }

            muxer.stop();
            success = true;
        } catch (Throwable t) {
            Log.w(TAG, "mux failed", t);
        } finally {
            try { if (muxer != null) muxer.release(); } catch (Throwable ignored) {}
            try { if (videoEx != null) videoEx.release(); } catch (Throwable ignored) {}
            try { if (audioEx != null) audioEx.release(); } catch (Throwable ignored) {}
        }
        boolean ok = success && output.exists() && output.length() > 0;
        if (!ok) {
            if (output != null && output.exists()) {
                //noinspection ResultOfMethodCallIgnored
                output.delete();
            }
        }
        return ok;
    }

    private static int findTrack(MediaExtractor ex, String prefix) {
        int count = ex.getTrackCount();
        for (int i = 0; i < count; i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }
}
