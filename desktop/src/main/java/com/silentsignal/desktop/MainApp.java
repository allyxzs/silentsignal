package com.silentsignal.desktop;

import com.silentsignal.core.AudioDecoder;
import com.silentsignal.core.AudioEncoder;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public class MainApp extends Application {

    @Override
    public void start(Stage stage) {
        Label title = new Label("SilentSignal — Comunicação por Sinais Acústicos");
        TextField input = new TextField();
        input.setPromptText("Mensagem a transmitir");
        Button send = new Button("Transmitir");
        TextArea log = new TextArea();
        log.setEditable(false);

        send.setOnAction(e -> {
            AudioEncoder enc = new AudioEncoder(false, "");
            byte[] audio = enc.encode(input.getText());
            log.appendText("Transmitido: " + input.getText() + " (" + audio.length + " bytes)\n");
        });

        AudioDecoder dec = new AudioDecoder();
        dec.setListener(new AudioDecoder.Listener() {
            @Override public void onMessage(String message) { log.appendText("Recebido: " + message + "\n"); }
            @Override public void onFrequency(double freq) { /* visualizador */ }
        });

        Button listen = new Button("Ouvir");
        listen.setOnAction(e -> dec.start());

        VBox root = new VBox(10, title, input, send, listen, log);
        root.setStyle("-fx-padding: 20;");
        stage.setScene(new Scene(root, 480, 400));
        stage.setTitle("SilentSignal");
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}