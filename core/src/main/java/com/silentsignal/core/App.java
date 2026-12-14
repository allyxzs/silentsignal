package com.silentsignal.core;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * CLI do núcleo SilentSignal.
 *
 * <pre>
 * java -jar silentsignal-core-2.0.0.jar encode "olá" mensagem.wav [--key senha]
 * java -jar silentsignal-core-2.0.0.jar decode mensagem.wav [--key senha]
 * java -jar silentsignal-core-2.0.0.jar analyze mensagem.wav
 * java -jar silentsignal-core-2.0.0.jar demo ["mensagem"] [--key senha]
 * java -jar silentsignal-core-2.0.0.jar info
 * </pre>
 * A senha também pode vir da variável de ambiente {@code SILENTSIGNAL_KEY}
 * (preferível: não fica no histórico do shell).
 */
public class App {

    public static final String VERSION = "2.0.0";

    public static void main(String[] args) {
        // Saída sempre em UTF-8, mesmo em terminal com locale C/ASCII.
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        System.exit(run(args, out, err));
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 0) {
            usage(err);
            return 2;
        }
        try {
            return switch (args[0]) {
                case "encode" -> encode(args, out);
                case "decode" -> decode(args, out);
                case "analyze" -> analyze(args, out);
                case "demo" -> demo(args, out);
                case "info" -> info(out);
                case "help", "--help", "-h" -> {
                    usage(out);
                    yield 0;
                }
                default -> {
                    err.println("Comando desconhecido: " + args[0]);
                    usage(err);
                    yield 2;
                }
            };
        } catch (IllegalArgumentException | IOException | AudioDecoder.DecodeException e) {
            err.println("Erro: " + e.getMessage());
            return 1;
        }
    }

    private record Parsed(List<String> positional, String key) {}

    private static Parsed parse(String[] args) {
        List<String> positional = new ArrayList<>();
        String key = System.getenv("SILENTSIGNAL_KEY");
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--key")) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--key precisa de um valor");
                }
                key = args[++i];
            } else if (args[i].startsWith("--")) {
                throw new IllegalArgumentException("Opção desconhecida: " + args[i]);
            } else {
                positional.add(args[i]);
            }
        }
        return new Parsed(positional, key);
    }

    private static int encode(String[] args, PrintStream out) throws IOException {
        Parsed parsed = parse(args);
        if (parsed.positional().size() != 2) {
            throw new IllegalArgumentException("Uso: encode \"mensagem\" arquivo.wav [--key senha]");
        }
        String message = parsed.positional().get(0);
        Path file = Path.of(parsed.positional().get(1));
        AudioEncoder encoder = new AudioEncoder(parsed.key() != null, parsed.key());
        byte[] pcm = encoder.encode(message);
        WavFile.write(file, pcm);
        out.printf("Mensagem codificada em %s%n", file);
        out.printf("  bytes UTF-8: %d%s%n",
                message.getBytes(StandardCharsets.UTF_8).length,
                parsed.key() != null ? " (criptografada com AES-256-GCM)" : "");
        out.printf("  duração do áudio: %.2f s%n", pcm.length / 2.0 / AudioEncoder.SAMPLE_RATE);
        out.printf("  SHA-256 do PCM: %s%n", Checksum.sha256Hex(pcm));
        return 0;
    }

    private static int decode(String[] args, PrintStream out)
            throws IOException, AudioDecoder.DecodeException {
        Parsed parsed = parse(args);
        if (parsed.positional().size() != 1) {
            throw new IllegalArgumentException("Uso: decode arquivo.wav [--key senha]");
        }
        AudioDecoder decoder = new AudioDecoder();
        decoder.setKey(parsed.key());
        AudioDecoder.DecodedMessage decoded = decoder.decodeWav(Path.of(parsed.positional().get(0)));
        out.println(decoded.message());
        out.printf("[criptografada: %s | erros corrigidos: %d | confiança: %.0f%%]%n",
                decoded.encrypted() ? "sim" : "não",
                decoded.correctedErrors(), decoded.confidence() * 100);
        return 0;
    }

    private static int analyze(String[] args, PrintStream out) throws IOException {
        Parsed parsed = parse(args);
        if (parsed.positional().size() != 1) {
            throw new IllegalArgumentException("Uso: analyze arquivo.wav");
        }
        WavFile.WavData wav = WavFile.read(Path.of(parsed.positional().get(0)));
        double[] samples = WavFile.resampleToProtocolRate(wav);
        InterferenceTester.Report noise = InterferenceTester.analyze(samples);
        // Espectro do trecho mais forte (onde o sinal mora).
        int bestOffset = 0;
        double bestRms = -1;
        for (int off = 0; off + SignalAnalyzer.FFT_SIZE <= samples.length;
             off += SignalAnalyzer.FFT_SIZE) {
            double rms = Dsp.rms(samples, off, SignalAnalyzer.FFT_SIZE);
            if (rms > bestRms) {
                bestRms = rms;
                bestOffset = off;
            }
        }
        SignalAnalyzer.Spectrum spectrum = SignalAnalyzer.analyze(samples, bestOffset);
        out.printf("Arquivo: %s%n", parsed.positional().get(0));
        out.printf("  taxa original: %d Hz | duração: %.2f s%n",
                wav.sampleRate(), wav.durationSeconds());
        out.printf("  nível RMS: %.1f dBFS | pico: %.1f dBFS%n", noise.rmsDbfs(), noise.peakDbfs());
        out.printf("  frequência dominante (trecho mais forte): %.0f Hz%n",
                spectrum.dominantFrequencyHz());
        out.printf("  tons do protocolo: preâmbulo %.0f Hz (%.1f dB), bit 0 %.0f Hz (%.1f dB),"
                        + " bit 1 %.0f Hz (%.1f dB)%n",
                AudioEncoder.FREQ_PREAMBLE, spectrum.magnitudeDbAt(AudioEncoder.FREQ_PREAMBLE),
                AudioEncoder.FREQ_0, spectrum.magnitudeDbAt(AudioEncoder.FREQ_0),
                AudioEncoder.FREQ_1, spectrum.magnitudeDbAt(AudioEncoder.FREQ_1));
        return 0;
    }

    /**
     * Ida e volta completa sem hardware: codifica, mistura ruído determinístico,
     * silêncio inicial e ganho menor, e decodifica de volta.
     */
    private static int demo(String[] args, PrintStream out) throws AudioDecoder.DecodeException {
        Parsed parsed = parse(args);
        String message = parsed.positional().isEmpty()
                ? "Olá do SilentSignal! Comunicação sem rede, só pelo ar."
                : String.join(" ", parsed.positional());
        AudioEncoder encoder = new AudioEncoder(parsed.key() != null, parsed.key());
        byte[] pcm = encoder.encode(message);
        double[] clean = WavFile.pcm16ToSamples(pcm);

        int leadingSilence = (int) (0.37 * AudioEncoder.SAMPLE_RATE);
        double[] noisy = new double[leadingSilence + clean.length];
        Random random = new Random(42);
        for (int i = 0; i < noisy.length; i++) {
            double signal = i < leadingSilence ? 0.0 : clean[i - leadingSilence] * 0.6;
            noisy[i] = signal + random.nextGaussian() * 0.02 + 0.01; // ruído + DC
        }
        AudioDecoder decoder = new AudioDecoder();
        decoder.setKey(parsed.key());
        AudioDecoder.DecodedMessage decoded = decoder.decodeSamples(noisy);

        out.printf("SilentSignal %s — demo de ida e volta (sem hardware)%n", VERSION);
        out.printf("  enviada : %s%n", message);
        out.printf("  recebida: %s%n", decoded.message());
        out.printf("  duração do sinal: %.2f s | símbolos: %d | erros corrigidos: %d"
                        + " | confiança: %.0f%%%n",
                pcm.length / 2.0 / AudioEncoder.SAMPLE_RATE, decoded.symbols(),
                decoded.correctedErrors(), decoded.confidence() * 100);
        boolean ok = decoded.message().equals(message);
        out.println(ok ? "  resultado: OK — mensagem íntegra apesar do ruído"
                : "  resultado: FALHOU — mensagem divergiu");
        return ok ? 0 : 1;
    }

    private static int info(PrintStream out) {
        out.printf("SilentSignal %s — comunicação por sinais acústicos (FSK)%n", VERSION);
        out.printf("  protocolo: v%d, preâmbulo %.0f Hz, bit 0 = %.0f Hz, bit 1 = %.0f Hz,"
                        + " símbolo de %d ms%n",
                AudioEncoder.PROTOCOL_VERSION, AudioEncoder.FREQ_PREAMBLE,
                AudioEncoder.FREQ_0, AudioEncoder.FREQ_1, AudioEncoder.BIT_DURATION_MS);
        out.printf("  quadro: sync + Hamming(7,4) + CRC32; criptografia opcional AES-256-GCM%n");
        out.printf("  taxa útil teórica: %.2f bytes/s | mensagem máxima: %d bytes UTF-8%n",
                RangeSpeedMeter.theoreticalBytesPerSecond(), AudioEncoder.MAX_MESSAGE_BYTES);
        return 0;
    }

    private static void usage(PrintStream out) {
        out.println("SilentSignal " + VERSION + " — uso:");
        out.println("  encode \"mensagem\" arquivo.wav [--key senha]");
        out.println("  decode arquivo.wav [--key senha]");
        out.println("  analyze arquivo.wav");
        out.println("  demo [\"mensagem\"] [--key senha]");
        out.println("  info");
        out.println("A senha também pode vir de SILENTSIGNAL_KEY.");
    }
}
