package com.silentsignal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class WavAndAnalysisTest {

    @TempDir
    Path tempDir;

    @Test
    void wavRoundTripDecodes() throws Exception {
        String message = "pelo arquivo wav";
        byte[] pcm = new AudioEncoder(false, null).encode(message);
        Path file = tempDir.resolve("mensagem.wav");
        WavFile.write(file, pcm);
        assertEquals(message, new AudioDecoder().decodeWav(file).message());
        WavFile.WavData wav = WavFile.read(file);
        assertEquals(AudioEncoder.SAMPLE_RATE, wav.sampleRate());
        assertEquals(pcm.length / 2, wav.samples().length);
    }

    @Test
    void readsStereoFloatWavAt48k() throws Exception {
        // Simula gravação de celular: float32 estéreo a 48 kHz.
        String message = "gravado no celular";
        double[] mono44 = WavFile.pcm16ToSamples(new AudioEncoder(false, null).encode(message));
        int rate = 48000;
        int frames = (int) (mono44.length * (double) rate / AudioEncoder.SAMPLE_RATE);
        ByteBuffer data = ByteBuffer.allocate(frames * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            double src = i * (double) AudioEncoder.SAMPLE_RATE / rate;
            int idx = Math.min((int) src, mono44.length - 1);
            float v = (float) (mono44[idx] * 0.8);
            data.putFloat(v);
            data.putFloat(v);
        }
        Path file = tempDir.resolve("celular.wav");
        Files.write(file, wavBytes(3, 2, rate, 32, data.array()));
        assertEquals(message, new AudioDecoder().decodeWav(file).message());
    }

    @Test
    void rejectsNonWav() throws Exception {
        Path file = tempDir.resolve("lixo.wav");
        Files.writeString(file, "isto não é um wav de verdade, só texto repetido ".repeat(4));
        assertThrows(java.io.IOException.class, () -> WavFile.read(file));
    }

    private static byte[] wavBytes(int format, int channels, int rate, int bits, byte[] data) {
        ByteBuffer buf = ByteBuffer.allocate(44 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(36 + data.length);
        buf.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(16);
        buf.putShort((short) format);
        buf.putShort((short) channels);
        buf.putInt(rate);
        buf.putInt(rate * channels * bits / 8);
        buf.putShort((short) (channels * bits / 8));
        buf.putShort((short) bits);
        buf.put("data".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(data.length);
        buf.put(data);
        return buf.array();
    }

    @Test
    void fftFindsDominantTone() {
        double[] samples = new double[SignalAnalyzer.FFT_SIZE];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = 0.5 * Math.sin(2 * Math.PI * AudioEncoder.FREQ_0 * i
                    / AudioEncoder.SAMPLE_RATE);
        }
        SignalAnalyzer.Spectrum spectrum = SignalAnalyzer.analyze(samples);
        assertEquals(AudioEncoder.FREQ_0, spectrum.dominantFrequencyHz(),
                spectrum.binWidthHz());
        assertTrue(spectrum.magnitudeDbAt(AudioEncoder.FREQ_0)
                > spectrum.magnitudeDbAt(AudioEncoder.FREQ_1) + 20);
        assertEquals(-9.0, spectrum.rmsDbfs(), 1.5); // seno de amplitude 0,5
    }

    @Test
    void interferenceLevelsAreReal() {
        assertEquals(InterferenceTester.Level.SILENCIO,
                InterferenceTester.analyze(new double[4410]).level());
        double[] loud = new double[4410];
        Random random = new Random(1);
        for (int i = 0; i < loud.length; i++) {
            loud[i] = random.nextGaussian() * 0.4;
        }
        InterferenceTester.Report report = InterferenceTester.analyze(loud);
        assertEquals(InterferenceTester.Level.ALTO, report.level());
        assertFalse(report.suitableForTransmission());
        assertTrue(report.peakDbfs() > report.rmsDbfs());
    }

    @Test
    void rangeSpeedMeterGuardsAndEstimates() {
        RangeSpeedMeter meter = new RangeSpeedMeter();
        assertThrows(IllegalStateException.class, meter::finish);
        assertThrows(IllegalStateException.class, () -> meter.count(1));
        meter.start();
        assertThrows(IllegalArgumentException.class, () -> meter.count(-1));
        meter.count(100);
        RangeSpeedMeter.Report report = meter.finish();
        assertEquals(100, report.bytes());
        assertTrue(report.seconds() >= 0);
        assertTrue(RangeSpeedMeter.estimateSeconds(50, true)
                > RangeSpeedMeter.estimateSeconds(50, false));
        assertEquals(20.0 / 14.0, RangeSpeedMeter.theoreticalBytesPerSecond(), 0.001);
        assertTrue(RangeSpeedMeter.estimateRangeMeters(
                InterferenceTester.analyze(new double[100])) > 0);
    }

    @Test
    void cliDemoEncodeDecodeAnalyze() throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.io.PrintStream ps = new java.io.PrintStream(out, true, StandardCharsets.UTF_8);
        assertEquals(0, App.run(new String[]{"demo", "teste da cli"}, ps, ps));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("OK"));

        Path file = tempDir.resolve("cli.wav");
        assertEquals(0, App.run(new String[]{"encode", "via cli", file.toString()}, ps, ps));
        out.reset();
        assertEquals(0, App.run(new String[]{"decode", file.toString()}, ps, ps));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("via cli"));
        assertEquals(0, App.run(new String[]{"analyze", file.toString()}, ps, ps));
        assertEquals(0, App.run(new String[]{"info"}, ps, ps));
        assertEquals(2, App.run(new String[]{"comando-que-nao-existe"}, ps, ps));
        assertEquals(1, App.run(new String[]{"decode",
                tempDir.resolve("nao-existe.wav").toString()}, ps, ps));
    }
}
