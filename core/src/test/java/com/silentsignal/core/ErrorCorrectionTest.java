package com.silentsignal.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ErrorCorrectionTest {

    @Test
    void hammingRoundTrip() throws Exception {
        byte[] data = "quadro de teste".getBytes(StandardCharsets.UTF_8);
        ErrorCorrection.HammingResult result =
                ErrorCorrection.hammingDecode(ErrorCorrection.hammingEncode(data));
        assertArrayEquals(data, result.data());
        assertEquals(0, result.correctedErrors());
    }

    @Test
    void hammingCorrectsEverySingleBitFlip() throws Exception {
        byte[] data = {(byte) 0xA5, 0x3C, 0x00, (byte) 0xFF};
        byte[] bits = ErrorCorrection.hammingEncode(data);
        for (int i = 0; i < bits.length; i++) {
            byte[] flipped = bits.clone();
            flipped[i] ^= 1;
            ErrorCorrection.HammingResult result = ErrorCorrection.hammingDecode(flipped);
            assertArrayEquals(data, result.data(), "flip na posição " + i);
            assertEquals(1, result.correctedErrors(), "flip na posição " + i);
        }
    }

    @Test
    void hammingValidatesInput() {
        assertThrows(ErrorCorrection.CorruptionException.class,
                () -> ErrorCorrection.hammingDecode(new byte[13]));
        byte[] bits = ErrorCorrection.hammingEncode(new byte[]{1});
        bits[0] = 2;
        assertThrows(ErrorCorrection.CorruptionException.class,
                () -> ErrorCorrection.hammingDecode(bits));
    }

    @Test
    void parityRoundTripAndValidation() throws Exception {
        byte[] data = "AB".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(data, ErrorCorrection.removeParity(ErrorCorrection.addParity(data)));
        // Na 1.0.0 bits extras no fim eram ignorados em silêncio.
        byte[] withExtra = java.util.Arrays.copyOf(ErrorCorrection.addParity(data), 18 + 5);
        assertThrows(ErrorCorrection.CorruptionException.class,
                () -> ErrorCorrection.removeParity(withExtra));
        byte[] corrupted = ErrorCorrection.addParity(data);
        corrupted[3] ^= 1;
        assertThrows(ErrorCorrection.CorruptionException.class,
                () -> ErrorCorrection.removeParity(corrupted));
    }

    @Test
    void hammingRandomData() throws Exception {
        byte[] data = new byte[128];
        new Random(3).nextBytes(data);
        assertArrayEquals(data,
                ErrorCorrection.hammingDecode(ErrorCorrection.hammingEncode(data)).data());
    }
}
