package com.douyin.extractor;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Small Base64 codec.
 *
 * java.util.Base64 needs API 26 and android.util.Base64 cannot run in JVM unit
 * tests, so the app carries its own implementation. {@link #encodeTo} streams
 * large files without building the whole encoded string in memory.
 */
final class Base64Codec {

    private static final char[] TABLE =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] REVERSE = new int[128];
    private static final int CHUNK_BYTES = 48 * 1024;

    static {
        for (int i = 0; i < TABLE.length; i++) {
            REVERSE[TABLE[i]] = i;
        }
        REVERSE['='] = -1;
    }

    private Base64Codec() {
    }

    static String encode(byte[] data) {
        if (data == null) {
            return "";
        }
        return encodeRange(data, 0, data.length);
    }

    /** Encodes the whole stream; the output length is {@code ceil(n / 3) * 4}. */
    static void encodeTo(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[CHUNK_BYTES];
        int carry = 0;
        int read;
        while ((read = input.read(buffer, carry, buffer.length - carry)) != -1) {
            int filled = carry + read;
            int full = filled - (filled % 3);
            if (full > 0) {
                output.write(encodeRange(buffer, 0, full).getBytes(StandardCharsets.US_ASCII));
            }
            carry = filled - full;
            if (carry > 0) {
                System.arraycopy(buffer, full, buffer, 0, carry);
            }
        }
        if (carry > 0) {
            byte[] tail = new byte[carry];
            System.arraycopy(buffer, 0, tail, 0, carry);
            output.write(encodeRange(tail, 0, carry).getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static String encodeRange(byte[] data, int offset, int length) {
        StringBuilder out = new StringBuilder((length + 2) / 3 * 4);
        int end = offset + length;
        int i = offset;
        while (i + 2 < end) {
            int chunk = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            out.append(TABLE[(chunk >>> 18) & 0x3F])
                    .append(TABLE[(chunk >>> 12) & 0x3F])
                    .append(TABLE[(chunk >>> 6) & 0x3F])
                    .append(TABLE[chunk & 0x3F]);
            i += 3;
        }
        int remaining = end - i;
        if (remaining == 1) {
            int chunk = (data[i] & 0xFF) << 16;
            out.append(TABLE[(chunk >>> 18) & 0x3F])
                    .append(TABLE[(chunk >>> 12) & 0x3F])
                    .append("==");
        } else if (remaining == 2) {
            int chunk = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            out.append(TABLE[(chunk >>> 18) & 0x3F])
                    .append(TABLE[(chunk >>> 12) & 0x3F])
                    .append(TABLE[(chunk >>> 6) & 0x3F])
                    .append('=');
        }
        return out.toString();
    }

    static byte[] decode(String text) {
        if (text == null || text.isEmpty()) {
            return new byte[0];
        }
        StringBuilder cleaned = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r' || c == ' ' || c == '\t') {
                continue;
            }
            cleaned.append(c);
        }
        int length = cleaned.length();
        while (length > 0 && cleaned.charAt(length - 1) == '=') {
            length--;
        }
        if (length % 4 == 1) {
            throw new IllegalArgumentException("非法的 Base64 长度");
        }
        byte[] out = new byte[length * 3 / 4];
        int outIndex = 0;
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < length; i++) {
            char c = cleaned.charAt(i);
            int value = c < 128 ? REVERSE[c] : -1;
            if (value < 0) {
                throw new IllegalArgumentException("非法的 Base64 字符: " + c);
            }
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[outIndex++] = (byte) ((buffer >>> bits) & 0xFF);
            }
        }
        if (outIndex == out.length) {
            return out;
        }
        byte[] trimmed = new byte[outIndex];
        System.arraycopy(out, 0, trimmed, 0, outIndex);
        return trimmed;
    }
}
