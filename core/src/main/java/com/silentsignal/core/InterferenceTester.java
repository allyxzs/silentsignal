package com.silentsignal.core;

/**
 * Testes de interferência ambiental.
 * Avalia ruído de fundo antes de iniciar transmissões.
 */
public class InterferenceTester {

    public interface ResultListener {
        void onLevel(double rms);
    }

    public void measure(int ms, ResultListener listener) {
        // Simulação de medição de nível de ruído ambiente
        new Thread(() -> {
            try { Thread.sleep(ms); } catch (InterruptedException e) { }
            listener.onLevel(Math.random() * 100);
        }).start();
    }
}