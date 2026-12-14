# Changelog

## 2.0.0 — 2026-12-14

Super update: o projeto passa a compilar, transmitir e decodificar de verdade.
A versão sobe para 2.0.0 porque o protocolo no ar mudou por completo.

### O que estava quebrado na 1.0.0 (reproduzido antes de corrigir)

- **Nunca compilou via Maven**: dependia de `be.tarsos.dsp:TarsosDSP:2.5`,
  artefato inexistente no Maven Central (404). O módulo Android também
  entrava no reactor importando `android.*` sem SDK.
- **Codificador e decodificador incompatíveis**: o encoder emitia símbolos de
  50 ms sem tamanho nem sync; o decoder adicionava 1 bit por callback de pitch
  (buffer de ~23 ms), contava o preâmbulo como bits 0, nunca conferia o CRC,
  nunca descriptografava e montava o texto como `(char) byte` — "olá" viraria
  "olÃ¡". O `stop()` não parava a captura e os bits nunca eram limpos.
- **Desktop mentia**: "Transmitir" só codificava e escrevia no log, sem tocar
  som; "Ouvir" não tinha parar e mexia na interface fora da thread do JavaFX.
- **Criptografia fraca**: AES-128-ECB determinístico, sem autenticação, com a
  senha truncada/preenchida com zeros (senhas diferentes colidiam) e chave
  vazia aceita.
- **Medições falsas**: o teste de interferência devolvia `Math.random() * 100`;
  o "FFT" era detector de pitch com amplitude sempre 0; `RangeSpeedMeter`
  lançava NullPointerException sem `start()`.
- **README com imagem quebrada**: `docs/demo.gif` nunca existiu,
  `generate_gif.py` era placeholder, capturas eram mockups SVG e o manifesto
  Android referenciava ícone/tema inexistentes.

### Novo

- **Protocolo v2**: preâmbulo de 700 Hz, sync `0xD391`, quadro
  versão|flags|tamanho|payload UTF-8|CRC32 em Hamming(7,4) (corrige 1 bit por
  grupo), FSK 1200/2200 Hz a 20 baud com fase contínua.
- **Decodificador Goertzel** com busca de preâmbulo/sync: tolera silêncio
  inicial, ruído, ganho baixo, offset DC, preâmbulo cortado e gravação a
  48 kHz; erro claro em vez de texto inventado; captura de microfone com
  início/fim de verdade e entrega por silêncio.
- **AES-256-GCM** com PBKDF2-HMAC-SHA256 (600 mil iterações), sal/IV
  aleatórios e autenticação; senha vazia rejeitada.
- **Núcleo sem dependências externas** (FFT radix-2, Goertzel, WAV PCM/float
  estéreo com reamostragem, SHA-256) e **CLI** `encode`/`decode`/`analyze`/
  `demo`/`info` no jar do core.
- **Estação desktop** completa: transmitir/ouvir de verdade, salvar e
  decodificar WAV, medir ruído real, espectro FFT do sinal, contador com
  estimativa de duração.
- Medição de interferência real (RMS/pico em dBFS), medidor de velocidade com
  guardas e estimativas do protocolo, `generate_gif.py` gerando o
  espectrograma animado de um WAV real, Makefile (`make verify`), CI e
  32 testes (eram 3).

### Limites

- Android continua esqueleto (núcleo pronto, sem AudioRecord/AudioTrack).
- Protocolo 2.0.0 incompatível com a 1.0.0.

## 1.0.0

- Release inicial (encoder FSK, decoder por pitch, desktop e Android
  esqueleto) — ver a lista de problemas acima.
