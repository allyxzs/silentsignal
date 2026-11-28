# SilentSignal — Comunicação por Sinais Acústicos

<p align="center">
  <img src="docs/logo.svg" width="180" alt="SilentSignal Logo">
</p>

> Transmissão de pequenas mensagens e informações utilizando ondas sonoras emitidas pelos alto-falantes e captadas pelos microfones. Funciona sem rede, Bluetooth ou outros mecanismos convencionais.

## Visão Geral

SilentSignal é um aplicativo experimental que codifica mensagens em áudio e as decodifica no dispositivo receptor, permitindo comunicação ponto-a-ponto por sinais acústicos.

## Funcionalidades

- Codificação de mensagens em áudio
- Decodificação de sinais acústicos
- Comunicação entre dispositivos
- Correção de erros de transmissão (Reed-Solomon / Hamming)
- Visualização de frequências (FFT em tempo real)
- Testes de interferência ambiental
- Verificação de integridade (CRC32 / SHA-256)
- Criptografia opcional (AES-128)
- Medição de alcance e velocidade

## Stack

- Java 17+
- Java Sound API (`javax.sound.sampled`)
- TarsosDSP (análise de áudio / FFT)
- JavaFX (interface desktop)
- Android (app móvel)

## Arquitetura

```
silentsignal/
├── core/        # Codificação/decodificação, correção de erros, criptografia
├── desktop/     # App JavaFX
├── android/     # App Android
└── tests/       # Testes unitários
```

## Capturas

<p align="center">
  <img src="docs/screenshot1.svg" width="46%" alt="Tela principal — transmissão">
  <img src="docs/screenshot2.svg" width="46%" alt="Visualizador de frequências FFT">
</p>

<p align="center">
  <img src="docs/demo.gif" width="70%" alt="Demonstração de transmissão acústica">
</p>

> As capturas em `docs/` são geradas a partir do app em execução (`docs/ui-preview.html` mostra o mockup da interface).

## Licença

MIT
