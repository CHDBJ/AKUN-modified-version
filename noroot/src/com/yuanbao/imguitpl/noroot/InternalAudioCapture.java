package com.yuanbao.imguitpl.noroot;

import android.annotation.TargetApi;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * Captures playback audio produced by other apps (Android 10+).
 *
 * Implementation references / inspiration (see THIRD_PARTY_NOTICES.md):
 * - AOSP frameworks/base ScreenInternalAudioRecorder.java (Apache-2.0)
 * - Zash60/Zrec RecordingEngine.kt (MIT)
 * - yepgoryo/CaptureCap AudioPlaybackRecorder.kt (MIT)
 * - IcradleInnovationsLtd/FluxRecorder AudioRecorder.kt (MIT)
 *
 * Only MediaProjection audio playback capture is used. The microphone is never touched.
 */
@TargetApi(29)
public final class InternalAudioCapture {
    private static final String TAG = "AKUN_IAUDIO";
    private static final int SAMPLE_RATE_PRIMARY = 48000;
    private static final int SAMPLE_RATE_FALLBACK = 44100;
    private static final int BIT_RATE = 128000;

    private final Context context;
    private AudioRecord audioRecord;
    private MediaCodec encoder;
    private MediaMuxer muxer;
    private Thread worker;
    private volatile boolean running;
    private volatile boolean started;
    private volatile boolean muxerStarted;
    private volatile boolean error;
    private int trackIndex = -1;
    private int sampleRate;
    private int channelCount;
    private long startTimeMs;
    private final MediaCodec.BufferInfo outInfo = new MediaCodec.BufferInfo();
    private ByteBuffer pcmBytes;
    private short[] pcm;
    private File outputFile;

    public InternalAudioCapture(Context context) {
        this.context = context.getApplicationContext();
    }

    public long getStartTimeMs() {
        return startTimeMs;
    }

    public boolean isStarted() {
        return started;
    }

    public boolean hadError() {
        return error;
    }

