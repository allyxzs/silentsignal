package com.silentsignal.android;

import com.silentsignal.core.App;
import com.silentsignal.core.AudioEncoder;

/**
 * Constantes compartilhadas com o app Android, derivadas do núcleo para nunca
 * divergirem do protocolo (na 1.0.0 eram números copiados à mão).
 */
public final class AndroidConfig {
    public static final String BRAND = "SilentSignal";
    public static final String VERSION = App.VERSION;
    public static final boolean DEFAULT_ENCRYPTION = false;
    public static final double DEFAULT_FREQ_PREAMBLE = AudioEncoder.FREQ_PREAMBLE;
    public static final double DEFAULT_FREQ_0 = AudioEncoder.FREQ_0;
    public static final double DEFAULT_FREQ_1 = AudioEncoder.FREQ_1;
    public static final int SAMPLE_RATE = AudioEncoder.SAMPLE_RATE;
    public static final int MAX_MESSAGE_BYTES = AudioEncoder.MAX_MESSAGE_BYTES;

    private AndroidConfig() {}
}
