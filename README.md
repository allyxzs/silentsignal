# SilentSignal — Comunicação por Sinais Acústicos

<p align="center">
  <img src="docs/logo.svg" width="150" alt="SilentSignal — anéis de sonar com onda âmbar">
</p>

<p align="center">
  <img alt="CI" src="https://github.com/allyxzs/silentsignal/actions/workflows/ci.yml/badge.svg">
  <img alt="Versão" src="https://img.shields.io/badge/vers%C3%A3o-2.0.0-0b1026">
  <img alt="Java" src="https://img.shields.io/badge/Java-17%2B-ed8b00">
  <img alt="JavaFX" src="https://img.shields.io/badge/JavaFX-21-2dd4bf">
  <img alt="Licença" src="https://img.shields.io/badge/licen%C3%A7a-MIT-green">
</p>

> Mensagens pelo ar, sem rede: o texto vira tons FSK no alto-falante e volta
> a ser texto no microfone do outro aparelho. Sem Wi-Fi, Bluetooth ou internet.

<p align="center">
  <img src="docs/assets/cover.png" width="92%" alt="Capa do SilentSignal com o espectrograma de uma transmissão real">
</p>

## Como funciona

O protocolo 2.0.0 transmite um quadro com sincronização, correção de erros e
integridade — a 1.0.0 não tinha nada disso aplicado e o codificador e o
decodificador nunca se entenderam (ver [CHANGELOG](CHANGELOG.md)).

```
[preâmbulo 700 Hz · 300 ms] [sync 0xD391 · 16 símbolos]
[quadro em Hamming(7,4): versão | flags | tamanho | payload UTF-8 | CRC32]
[silêncio · 120 ms]
```

- **Modulação FSK**: bit 0 = 1200 Hz, bit 1 = 2200 Hz, símbolo de 50 ms
  (20 baud), fase contínua entre símbolos (sem cliques) e envelope suave.
- **Correção de erros**: Hamming(7,4) corrige 1 bit invertido por grupo de 7;
  o CRC32 do quadro detecta o resto. Silêncio e ruído geram erro claro,
  nunca texto inventado.
- **Sincronização**: o decodificador procura o preâmbulo, refina o início dos
  símbolos pela palavra de sync e, se o preâmbulo tiver sido cortado, busca o
  sync no áudio inteiro. Tolera silêncio inicial, ganho baixo, ruído, offset DC
  e gravações a 48 kHz (reamostra para 44,1 kHz).
- **Criptografia opcional**: AES-256-GCM com senha derivada via
  PBKDF2-HMAC-SHA256 (600 mil iterações, sal e IV aleatórios por mensagem).
- **Taxa útil**: ~1,43 bytes/s. Uma frase curta leva ~20 s; o limite é de
  512 bytes UTF-8 por mensagem. É um canal de demonstração/estudo, não um
  substituto de rede.

<p align="center">
  <img src="docs/assets/demo.gif" width="88%" alt="Espectrograma animado da transmissão de 'Olá! Só pelo ar'">
</p>

## Uso rápido (CLI)

Requer JDK 17+ e Maven:

```bash
mvn -DskipTests package
java -jar core/target/silentsignal-core-2.0.0.jar demo "Olá do SilentSignal!"
java -jar core/target/silentsignal-core-2.0.0.jar encode "Olá! Só pelo ar 🔊" mensagem.wav
java -jar core/target/silentsignal-core-2.0.0.jar decode mensagem.wav
java -jar core/target/silentsignal-core-2.0.0.jar analyze mensagem.wav
```

O WAV gerado pode ser tocado em qualquer aparelho enquanto o receptor ouve.
Para criptografar, passe `--key "senha"` ou defina `SILENTSIGNAL_KEY`
(preferível: a senha não fica no histórico do shell) nos dois lados.

<p align="center">
  <img src="docs/assets/terminal.png" width="92%" alt="Saída real da CLI: demo, encode, decode e analyze">
</p>

## Desktop (JavaFX)

```bash
mvn -pl desktop -am javafx:run
```

A estação desktop transmite pelo alto-falante de verdade, ouve o microfone
com parar de verdade, salva/decodifica WAV, mede o ruído ambiente (RMS em
dBFS) e desenha o espectro FFT do sinal codificado.

## O sinal por dentro

<p align="center">
  <img src="docs/assets/espectrograma.png" width="49%" alt="Espectrograma da transmissão real com os tons de 700, 1200 e 2200 Hz">
  <img src="docs/assets/onda.png" width="49%" alt="Forma de onda na virada do preâmbulo de 700 Hz para os símbolos FSK">
</p>

As imagens acima foram geradas do WAV produzido pela própria CLI
(`encode "Olá! Só pelo ar 🔊"`), sem desenho manual. Para gerar o GIF de um
WAV seu: `python3 generate_gif.py mensagem.wav demo.gif "legenda"`
(requer Pillow).

## Arquitetura

```
silentsignal/
├── core/        # Codec FSK, Hamming(7,4), CRC32/SHA-256, AES-GCM, FFT,
│                # Goertzel, WAV, CLI — zero dependências externas
├── desktop/     # Estação JavaFX (transmitir/ouvir/WAV/ruído/espectro)
├── android/     # Constantes compartilhadas + esqueleto da MainActivity
└── docs/        # Logo e assets do README
```

O núcleo não depende mais de TarsosDSP nem BouncyCastle: a 1.0.0 apontava
para `be.tarsos.dsp:TarsosDSP:2.5`, artefato que não existe no Maven Central
— o projeto nunca compilou via Maven. FFT, Goertzel e AES-GCM são
implementados com a biblioteca padrão do Java.

## Testes

```bash
mvn test        # ou: make verify (testes + demo de ida e volta)
```

32 testes cobrem ida e volta (acentos/emoji, mensagem longa), ruído +
silêncio inicial + ganho + offset DC, preâmbulo cortado, símbolo invertido
corrigido pelo Hamming, criptografia (senha errada, adulteração, colisão por
truncamento da 1.0.0), WAV estéreo float a 48 kHz, FFT, medidores e a CLI.

## Limites honestos

- **Velocidade**: 20 baud é lento de propósito (robustez em alto-falante e
  microfone comuns). Mensagens longas levam minutos.
- **Alcance**: depende do alto-falante, do microfone, do volume e do eco da
  sala. A estimativa de alcance do código é grosseira; meça o ruído ambiente
  antes (botão na estação desktop ou `analyze`).
- **Android**: ainda é esqueleto — o núcleo é Java puro e roda no Android,
  mas captura/reprodução (AudioRecord/AudioTrack) e a interface completa não
  foram construídas. O módulo Maven compila só as constantes compartilhadas.
- **Compatibilidade**: o protocolo 2.0.0 não conversa com a 1.0.0 (que, na
  prática, não conversava nem consigo mesma).
- A verificação automática cobre o caminho digital (PCM/WAV/ruído simulado);
  alto-falante → ar → microfone de verdade depende do seu hardware.

## Licença

MIT — veja [LICENSE](LICENSE).
