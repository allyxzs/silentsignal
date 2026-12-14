package com.silentsignal.core;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Decodifica o protocolo 2.0.0 (ver {@link AudioEncoder}) de amostras PCM,
 * de um arquivo WAV ou do microfone, usando Goertzel por símbolo.
 *
 * <p>A sincronização procura o preâmbulo de 700 Hz e refina o início dos
 * símbolos maximizando o acerto da palavra de sync; se o preâmbulo tiver sido
 * cortado, faz uma busca global pela palavra de sync. O quadro é validado por
 * versão, tamanho, Hamming(7,4) e CRC32 — silêncio e ruído geram
 * {@link DecodeException}, nunca texto inventado.
 */
public class AudioDecoder {

    public record DecodedMessage(String message, boolean encrypted, int correctedErrors,
                                 int symbols, double confidence, double durationSeconds) {}

    public static class DecodeException extends Exception {
        public DecodeException(String msg) { super(msg); }
        public DecodeException(String msg, Throwable cause) { super(msg, cause); }
    }

    public interface Listener {
        void onMessage(String message);
        void onFrequency(double freq);
        default void onError(String error) {}
        default void onDecoded(DecodedMessage decoded) { onMessage(decoded.message()); }
    }

    private static final int MAX_PAYLOAD_BYTES =
            AudioEncoder.MAX_MESSAGE_BYTES + Crypto.OVERHEAD_BYTES;
    private static final int MAX_CAPTURE_SECONDS = 480;

    private volatile Listener listener;
    private volatile String key;
    private volatile boolean running;
    private TargetDataLine line;
    private Thread captureThread;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Senha para mensagens criptografadas (null = nenhuma). */
    public void setKey(String key) {
        this.key = key;
    }

    // ------------------------------------------------------------ decodificação offline

    public DecodedMessage decodePcm(byte[] pcm16Mono) throws DecodeException {
        Objects.requireNonNull(pcm16Mono, "pcm16Mono");
        return decodeSamples(WavFile.pcm16ToSamples(pcm16Mono));
    }

    public DecodedMessage decodeWav(Path path) throws IOException, DecodeException {
        WavFile.WavData wav = WavFile.read(path);
        return decodeSamples(WavFile.resampleToProtocolRate(wav));
    }

    public DecodedMessage decodeSamples(double[] samples) throws DecodeException {
        Objects.requireNonNull(samples, "samples");
        int minSamples = (AudioEncoder.SYNC_BITS + 14 * 8) * AudioEncoder.SAMPLES_PER_SYMBOL;
        if (samples.length < minSamples) {
            throw new DecodeException("Áudio curto demais para conter uma mensagem ("
                    + String.format("%.2f", samples.length / (double) AudioEncoder.SAMPLE_RATE)
                    + " s)");
        }
        DecodeException lastFailure = null;
        for (int syncStart : candidateSyncStarts(samples)) {
            try {
                return decodeAt(samples, syncStart);
            } catch (DecodeException e) {
                lastFailure = e;
            }
        }
        throw lastFailure != null ? lastFailure
                : new DecodeException("Nenhum sinal SilentSignal encontrado no áudio");
    }

