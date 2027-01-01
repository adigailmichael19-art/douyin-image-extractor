package com.douyin.extractor;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Android 端将 X 动图 MP4 抽帧并编码为 GIF89a（不依赖 ffmpeg）。 */
final class VideoToGif {
    static final class Result {
        final boolean ok;
        final File file;
        final int frames;
        final String error;

        Result(boolean ok, File file, int frames, String error) {
            this.ok = ok;
            this.file = file;
            this.frames = frames;
            this.error = error;
        }
    }

    private VideoToGif() {
    }

    static Result convert(File input, File output, int maxWidth, int maxFrames, int delayMs) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(input.getAbsolutePath());
            String durationText = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationMs = 0;
            try {
                durationMs = Long.parseLong(durationText == null ? "0" : durationText);
            } catch (NumberFormatException ignored) {
                durationMs = 0;
            }
            if (durationMs <= 0) durationMs = Math.max(1, delayMs) * 12L;
            int step = Math.max(delayMs, 60);
            int frames = (int) Math.min(maxFrames, Math.max(1, durationMs / step));
            Bitmap first = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (first == null) {
                return new Result(false, output, 0, "无法读取视频画面");
            }
            int srcW = first.getWidth();
            int srcH = first.getHeight();
            int width = Math.max(16, Math.min(srcW, maxWidth));
            int height = Math.max(16, Math.round(width * (srcH / (float) Math.max(1, srcW))));
            width = width & ~1;
            height = height & ~1;
            GifEncoder encoder = new GifEncoder(width, height, Math.max(2, delayMs / 10));
            int[] pixels = new int[width * height];
            first.recycle();
            for (int i = 0; i < frames; i++) {
                long timeUs = i * step * 1000L;
                Bitmap frame = retriever.getFrameAtTime(timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) frame = retriever.getFrameAtTime(0);
                if (frame == null) continue;
                Bitmap scaled = Bitmap.createScaledBitmap(frame, width, height, true);
                if (scaled != frame) frame.recycle();
                scaled.getPixels(pixels, 0, width, 0, 0, width, height);
                encoder.addFrame(pixels);
                scaled.recycle();
            }
            if (encoder.frameCount() == 0) {
                return new Result(false, output, 0, "没有可编码的帧");
            }
            File parent = output.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(output)) {
                encoder.writeTo(out);
            }
            return new Result(true, output, encoder.frameCount(), "");
        } catch (Throwable t) {
            return new Result(false, output, 0, t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()));
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
                // API 24+ release() can throw on partially initialised retrievers.
            }
        }
    }
}
