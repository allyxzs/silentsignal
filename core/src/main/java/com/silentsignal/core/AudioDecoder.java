package com.silentsignal.core;

import be.tarsos.dsp.AudioDispatcher;
import be.tarsos.dsp.io.jvm.AudioDispatcherFactory;
import be.tarsos.dsp.pitch.PitchDetectionHandler;
import be.tarsos.dsp.pitch.PitchDetectionResult;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodifica sinais acústicos capturados pelo microfone usando TarsosDSP.
 */
public class AudioDecoder {

    private final List<Byte> decodedBits = new ArrayList<>();
    private volatile boolean running = false;

    public interface Listener {
        void onMessage(String message);
        void onFrequency(double freq);
    }

    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void start() {
        running = true;
        AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
        AudioDispatcher dispatcher = AudioDispatcherFactory.fromDefaultMicrophone(1024, 0);

        dispatcher.addAudioProcessor(new be.tarsos.dsp.pitch.PitchProcessor(
                be.tarsos.dsp.pitch.PitchProcessor.PitchEstimationAlgorithm.FFT_YIN,
                AudioEncoder.SAMPLE_RATE, 1024, new PitchDetectionHandler() {
            @Override
            public void handlePitch(PitchDetectionResult result, be.tarsos.dsp.AudioEvent event) {
                float pitch = result.getPitch();
                if (listener != null) listener.onFrequency(pitch);
                if (pitch > 0) {
                    byte bit = (pitch > 1700) ? (byte) 1 : (byte) 0;
                    decodedBits.add(bit);
                }
            }
        }));

        new Thread(() -> {
            dispatcher.run();
            if (running) reconstruct();
        }).start();
    }

    public void stop() {
        running = false;
    }

    private void reconstruct() {
        // agrupa bits em bytes
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 8 <= decodedBits.size(); i += 8) {
            int val = 0;
            for (int j = 0; j < 8; j++) val = (val << 1) | decodedBits.get(i + j);
            sb.append((char) val);
        }
        if (listener != null) listener.onMessage(sb.toString());
    }
}