    /** Inícios prováveis da palavra de sync, do mais provável para o menos. */
    private List<Integer> candidateSyncStarts(double[] samples) {
        List<Integer> candidates = new ArrayList<>();
        int preambleSamples = AudioEncoder.SAMPLE_RATE * AudioEncoder.PREAMBLE_MS / 1000;
        int window = AudioEncoder.SAMPLE_RATE / 10; // 100 ms
        int hop = AudioEncoder.SAMPLE_RATE / 200;   // 5 ms
        // 1) Região do preâmbulo (700 Hz dominante) -> fim dela é o sync.
        int regionStart = -1;
        int regionEnd = -1;
        for (int start = 0; start + window <= samples.length; start += hop) {
            if (isPreambleWindow(samples, start, window)) {
                if (regionStart < 0) {
                    regionStart = start;
                }
                regionEnd = start + window;
            } else if (regionStart >= 0 && start - regionEnd > window) {
                break;
            }
        }
        if (regionStart >= 0 && regionEnd - regionStart >= preambleSamples / 2) {
            addRefinedCandidates(samples, regionEnd, candidates);
        }
        // 2) Busca global pela palavra de sync (preâmbulo cortado/ausente).
        if (candidates.isEmpty()) {
            int syncSamples = AudioEncoder.SYNC_BITS * AudioEncoder.SAMPLES_PER_SYMBOL;
            record Scored(int start, double score) {}
            List<Scored> scored = new ArrayList<>();
            for (int start = 0; start + syncSamples <= samples.length; start += hop) {
                double score = syncScore(samples, start);
                if (score >= 13.0) { // pelo menos ~13 dos 16 bits
                    scored.add(new Scored(start, score));
                }
            }
            scored.sort(Comparator.comparingDouble(Scored::score).reversed());
            for (Scored s : scored) {
                if (candidates.size() >= 6) {
                    break;
                }
                boolean nearExisting = false;
                for (int c : candidates) {
                    if (Math.abs(c - s.start()) < AudioEncoder.SAMPLES_PER_SYMBOL) {
                        nearExisting = true;
                        break;
                    }
                }
                if (!nearExisting) {
                    addRefinedCandidates(samples, s.start(), candidates);
                }
            }
        }
        return candidates;
    }

    private boolean isPreambleWindow(double[] samples, int start, int window) {
        if (Dsp.rms(samples, start, window) < 0.01) {
            return false;
        }
        double pPreamble = Dsp.goertzelPower(samples, start, window,
                AudioEncoder.FREQ_PREAMBLE, AudioEncoder.SAMPLE_RATE);
        double p0 = Dsp.goertzelPower(samples, start, window,
                AudioEncoder.FREQ_0, AudioEncoder.SAMPLE_RATE);
        double p1 = Dsp.goertzelPower(samples, start, window,
                AudioEncoder.FREQ_1, AudioEncoder.SAMPLE_RATE);
        return pPreamble > 2.0 * Math.max(p0, p1);
    }

