package com.douyin.extractor;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/** The app carries its own Base64 so it works on API 24 and in JVM tests. */
public class Base64CodecTest {

    @Test
    public void encodesRfc4648Vectors() {
        assertEquals("", Base64Codec.encode(new byte[0]));
        assertEquals("TQ==", Base64Codec.encode("M".getBytes(StandardCharsets.UTF_8)));
        assertEquals("TWE=", Base64Codec.encode("Ma".getBytes(StandardCharsets.UTF_8)));
        assertEquals("TWFu", Base64Codec.encode("Man".getBytes(StandardCharsets.UTF_8)));
        assertEquals("TWFu", Base64Codec.encode("Man".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("aGVsbG8=", Base64Codec.encode("hello".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void roundTripsRandomBytes() {
        Random random = new Random(20260227L);
        for (int length = 0; length < 300; length++) {
            byte[] data = new byte[length];
            random.nextBytes(data);
            assertArrayEquals(data, Base64Codec.decode(Base64Codec.encode(data)));
        }
    }

    @Test
    public void decodeIgnoresLineBreaks() {
        byte[] data = "抖音图文提取器".getBytes(StandardCharsets.UTF_8);
        String encoded = Base64Codec.encode(data);
        String wrapped = encoded.substring(0, 4) + "\n" + encoded.substring(4) + "\r\n";
        assertArrayEquals(data, Base64Codec.decode(wrapped));
    }
}
