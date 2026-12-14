package com.silentsignal.desktop;

import com.silentsignal.core.App;
import com.silentsignal.core.AudioDecoder;
import com.silentsignal.core.AudioEncoder;
import com.silentsignal.core.InterferenceTester;
import com.silentsignal.core.SignalAnalyzer;
import com.silentsignal.core.Transceiver;
import com.silentsignal.core.WavFile;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Estação desktop do SilentSignal — identidade "sonar noturno": índigo
 * profundo, verde-água dos tons e âmbar de alerta. Sem fontes externas.
 *
 * <p>Na 1.0.0 o botão Transmitir só codificava e escrevia "Transmitido" no
 * log sem tocar som nenhum, e o Ouvir nunca parava. Agora transmite pelo
 * alto-falante, ouve/parar alterna de verdade e os callbacks do microfone
 * voltam para a thread da interface com {@code Platform.runLater}.
 */
public class MainApp extends Application {

    private static final String BG = "#0b1026";
    private static final String PANEL = "#141b3d";
    private static final String INK = "#e8ecff";
    private static final String MUTED = "#93a0d4";
    private static final String TEAL = "#2dd4bf";
    private static final String AMBER = "#fbbf24";

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "silentsignal-desktop-worker");
        t.setDaemon(true);
        return t;
    });

    private TextArea input;
    private Label counter;
    private CheckBox encryptCheck;
    private PasswordField keyField;
    private Button transmitButton;
    private Button listenButton;
    private TextArea log;
    private Canvas spectrumCanvas;
    private Label statusLabel;

    private Transceiver transceiver;
    private boolean listening;

    @Override
    public void start(Stage stage) {
        Label title = new Label("SilentSignal");
        title.setStyle("-fx-font-size: 26px; -fx-font-weight: bold; -fx-text-fill: " + INK + ";");
        Label subtitle = new Label("Comunicação por sinais acústicos — sem rede, só pelo ar · v"
                + App.VERSION);
        subtitle.setStyle("-fx-text-fill: " + MUTED + ";");

        input = new TextArea();
        input.setPromptText("Mensagem a transmitir (até " + AudioEncoder.MAX_MESSAGE_BYTES
                + " bytes UTF-8)");
        input.setPrefRowCount(3);
        input.setWrapText(true);
        counter = new Label();
        counter.setStyle("-fx-text-fill: " + MUTED + ";");
        input.textProperty().addListener((obs, old, text) -> updateCounter());

        encryptCheck = new CheckBox("Criptografar (AES-256-GCM)");
        encryptCheck.setStyle("-fx-text-fill: " + INK + ";");
        keyField = new PasswordField();
        keyField.setPromptText("Senha compartilhada");
        keyField.setDisable(true);
        encryptCheck.selectedProperty().addListener((obs, old, on) -> {
            keyField.setDisable(!on);
            updateCounter();
        });
        HBox cryptoRow = new HBox(10, encryptCheck, keyField);
        HBox.setHgrow(keyField, Priority.ALWAYS);

        transmitButton = new Button("Transmitir pelo alto-falante");
        transmitButton.setStyle(buttonStyle(TEAL, "#06231f"));
        transmitButton.setOnAction(e -> transmit());
        listenButton = new Button("Ouvir microfone");
        listenButton.setStyle(buttonStyle(PANEL, INK));
        listenButton.setOnAction(e -> toggleListen());
        Button saveWav = new Button("Salvar WAV");
        saveWav.setStyle(buttonStyle(PANEL, INK));
        saveWav.setOnAction(e -> saveWav(stage));
        Button openWav = new Button("Decodificar WAV");
        openWav.setStyle(buttonStyle(PANEL, INK));
        openWav.setOnAction(e -> openWav(stage));
        Button noise = new Button("Medir ruído");
        noise.setStyle(buttonStyle(PANEL, INK));
        noise.setOnAction(e -> measureNoise());
        HBox actions = new HBox(8, transmitButton, listenButton, saveWav, openWav, noise);

        Label spectrumTitle = new Label("Espectro do sinal codificado (FFT) — preâmbulo 700 Hz · "
                + "bit 0 = 1200 Hz · bit 1 = 2200 Hz");
        spectrumTitle.setStyle("-fx-text-fill: " + MUTED + "; -fx-font-size: 11px;");
        spectrumCanvas = new Canvas(760, 150);
        drawSpectrum(null);

        statusLabel = new Label("Pronto.");
        statusLabel.setStyle("-fx-text-fill: " + AMBER + ";");

        log = new TextArea();
        log.setEditable(false);
        log.setWrapText(true);
        log.setPrefRowCount(8);
        VBox.setVgrow(log, Priority.ALWAYS);

        VBox root = new VBox(10, title, subtitle, input, counter, cryptoRow, actions,
                spectrumTitle, spectrumCanvas, statusLabel, log);
        root.setPadding(new Insets(18));
        root.setStyle("-fx-background-color: " + BG + ";"
                + "-fx-font-family: 'DejaVu Sans', sans-serif;");
        String fieldStyle = "-fx-control-inner-background: " + PANEL + "; -fx-text-fill: " + INK
                + "; -fx-prompt-text-fill: " + MUTED + "; -fx-background-color: " + PANEL + ";";
        input.setStyle(fieldStyle);
        log.setStyle(fieldStyle);
        keyField.setStyle(fieldStyle);

        updateCounter();
        stage.setScene(new Scene(root, 800, 680));
        stage.setTitle("SilentSignal — estação acústica");
        stage.setOnCloseRequest(e -> shutdown());
        stage.show();
    }

    private String buttonStyle(String bg, String fg) {
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + fg
                + "; -fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 8 14 8 14;";
    }

    private void updateCounter() {
        int bytes = input.getText().getBytes(StandardCharsets.UTF_8).length;
        AudioEncoder encoder = new AudioEncoder(false, null);
        double seconds = bytes == 0 ? 0
                : encoder.estimateSeconds(input.getText())
                        + (encryptCheck.isSelected() ? 47 * 14 * 0.05 : 0);
        counter.setText(bytes + " / " + AudioEncoder.MAX_MESSAGE_BYTES + " bytes UTF-8"
                + (bytes > 0 ? String.format(" · transmissão de ~%.1f s a 20 baud", seconds) : ""));
        counter.setStyle("-fx-text-fill: "
                + (bytes > AudioEncoder.MAX_MESSAGE_BYTES ? AMBER : MUTED) + ";");
    }

    private AudioEncoder currentEncoder() {
        boolean encrypt = encryptCheck.isSelected();
        return new AudioEncoder(encrypt, encrypt ? keyField.getText() : null);
    }

    private void transmit() {
        String message = input.getText();
        transmitButton.setDisable(true);
        status("Transmitindo… aproxime o aparelho receptor.");
        worker.submit(() -> {
            try (Transceiver tx = new Transceiver(encryptCheck.isSelected(),
                    encryptCheck.isSelected() ? keyField.getText() : null)) {
                byte[] pcm = tx.encoder().encode(message);
                Platform.runLater(() -> drawSpectrum(WavFile.pcm16ToSamples(pcm)));
                Transceiver.TransmissionReport report = tx.playPcm(pcm);
                appendLog(String.format("Transmitido (%.1f s de áudio): %s",
                        report.durationSeconds(), message));
                status("Transmissão concluída.");
            } catch (Exception ex) {
                appendLog("Erro ao transmitir: " + ex.getMessage());
                status("Falha na transmissão.");
            } finally {
                Platform.runLater(() -> transmitButton.setDisable(false));
            }
        });
    }

    private void toggleListen() {
        if (listening) {
            if (transceiver != null) {
                transceiver.stopListening();
            }
            listening = false;
            listenButton.setText("Ouvir microfone");
            status("Escuta encerrada.");
            return;
        }
        try {
            transceiver = new Transceiver(encryptCheck.isSelected(),
                    encryptCheck.isSelected() ? keyField.getText() : null);
            transceiver.setDecoderListener(new AudioDecoder.Listener() {
                @Override
                public void onMessage(String message) {
                    appendLog("Recebido: " + message);
                }

                @Override
                public void onDecoded(AudioDecoder.DecodedMessage decoded) {
                    appendLog(String.format("Recebido%s: %s  [erros corrigidos: %d · confiança %.0f%%]",
                            decoded.encrypted() ? " (criptografado)" : "",
                            decoded.message(), decoded.correctedErrors(),
                            decoded.confidence() * 100));
                    status("Mensagem recebida.");
                }

                @Override
                public void onFrequency(double freq) {
                    if (freq > 0) {
                        status(String.format("Ouvindo… tom dominante %.0f Hz", freq));
                    }
                }

                @Override
                public void onError(String error) {
                    appendLog("Sinal ouvido mas não decodificado: " + error);
                }
            });
            transceiver.startListening();
            listening = true;
            listenButton.setText("Parar de ouvir");
            status("Ouvindo o microfone… transmita do outro aparelho.");
        } catch (Exception ex) {
            appendLog("Erro ao ouvir: " + ex.getMessage());
            status("Microfone indisponível.");
        }
    }

    private void saveWav(Stage stage) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Salvar mensagem como WAV");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Áudio WAV", "*.wav"));
        chooser.setInitialFileName("mensagem.wav");
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }
        worker.submit(() -> {
            try {
                byte[] pcm = currentEncoder().encode(input.getText());
                WavFile.write(file.toPath(), pcm);
                Platform.runLater(() -> drawSpectrum(WavFile.pcm16ToSamples(pcm)));
                appendLog("WAV salvo em " + file.getAbsolutePath()
                        + " — toque em qualquer aparelho para o receptor ouvir.");
            } catch (Exception ex) {
                appendLog("Erro ao salvar WAV: " + ex.getMessage());
            }
        });
    }

    private void openWav(Stage stage) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Decodificar WAV gravado");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Áudio WAV", "*.wav"));
        File file = chooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        worker.submit(() -> {
            try {
                AudioDecoder decoder = new AudioDecoder();
                if (encryptCheck.isSelected()) {
                    decoder.setKey(keyField.getText());
                }
                AudioDecoder.DecodedMessage decoded = decoder.decodeWav(file.toPath());
                appendLog("Decodificado de " + file.getName() + ": " + decoded.message());
            } catch (Exception ex) {
                appendLog("Não decodificou " + file.getName() + ": " + ex.getMessage());
            }
        });
    }

    private void measureNoise() {
        status("Medindo o ruído ambiente por 1 s…");
        new InterferenceTester().measureMicrophone(1000, new InterferenceTester.ResultListener() {
            @Override
            public void onResult(InterferenceTester.Report report) {
                appendLog(String.format("Ruído ambiente: %.1f dBFS RMS (pico %.1f dBFS) — %s",
                        report.rmsDbfs(), report.peakDbfs(), report.level().description()));
                status(report.suitableForTransmission()
                        ? "Ambiente ok para transmitir." : "Ambiente barulhento demais.");
            }

            @Override
            public void onError(String error) {
                appendLog("Erro ao medir ruído: " + error);
            }
        });
    }

    /** Desenha o espectro médio do sinal codificado (0–4 kHz). */
    private void drawSpectrum(double[] samples) {
        GraphicsContext g = spectrumCanvas.getGraphicsContext2D();
        double w = spectrumCanvas.getWidth();
        double h = spectrumCanvas.getHeight();
        g.setFill(Color.web(PANEL));
        g.fillRect(0, 0, w, h);
        // Grades dos tons do protocolo
        g.setStroke(Color.web(MUTED, 0.35));
        for (double freq : new double[]{AudioEncoder.FREQ_PREAMBLE,
                AudioEncoder.FREQ_0, AudioEncoder.FREQ_1}) {
            double x = freq / 4000.0 * w;
            g.strokeLine(x, 0, x, h);
            g.setFill(Color.web(MUTED));
            g.fillText(String.format("%.0f", freq), x + 3, 12);
        }
        if (samples == null || samples.length < SignalAnalyzer.FFT_SIZE) {
            g.setFill(Color.web(MUTED));
            g.fillText("Transmita ou salve um WAV para ver o espectro do sinal.", 12, h / 2);
            return;
        }
        // Média dos espectros ao longo do sinal inteiro.
        double[] average = null;
        int frames = 0;
        for (int off = 0; off + SignalAnalyzer.FFT_SIZE <= samples.length;
             off += SignalAnalyzer.FFT_SIZE / 2) {
            SignalAnalyzer.Spectrum spectrum = SignalAnalyzer.analyze(samples, off);
            if (average == null) {
                average = new double[spectrum.magnitudesDb().length];
            }
            for (int i = 0; i < average.length; i++) {
                average[i] += Math.pow(10.0, spectrum.magnitudesDb()[i] / 20.0);
            }
            frames++;
        }
        if (average == null || frames == 0) {
            return;
        }
        double binHz = (double) AudioEncoder.SAMPLE_RATE / SignalAnalyzer.FFT_SIZE;
        int maxBin = (int) (4000 / binHz);
        g.setFill(Color.web(TEAL));
        double barWidth = w / maxBin;
        for (int bin = 1; bin < maxBin; bin++) {
            double magnitude = average[bin] / frames;
            double db = 20 * Math.log10(Math.max(1e-6, magnitude));
            double height = Math.max(0, (db + 70) / 70.0) * (h - 18);
            g.fillRect(bin * barWidth, h - height, Math.max(1, barWidth - 0.5), height);
        }
    }

    private void appendLog(String line) {
        Platform.runLater(() -> log.appendText(line + "\n"));
    }

    private void status(String text) {
        Platform.runLater(() -> statusLabel.setText(text));
    }

    private void shutdown() {
        if (transceiver != null) {
            transceiver.close();
        }
        worker.shutdownNow();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