    /**
     * Starts capturing the configured internal-audio stream into outputFile.
     * The caller must hold RECORD_AUDIO and an active MediaProjection.
     */
    public synchronized boolean start(MediaProjection projection, File outputFile) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        if (started || projection == null || outputFile == null) return false;
        releaseAll();
        this.outputFile = outputFile;
        if (outputFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outputFile.delete();
        }
        if (tryStart(projection, SAMPLE_RATE_PRIMARY, 2, outputFile)) return true;
        releaseAll();
        if (outputFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outputFile.delete();
        }
        if (tryStart(projection, SAMPLE_RATE_FALLBACK, 1, outputFile)) return true;
        releaseAll();
        if (outputFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outputFile.delete();
        }
        return false;
    }

    private boolean tryStart(MediaProjection projection, int rate, int channels, File out) {
        AudioRecord record = null;
        MediaCodec codec = null;
        MediaMuxer mux = null;
        try {
            AudioPlaybackCaptureConfiguration config =
                    new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();
            int channelConfig = channels == 2
                    ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(channelConfig)
                    .build();
            int minBuf = AudioRecord.getMinBufferSize(
                    rate, channelConfig, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) return false;
            record = new AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(Math.max(4096, minBuf * 2))
                    .build();
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                record.release();
                return false;
            }

            MediaFormat codecFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels);
            codecFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            codecFormat.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
            codecFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(codecFormat, null, null,
                    MediaCodec.CONFIGURE_FLAG_ENCODE);

            mux = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            codec.start();
            record.startRecording();

            this.sampleRate = rate;
            this.channelCount = channels;
            this.audioRecord = record;
            this.encoder = codec;
            this.muxer = mux;
            this.trackIndex = -1;
            this.muxerStarted = false;
            this.error = false;
            this.startTimeMs = System.currentTimeMillis();
            this.pcm = new short[1024 * channels];
            this.pcmBytes = ByteBuffer.allocateDirect(this.pcm.length * 2)
                    .order(ByteOrder.LITTLE_ENDIAN);
            this.running = true;
            this.started = true;
            this.worker = new Thread(new Runnable() {
                @Override public void run() { captureLoop(); }
            }, "AKUN_internal_audio");
            this.worker.start();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "internal audio start failed rate=" + rate
                    + " channels=" + channels, t);
            if (record != null) {
                try { record.release(); } catch (Throwable ignored) {}
            }
            if (codec != null) {
                try { codec.release(); } catch (Throwable ignored) {}
            }
            if (mux != null) {
                try { mux.release(); } catch (Throwable ignored) {}
            }
            return false;
        }
    }

    private void captureLoop() {
        boolean eosQueued = false;
        long frameCount = 0L;
        long stopDeadline = 0L;
        try {
            while (true) {
                if (running) {
                    int read = audioRecord.read(pcm, 0, pcm.length);
                    if (read > 0) {
                        long ptsUs = sampleRate > 0
                                ? frameCount * 1000000L / sampleRate : 0L;
                        feedEncoder(read, ptsUs);
                        frameCount += read / channelCount;
                        if (drainOutput(false)) {
                            // Stream ended before we asked; stop loop.
                            running = false;
                        }
                    } else if (read < 0) {
                        if (running) error = true;
                        running = false;
                    } else {
                        // Empty read: avoid a busy loop while input warms up.
                        try { Thread.sleep(2L); } catch (InterruptedException ignored) {}
                    }
                    continue;
                }

                // Stop requested. Queue one end-of-stream marker, then drain.
                if (stopDeadline == 0L) {
                    stopDeadline = System.currentTimeMillis() + 8000L;
                }
                if (System.currentTimeMillis() > stopDeadline) {
                    error = true;
                    break;
                }
                if (!eosQueued) {
                    try {
                        int inIndex = encoder.dequeueInputBuffer(2000L);
                        if (inIndex >= 0) {
                            encoder.queueInputBuffer(inIndex, 0, 0,
                                    frameCount * 1000000L / Math.max(1, sampleRate),
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            eosQueued = true;
                            continue;
                        } else {
                            drainOutput(false);
                            try { Thread.sleep(5L); } catch (InterruptedException ignored) {}
                        }
                    } catch (Throwable t) {
                        error = true;
                        break;
                    }
                }
                if (eosQueued) {
                    if (drainOutput(true)) break;
                }
            }
        } catch (Throwable t) {
            error = true;
            Log.w(TAG, "capture loop failed", t);
        }
    }

    private void feedEncoder(int shortCount, long ptsUs) {
        if (shortCount <= 0 || encoder == null) return;
        int bytes = shortCount * 2;
        ByteBuffer input = null;
        for (int tries = 0; tries < 8; tries++) {
            int inIndex = encoder.dequeueInputBuffer(2000L);
            if (inIndex >= 0) {
                input = encoder.getInputBuffer(inIndex);
                if (input == null) return;
                input.clear();
                pcmBytes.clear();
                ShortBuffer sb = pcmBytes.asShortBuffer();
                sb.put(pcm, 0, shortCount);
                pcmBytes.position(0);
                pcmBytes.limit(bytes);
                input.put(pcmBytes);
                encoder.queueInputBuffer(inIndex, 0, bytes, ptsUs, 0);
                return;
            }
            // Input buffer temporarily unavailable; free output buffers first.
            drainOutput(false);
            if (!running) return;
        }
        Log.w(TAG, "drop audio block: encoder has no free input buffer");
    }

    private boolean drainOutput(boolean waitForEnd) {
        if (encoder == null) return true;
        while (true) {
            int outIndex;
            try {
                outIndex = encoder.dequeueOutputBuffer(outInfo,
                        waitForEnd ? 10000L : 0L);
            } catch (Throwable t) {
                error = true;
                return true;
            }
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return false;
            }
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted && muxer != null) {
                    MediaFormat f = encoder.getOutputFormat();
                    trackIndex = muxer.addTrack(f);
                    muxer.start();
                    muxerStarted = true;
                }
                continue;
            }
            if (outIndex < 0) continue;
            boolean endOfStream =
                    (outInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            try {
                if (outInfo.size > 0 && muxerStarted && muxer != null) {
                    ByteBuffer out = encoder.getOutputBuffer(outIndex);
                    if (out != null) {
                        out.position(outInfo.offset);
                        out.limit(outInfo.offset + outInfo.size);
                        muxer.writeSampleData(trackIndex, out, outInfo);
                    }
                }
            } catch (Throwable t) {
                error = true;
                Log.w(TAG, "mux write failed", t);
            } finally {
                try { encoder.releaseOutputBuffer(outIndex, false); } catch (Throwable ignored) {}
            }
            if (endOfStream) return true;
        }
    }

    /**
     * Stops capture and finalizes the m4a. Returns null when no audio was produced.
     */
    public synchronized File stop() {
        if (!started && audioRecord == null && encoder == null) return null;
        started = false;
        running = false;
        try {
            if (audioRecord != null) audioRecord.stop();
        } catch (Throwable ignored) {}
        Thread t = worker;
        if (t != null) {
            try { t.join(8000L); } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (t.isAlive()) {
                error = true;
                try { t.interrupt(); } catch (Throwable ignored) {}
            }
        }
        try {
            if (encoder != null) {
                encoder.stop();
            }
        } catch (Throwable ignored) {}
        boolean hadMuxerStarted = muxerStarted;
        try {
            if (muxer != null && muxerStarted) {
                muxer.stop();
            }
        } catch (Throwable ex) {
            error = true;
            Log.w(TAG, "mux stop failed", ex);
        }
        boolean ok = !error && hadMuxerStarted && outputFile != null
                && outputFile.exists() && outputFile.length() > 0;
        releaseAll();
        if (!ok && outputFile != null && outputFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outputFile.delete();
        }
        File result = ok ? outputFile : null;
        outputFile = null;
        worker = null;
        return result;
    }

    private void releaseAll() {
        running = false;
        try { if (audioRecord != null) audioRecord.release(); } catch (Throwable ignored) {}
        audioRecord = null;
        try { if (encoder != null) encoder.release(); } catch (Throwable ignored) {}
        encoder = null;
        try { if (muxer != null) muxer.release(); } catch (Throwable ignored) {}
        muxer = null;
        trackIndex = -1;
        muxerStarted = false;
        started = false;
        pcm = null;
        pcmBytes = null;
    }
}
