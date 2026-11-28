package com.silentsignal.android;

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import android.widget.TextView;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText("SilentSignal — Comunicação por Sinais Acústicos\nAndroid app stub pronto para integração com core");
        setContentView(tv);
    }
}