    /** Refina o início do sync em passos de 1 ms ao redor da estimativa. */
    private void addRefinedCandidates(double[] samples, int estimate, List<Integer> out) {
        int step = AudioEncoder.SAMPLE_RATE / 1000;
        int range = AudioEncoder.SAMPLES_PER_SYMBOL * 3 / 2;
        record Scored(int start, double score) {}
        List<Scored> scored = new ArrayList<>();
        for (int start = Math.max(0, estimate - range);
             start <= estimate + range
                     && start + AudioEncoder.SYNC_BITS * AudioEncoder.SAMPLES_PER_SYMBOL
                        <= samples.length;
             start += step) {
            scored.add(new Scored(start, syncScore(samples, start)));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        for (Scored s : scored) {
            if (s.score() < 13.0 || out.size() >= 8) {
                break;
            }
            boolean nearExisting = false;
            for (int c : out) {
                if (Math.abs(c - s.start()) < step * 4) {
                    nearExisting = true;
                    break;
                }
            }
            if (!nearExisting) {
                out.add(s.start());
            }
        }
    }

    /** Acertos da palavra de sync (0..16) + margem média como desempate. */
    private double syncScore(double[] samples, int syncStart) {
        int matches = 0;
        double marginSum = 0.0;
        for (int i = 0; i < AudioEncoder.SYNC_BITS; i++) {
            int expected = (AudioEncoder.SYNC_WORD >> (AudioEncoder.SYNC_BITS - 1 - i)) & 1;
            double[] classified = classifySymbol(samples,
                    syncStart + i * AudioEncoder.SAMPLES_PER_SYMBOL);
            if ((int) classified[0] == expected) {
                matches++;
            }
            marginSum += classified[1];
        }
        return matches + marginSum / AudioEncoder.SYNC_BITS * 0.9;
    }

    /** Retorna {bit, margem 0..1} do símbolo que começa em {@code start}. */
    private double[] classifySymbol(double[] samples, int start) {
        int length = AudioEncoder.SAMPLES_PER_SYMBOL;
        // Usa o miolo do símbolo (descarta 15% de cada ponta) p/ tolerar eco/transição.
        int trim = length * 15 / 100;
        int offset = start + trim;
        int window = length - 2 * trim;
        if (offset < 0 || offset + window > samples.length) {
            return new double[]{0, 0};
        }
        double p0 = Dsp.goertzelPower(samples, offset, window,
                AudioEncoder.FREQ_0, AudioEncoder.SAMPLE_RATE);
        double p1 = Dsp.goertzelPower(samples, offset, window,
                AudioEncoder.FREQ_1, AudioEncoder.SAMPLE_RATE);
        double margin = (p0 + p1) == 0 ? 0 : Math.abs(p1 - p0) / (p0 + p1);
        return new double[]{p1 > p0 ? 1 : 0, margin};
    }

    private DecodedMessage decodeAt(double[] samples, int syncStart) throws DecodeException {
        int symbol = AudioEncoder.SAMPLES_PER_SYMBOL;
        int frameStart = syncStart + AudioEncoder.SYNC_BITS * symbol;
        // Cabeçalho: 4 bytes = 56 símbolos.
        int headerSymbols = AudioEncoder.HEADER_BYTES * 14;
        if (frameStart + headerSymbols * symbol > samples.length) {
            throw new DecodeException("Áudio termina no meio do cabeçalho");
        }
        double[] margins = new double[1];
        byte[] headerBits = readBits(samples, frameStart, headerSymbols, margins);
        byte[] header;
        int corrected;
        try {
            ErrorCorrection.HammingResult h = ErrorCorrection.hammingDecode(headerBits);
            header = h.data();
            corrected = h.correctedErrors();
        } catch (ErrorCorrection.CorruptionException e) {
            throw new DecodeException("Cabeçalho corrompido", e);
        }
        int version = header[0] & 0xFF;
        if (version != AudioEncoder.PROTOCOL_VERSION) {
            throw new DecodeException("Versão de protocolo não suportada: " + version
                    + " (esperado " + AudioEncoder.PROTOCOL_VERSION + ")");
        }
        boolean encrypted = (header[1] & AudioEncoder.FLAG_ENCRYPTED) != 0;
        int payloadLength = ByteBuffer.wrap(header).getShort(2) & 0xFFFF;
        if (payloadLength < 1 || payloadLength > MAX_PAYLOAD_BYTES) {
            throw new DecodeException("Tamanho de payload inválido: " + payloadLength);
        }
        int frameBytes = AudioEncoder.HEADER_BYTES + payloadLength + AudioEncoder.CRC_BYTES;
        int totalSymbols = frameBytes * 14;
        if (frameStart + totalSymbols * symbol > samples.length) {
            throw new DecodeException("Áudio termina no meio da mensagem (esperados "
                    + totalSymbols + " símbolos do quadro)");
        }
        byte[] frameBits = readBits(samples, frameStart, totalSymbols, margins);
        byte[] frame;
        try {
            ErrorCorrection.HammingResult h = ErrorCorrection.hammingDecode(frameBits);
            frame = h.data();
            corrected = h.correctedErrors();
        } catch (ErrorCorrection.CorruptionException e) {
            throw new DecodeException("Quadro corrompido", e);
        }
        long expectedCrc = ByteBuffer.wrap(frame).getInt(frameBytes - AudioEncoder.CRC_BYTES)
                & 0xFFFFFFFFL;
        long actualCrc = Checksum.crc32(frame, 0, frameBytes - AudioEncoder.CRC_BYTES);
        if (expectedCrc != actualCrc) {
            throw new DecodeException("CRC32 não confere — sinal fraco ou interferência demais");
        }
        byte[] payload = new byte[payloadLength];
        System.arraycopy(frame, AudioEncoder.HEADER_BYTES, payload, 0, payloadLength);
        byte[] plain = payload;
        if (encrypted) {
            if (key == null || key.isBlank()) {
                throw new DecodeException("Mensagem criptografada: informe a senha");
            }
            try {
                plain = Crypto.decryptBytes(payload, key);
            } catch (Crypto.CryptoException e) {
                throw new DecodeException(e.getMessage(), e);
            }
        }
        String message;
        try {
            message = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain)).toString();
        } catch (CharacterCodingException e) {
            throw new DecodeException("Payload não é UTF-8 válido", e);
        }
        int symbols = AudioEncoder.SYNC_BITS + totalSymbols;
        double confidence = margins[0] / Math.max(1, totalSymbols + headerSymbols);
        return new DecodedMessage(message, encrypted, corrected, symbols,
                Math.min(1.0, confidence),
                symbols * AudioEncoder.BIT_DURATION_MS / 1000.0);
    }

    private byte[] readBits(double[] samples, int start, int count, double[] marginSum) {
        byte[] bits = new byte[count];
        for (int i = 0; i < count; i++) {
            double[] classified = classifySymbol(samples,
                    start + i * AudioEncoder.SAMPLES_PER_SYMBOL);
            bits[i] = (byte) classified[0];
            marginSum[0] += classified[1];
        }
        return bits;
    }

    // ------------------------------------------------------------ microfone ao vivo

    /**
     * Começa a ouvir o microfone padrão. Quando um sinal termina (silêncio de
     * ~0,6 s depois de energia), tenta decodificar o trecho capturado e avisa
     * o listener. {@link #stop()} fecha a linha e encerra a thread de verdade
     * (na 1.0.0 o stop não parava nada).
     */
    public synchronized void start() throws LineUnavailableException {
        if (running) {
            return;
        }
        AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) {
            throw new LineUnavailableException("Nenhum microfone compatível (44,1 kHz mono) encontrado");
        }
        line = (TargetDataLine) AudioSystem.getLine(info);
        line.open(format);
        line.start();
        running = true;
        captureThread = new Thread(this::captureLoop, "silentsignal-capture");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    public synchronized void stop() {
        running = false;
        if (line != null) {
            line.stop();
            line.close();
            line = null;
        }
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
    }

    public boolean isRunning() {
        return running;
    }

    private void captureLoop() {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        boolean recording = false;
        long silenceMs = 0;
        long recordedMs = 0;
        while (running && line != null) {
            int read = line.read(chunk, 0, chunk.length);
            if (read <= 0) {
                continue;
            }
            double[] samples = WavFile.pcm16ToSamples(
                    java.util.Arrays.copyOf(chunk, read - (read % 2)));
            double rms = Dsp.rms(samples, 0, samples.length);
            Listener l = listener;
            if (l != null) {
                l.onFrequency(dominantTone(samples));
            }
            long chunkMs = read / 2 * 1000L / AudioEncoder.SAMPLE_RATE;
            if (rms > 0.02) {
                if (!recording) {
                    recording = true;
                    buffer.reset();
                    recordedMs = 0;
                }
                silenceMs = 0;
                buffer.write(chunk, 0, read - (read % 2));
                recordedMs += chunkMs;
            } else if (recording) {
                buffer.write(chunk, 0, read - (read % 2));
                silenceMs += chunkMs;
                recordedMs += chunkMs;
                if (silenceMs >= 600 || recordedMs >= MAX_CAPTURE_SECONDS * 1000L) {
                    recording = false;
                    byte[] captured = buffer.toByteArray();
                    buffer.reset();
                    deliverCaptured(captured);
                }
            }
        }
    }

    private void deliverCaptured(byte[] pcm) {
        Listener l = listener;
        if (l == null) {
            return;
        }
        try {
            l.onDecoded(decodePcm(pcm));
        } catch (DecodeException e) {
            l.onError(e.getMessage());
        }
    }

    private double dominantTone(double[] samples) {
        double best = 0.0;
        double bestPower = -1;
        for (double freq : new double[]{AudioEncoder.FREQ_PREAMBLE,
                AudioEncoder.FREQ_0, AudioEncoder.FREQ_1}) {
            double power = Dsp.goertzelPower(samples, 0, samples.length,
                    freq, AudioEncoder.SAMPLE_RATE);
            if (power > bestPower) {
                bestPower = power;
                best = freq;
            }
        }
        return bestPower > 1e-6 ? best : 0.0;
    }
}
