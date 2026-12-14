package com.silentsignal.android;

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Tela inicial do app Android. Ainda é um esqueleto: o núcleo (codec FSK,
 * Hamming, AES-GCM) já é Java puro e roda no Android, mas a captura/reprodução
 * via AudioRecord/AudioTrack e a interface completa ficam para uma próxima
 * rodada — por isso o módulo Maven compila só as constantes compartilhadas e
 * este arquivo fica fora da compilação (precisa do SDK do Android).
 */
public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText(AndroidConfig.BRAND + " " + AndroidConfig.VERSION
                + " — Comunicação por Sinais Acústicos\n"
                + "Núcleo pronto para integração (FSK "
                + (int) AndroidConfig.DEFAULT_FREQ_0 + "/"
                + (int) AndroidConfig.DEFAULT_FREQ_1 + " Hz); "
                + "interface Android em construção.");
        setContentView(tv);
    }
}
