package com.silentsignal.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class EncoderDecoderTest {

    private static String roundTrip(String message) throws Exception {
        byte[] pcm = new AudioEncoder(false, null).encode(message);
        return new AudioDecoder().decodePcm(pcm).message();
    }

    @Test
    void roundTripSimple() throws Exception {
        assertEquals("oi", roundTrip("oi"));
    }

    @Test
    void roundTripAccentsAndEmoji() throws Exception {
        // Na 1.0.0 o decodificador montava (char)byte e "olá" virava "olÃ¡".
        String message = "Olá, Elarien! Ação, coração, transmissão 🔊✨";
        assertEquals(message, roundTrip(message));
    }

    @Test
    void roundTripLongMessage() throws Exception {
        String message = "a".repeat(200);
        assertEquals(message, roundTrip(message));
    }

    @Test
    void rejectsEmptyAndTooLong() {
        AudioEncoder encoder = new AudioEncoder(false, null);
        assertThrows(IllegalArgumentException.class, () -> encoder.encode(""));
        assertThrows(IllegalArgumentException.class,
                () -> encoder.encode("a".repeat(AudioEncoder.MAX_MESSAGE_BYTES + 1)));
        // Limite é em bytes UTF-8, não em caracteres.
        assertThrows(IllegalArgumentException.class,
                () -> encoder.encode("á".repeat(AudioEncoder.MAX_MESSAGE_BYTES / 2 + 1)));
    }

    @Test
    void survivesNoiseSilenceGainAndDcOffset() throws Exception {
        String message = "sinal no meio do ruído";
        double[] clean = WavFile.pcm16ToSamples(new AudioEncoder(false, null).encode(message));
        int leading = (int) (0.53 * AudioEncoder.SAMPLE_RATE);
        double[] noisy = new double[leading + clean.length + 5000];
        Random random = new Random(7);
        for (int i = 0; i < noisy.length; i++) {
            double signal = (i >= leading && i < leading + clean.length)
                    ? clean[i - leading] * 0.45 : 0.0;
            noisy[i] = signal + random.nextGaussian() * 0.03 + 0.02;
        }
        AudioDecoder.DecodedMessage decoded = new AudioDecoder().decodeSamples(noisy);
        assertEquals(message, decoded.message());
        assertTrue(decoded.confidence() > 0.5, "confiança=" + decoded.confidence());
    }

    @Test
    void survivesTrimmedPreamble() throws Exception {
        String message = "sem preâmbulo";
        double[] clean = WavFile.pcm16ToSamples(new AudioEncoder(false, null).encode(message));
        int preamble = AudioEncoder.SAMPLE_RATE * AudioEncoder.PREAMBLE_MS / 1000;
        double[] trimmed = Arrays.copyOfRange(clean, preamble, clean.length);
        assertEquals(message, new AudioDecoder().decodeSamples(trimmed).message());
    }

    @Test
    void encryptedRoundTrip() throws Exception {
        String message = "segredo acústico";
        byte[] pcm = new AudioEncoder(true, "senha-forte").encode(message);
        AudioDecoder decoder = new AudioDecoder();
        decoder.setKey("senha-forte");
        AudioDecoder.DecodedMessage decoded = decoder.decodePcm(pcm);
        assertEquals(message, decoded.message());
        assertTrue(decoded.encrypted());
    }

    @Test
    void encryptedWithoutKeyFailsClearly() {
        byte[] pcm = new AudioEncoder(true, "senha-forte").encode("segredo");
        AudioDecoder.DecodeException e = assertThrows(AudioDecoder.DecodeException.class,
                () -> new AudioDecoder().decodePcm(pcm));
        assertTrue(e.getMessage().contains("criptografada"), e.getMessage());
    }

    @Test
    void encryptedWithWrongKeyFails() {
        byte[] pcm = new AudioEncoder(true, "senha-certa").encode("segredo");
        AudioDecoder decoder = new AudioDecoder();
        decoder.setKey("senha-errada");
        assertThrows(AudioDecoder.DecodeException.class, () -> decoder.decodePcm(pcm));
    }

    @Test
    void silenceAndNoiseDoNotInventText() {
        assertThrows(AudioDecoder.DecodeException.class,
                () -> new AudioDecoder().decodeSamples(new double[AudioEncoder.SAMPLE_RATE * 3]));
        double[] noise = new double[AudioEncoder.SAMPLE_RATE * 3];
        Random random = new Random(99);
        for (int i = 0; i < noise.length; i++) {
            noise[i] = random.nextGaussian() * 0.2;
        }
        assertThrows(AudioDecoder.DecodeException.class,
                () -> new AudioDecoder().decodeSamples(noise));
    }

    @Test
    void truncatedAudioFails() {
        byte[] pcm = new AudioEncoder(false, null).encode("mensagem cortada no meio");
        byte[] half = Arrays.copyOf(pcm, pcm.length / 2);
        assertThrows(AudioDecoder.DecodeException.class,
                () -> new AudioDecoder().decodePcm(half));
    }

    @Test
    void singleSymbolFlipIsCorrectedByHamming() throws Exception {
        String message = "corrige um bit";
        double[] samples = WavFile.pcm16ToSamples(new AudioEncoder(false, null).encode(message));
        // Inverte um símbolo do quadro trocando o tom dele pelo oposto.
        int preamble = AudioEncoder.SAMPLE_RATE * AudioEncoder.PREAMBLE_MS / 1000;
        int symbolIndex = AudioEncoder.SYNC_BITS + 20;
        int start = preamble + symbolIndex * AudioEncoder.SAMPLES_PER_SYMBOL;
        double p0 = Dsp.goertzelPower(samples, start, AudioEncoder.SAMPLES_PER_SYMBOL,
                AudioEncoder.FREQ_0, AudioEncoder.SAMPLE_RATE);
        double p1 = Dsp.goertzelPower(samples, start, AudioEncoder.SAMPLES_PER_SYMBOL,
                AudioEncoder.FREQ_1, AudioEncoder.SAMPLE_RATE);
        double opposite = p1 > p0 ? AudioEncoder.FREQ_0 : AudioEncoder.FREQ_1;
        for (int i = 0; i < AudioEncoder.SAMPLES_PER_SYMBOL; i++) {
            samples[start + i] = 0.36 * Math.sin(
                    2 * Math.PI * opposite * i / AudioEncoder.SAMPLE_RATE);
        }
        AudioDecoder.DecodedMessage decoded = new AudioDecoder().decodeSamples(samples);
        assertEquals(message, decoded.message());
        assertTrue(decoded.correctedErrors() >= 1,
                "erros corrigidos=" + decoded.correctedErrors());
    }

    @Test
    void durationEstimateMatchesActual() {
        AudioEncoder encoder = new AudioEncoder(false, null);
        String message = "estimativa de duração";
        byte[] pcm = encoder.encode(message);
        double actual = pcm.length / 2.0 / AudioEncoder.SAMPLE_RATE;
        assertEquals(encoder.estimateSeconds(message), actual, 0.02);
    }

    @Test
    void checksumKnownVectors() {
        assertEquals(0xCBF43926L, Checksum.crc32("123456789".getBytes(StandardCharsets.UTF_8)));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Checksum.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)));
        assertTrue(Checksum.verifyCrc32("teste".getBytes(StandardCharsets.UTF_8),
                Checksum.crc32("teste".getBytes(StandardCharsets.UTF_8))));
    }
}
