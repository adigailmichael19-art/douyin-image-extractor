package com.douyin.extractor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 1.02 XGIF 动图编码器：纯 Java GIF89a 动画编码（216 色 Web 安全调色板 + LZW）。
 * 不依赖 ffmpeg，便于在 Android 与 JVM 单测中复用。
 */
final class GifEncoder {
    private final int width;
    private final int height;
    private final int delayCs;
    private final ByteArrayOutputStream frames = new ByteArrayOutputStream();
    private int frameCount;

    GifEncoder(int width, int height, int delayCs) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("GIF 尺寸无效");
        this.width = width;
        this.height = height;
        this.delayCs = Math.max(2, Math.min(delayCs, 100));
    }

    int frameCount() {
        return frameCount;
    }

    void addFrame(int[] argb) throws IOException {
        if (argb == null || argb.length != width * height) {
            throw new IllegalArgumentException("GIF 帧像素数量不匹配");
        }
        byte[] indices = new byte[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int color = argb[i];
            int r = (color >> 16) & 0xFF;
            int g = (color >> 8) & 0xFF;
            int b = color & 0xFF;
            int r6 = (r * 5 + 127) / 255;
            int g6 = (g * 5 + 127) / 255;
            int b6 = (b * 5 + 127) / 255;
            indices[i] = (byte) (r6 * 36 + g6 * 6 + b6);
        }
        frames.write(0x21); // Graphic Control Extension
        frames.write(0xF9);
        frames.write(0x04);
        frames.write(0x00);
        frames.write(delayCs & 0xFF);
        frames.write((delayCs >> 8) & 0xFF);
        frames.write(0x00);
        frames.write(0x00);
        frames.write(0x2C); // Image Descriptor
        writeShort(frames, 0);
        writeShort(frames, 0);
        writeShort(frames, width);
        writeShort(frames, height);
        frames.write(0x00);
        frames.write(0x08); // LZW minimum code size
        byte[] compressed = lzw(indices);
        int offset = 0;
        while (offset < compressed.length) {
            int chunk = Math.min(255, compressed.length - offset);
            frames.write(chunk);
            frames.write(compressed, offset, chunk);
            offset += chunk;
        }
        frames.write(0x00);
        frameCount++;
    }

    void writeTo(OutputStream out) throws IOException {
        if (frameCount == 0) throw new IOException("GIF 没有帧");
        out.write('G'); out.write('I'); out.write('F'); out.write('8'); out.write('9'); out.write('a');
        writeShort(out, width);
        writeShort(out, height);
        out.write(0xF7); // global color table, 256 colors
        out.write(0x00);
        out.write(0x00);
        for (int r = 0; r < 6; r++) {
            for (int g = 0; g < 6; g++) {
                for (int b = 0; b < 6; b++) {
                    out.write(r * 51);
                    out.write(g * 51);
                    out.write(b * 51);
                }
            }
        }
        for (int i = 216; i < 256; i++) {
            out.write(0); out.write(0); out.write(0);
        }
        // NETSCAPE2.0 loop forever
        out.write(0x21); out.write(0xFF); out.write(0x0B);
        out.write("NETSCAPE2.0".getBytes("US-ASCII"));
        out.write(0x03); out.write(0x01); out.write(0x00); out.write(0x00); out.write(0x00);
        frames.writeTo(out);
        out.write(0x3B);
        out.flush();
    }

    private static void writeShort(OutputStream out, int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static byte[] lzw(byte[] pixels) {
        BitWriter bits = new BitWriter();
        int clearCode = 256;
        int endCode = 257;
        int nextCode = 258;
        int codeSize = 9;
        Map<Integer, Integer> dict = new HashMap<>();
        bits.write(clearCode, codeSize);
        int prefix = pixels[0] & 0xFF;
        for (int i = 1; i < pixels.length; i++) {
            int c = pixels[i] & 0xFF;
            int key = (prefix << 8) | c;
            Integer existing = dict.get(key);
            if (existing != null) {
                prefix = existing;
            } else {
                bits.write(prefix, codeSize);
                if (nextCode < 4096) {
                    dict.put(key, nextCode++);
                    if (nextCode == (1 << codeSize) && codeSize < 12) {
                        codeSize++;
                    }
                } else {
                    bits.write(clearCode, codeSize);
                    dict.clear();
                    nextCode = 258;
                    codeSize = 9;
                }
                prefix = c;
            }
        }
        bits.write(prefix, codeSize);
        bits.write(endCode, codeSize);
        return bits.toByteArray();
    }

    private static final class BitWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int buffer;
        private int count;

        void write(int code, int bits) {
            buffer |= (code << count);
            count += bits;
            while (count >= 8) {
                out.write(buffer & 0xFF);
                buffer >>>= 8;
                count -= 8;
            }
        }

        byte[] toByteArray() {
            if (count > 0) {
                out.write(buffer & 0xFF);
                buffer = 0;
                count = 0;
            }
            return out.toByteArray();
        }
    }
}
