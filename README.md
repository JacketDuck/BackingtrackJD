# Background JD

Plugin VST3 open source que gera, proceduralmente, loops de background
musical em MIDI no estilo math rock/Polyphia — melodia, acordes, baixo e
bateria em camadas selecionáveis — para o músico tocar por cima.

- **Windows primeiro:** plugin VST3 (JUCE/C++) com preview sincronizado
  com a DAW e exportação MIDI (drag & drop / .mid).
- **Android depois:** app standalone (APK) reaproveitando o mesmo núcleo
  de geração.
- **Tudo gratuito/open source**, licença GPLv3.

## Estado

Fase 0: núcleo de geração em C++17 sem dependências (`core/`), com testes
de determinismo por seed e validade musical. Requisitos completos em
[`docs/01-requisitos.md`](docs/01-requisitos.md).

## Build do núcleo (desenvolvimento)

```sh
cmake -B build && cmake --build build
ctest --test-dir build
./build/backgroundjd_cli 42 0.30 exemplo.mid
```

Binários finais (VST3/APK) serão compilados via GitHub Actions.
