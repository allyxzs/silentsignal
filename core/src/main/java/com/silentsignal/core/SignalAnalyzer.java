package com.silentsignal.core;

import be.tarsos.dsp.AudioDispatcher;
import be.tarsos.dsp.io.jvm.AudioDispatcherFactory;
import be.tarsos.dsp.pitch.PitchDetectionHandler;
import be.tarsos.dsp.pitch.PitchDetectionResult;

import javax.sound.sampled.AudioFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Visualização de frequências em tempo real (FFT).
 */
public class SignalAnalyzer {

    public interface FrequencyListener {
        void onFrequency(double freq, double amplitude);
    }

    private List<FrequencyListener> listeners = new ArrayList<>();

    public void addListener(FrequencyListener l) {
        listeners.add(l);
    }

    public void start() {
        AudioDispatcher dispatcher = AudioDispatcherFactory.fromDefaultMicrophone(1024, 0);
        dispatcher.addAudioProcessor(new be.tarsos.dsp.pitch.PitchProcessor(
                be.tarsos.dsp.pitch.PitchProcessor.PitchEstimationAlgorithm.FFT_YIN,
                AudioEncoder.SAMPLE_RATE, 1024, new PitchDetectionHandler() {
            @Override
            public void handlePitch(PitchDetectionResult result, be.tarsos.dsp.AudioEvent event) {
                float pitch = result.getPitch();
                for (FrequencyListener l : listeners) l.onFrequency(pitch, 0);
            }
        }));
        new Thread(dispatcher::run).start();
    }
}