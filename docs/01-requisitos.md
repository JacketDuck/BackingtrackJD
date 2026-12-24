# Documento de Requisitos — Background JD

Versão: 0.2 — 2026-12-23
Status: aprovado pelo Wesley; núcleo de geração implementado e validado
por audição de exemplos (Fase 0 concluída)

## 1. Visão do produto

Plugin VST3 open source que gera, do zero e 100% proceduralmente, loops de
background musical em MIDI no estilo Polyphia/math rock com groove trap,
para o músico tocar guitarra por cima sem compor o fundo do zero.

Referências de estilo (inspiração, sem copiar material existente):
- Guitar backing tracks estilo Polyphia do YouTube: progressão simples,
  acordes sustentados, espaço para a guitarra.
- Backing da parte do Tim Henson em "Ojo de la Tormenta": beat trap
  programado, 808 longo, chimbal com rolls, guitarra limpa espaçada.
- Referências enviadas pelo Wesley em 2026-12-23 (analisadas por áudio,
  só estilo, sem copiar notas): "Goose" guitar-less backing (Polyphia),
  "G.O.A.T." guitarless backing, "The Worst" backing com Scott e demo
  Archetype: Tim Henson. Leitura: backing sem guitarra lead, andamento
  rápido (~123–163 BPM, padrão 152), bateria trap densa com chimbal
  aberto e ghost snare, sub forte, pad de synth sustentado sob arpejo
  espaçado e baixo melódico com aproximação cromática e oitavas
  (baixo tocado, não só fundamental).

## 2. Decisões fechadas (2026-12-23)

- Nome: **Background JD**.
- Geração **procedural** com teoria musical; IA só como fase futura opcional.
- Tudo **gratuito/open source**, licença **GPLv3** (exigência do JUCE gratuito).
- Stack: **JUCE (C++17)**, CMake, GitHub desde o início (Wesley prepara o
  repositório; CI compila Windows/Android via GitHub Actions).
- **Windows primeiro** (VST3), depois **Android APK** standalone
  reaproveitando o mesmo núcleo sem alterações. No Android não há VST3
  nem sincronização com DAW: gera, toca preview e exporta/compartilha .mid.
- **Preview interno simples na v1**: timbres básicos embutidos para
  gerar/ouvir/regenerar rápido; destino final é instrumento da DAW.
- **Complexidade padrão simples e tocável**, ajustável no controle.
- **Geração 100% randômica a cada clique**, seed de 64 bits sorteada na
  hora (2^64 seeds; repetição praticamente impossível). Travar a seed é
  opcional, para recuperar uma ideia. Mesma seed + parâmetros = mesmo loop.

## 3. Modos e estilos

### 3.1 Modos
- **Backing (padrão):** só a base — acordes longos/arpejo espaçado, baixo
  longo, groove com pausas. Regra dura: **a base nunca vira lead**,
  independente dos estilos; melodia tapping no Backing vira espaçada com
  fill curto só no último compasso.
- **Full:** base + linha melódica cheia estilo tapping, para quem quer a
  frase pronta.

### 3.2 Estilos independentes por camada
Selecionáveis na mesma seed; cada camada tem RNG próprio derivado da
seed, então trocar o estilo de uma **não altera as notas das outras**.

- **Bateria:** Trap (half-time, caixa no tempo 3, chimbal em
  semicolcheias com rolls) · Rock (groove espaçado, caixa no 2 e 4) ·
  MathRock (bumbo sincopado, ghost notes).
- **Baixo:** 808 trap (fundamental grave e longa, hits travados com o
  bumbo, slide ocasional) · Sustentado (nota longa) · Groove
  (oitavas/quintas).
- **Acordes:** Arpejo espaçado · Sustentado (acorde longo) · Stabs
  sincopados (voicing enxuto no Backing).
- **Melodia:** Espaçada (poucas notas longas) · Tapping · Desligada.
- Camadas ligáveis/desligáveis individualmente (preview e exportação),
  com volume/mute/solo por camada.

Padrão de fábrica aprovado por audição: Backing + bateria Trap + baixo
808 + acordes em arpejo + melodia espaçada, ~145 BPM.

### 3.3 Registros e grave (controláveis no plugin)
- Oitava do baixo/808, dos acordes e da melodia (-2 a +1), independentes.
- Intensidade do **bass boost** (0–100%): velocity e sustentação do 808.
- Padrões aprovados: tudo uma oitava abaixo do registro inicial (base
  grave, melodia sentada junto da base) e boost no máximo, com 808
  audível inclusive em alto-falante de celular (não descer a ponto de
  sumir no aparelho).

## 4. Geração musical

- Loop de 1, 2, 4 ou 8 compassos (padrão 4).
- Tom (12 notas) e escala/modo: maior, menor natural, menor harmônica,
  dórico, frígio, lídio, mixolídio.
- Compasso: 4/4, 7/8, 5/4, 6/8, 3/4. Andamento segue a DAW ou manual.
- **Pool de progressões** por modo (menor: 7; maior/lídio/mixolídio: 5;
  dórico: 4), sorteado pela seed — loops diferentes não compartilham
  sempre os mesmos acordes. Acordes com extensões (7/9).
- **Síncope:** agrupamentos rítmicos 3+3+2, 5+3+5+3 etc. na melodia,
  padrões de stab, bumbo e 808 sincopados variando por compasso,
  ghost notes e fills no último compasso.
- Complexidade (0–100) e humanização (0–100: timing/velocity).
- Espaço é requisito: pausas e notas longas fazem parte do estilo;
  densidade excessiva de notas é defeito, não qualidade.

## 5. Plugin (Fase 1) e app (Fase 3)

### RF01 — Preview e sincronização
- Play/stop do loop em sincronia com o transporte da DAW (tempo,
  compasso, posição); preview com timbres simples embutidos (guitarra
  limpa, 808/sub, bateria trap) com harmônicos suficientes para o grave
  ser audível em qualquer aparelho.
- Saída MIDI em tempo real, canais separados por camada
  (melodia 1, acordes 2, baixo 3, bateria 10).

### RF02 — Parte de guitarra e tablatura
- Sobre a mesma seed, gerar opcionalmente a **parte de guitarra** (lead
  estilo tapping) como camada própria, sem alterar a base.
- Gerar a **tablatura** dessa parte: mapeamento nota→corda/casa tocável
  por programação dinâmica (minimiza deslocamento de mão e saltos de
  corda), com técnicas anotadas (h hammer-on, p pull-off, t tapping,
  / slide), afinação configurável e casa máxima.
- Exportar tablatura no **formato Guitar Pro** (.gp5 na v1, legível pelo
  Guitar Pro 5–8, TuxGuitar e MuseScore; .gp/GPIF avaliado depois), além
  de texto/ASCII e imagem/PDF. Verificação automática obrigatória: cada
  nota da tab (corda+casa+afinação) deve reproduzir exatamente o pitch e
  o tempo da nota MIDI gerada, e o arquivo exportado deve ser relido e
  conferido nota a nota.

### RF03 — Exportação
- Drag & drop do loop inteiro ou de uma camada para a timeline da DAW.
- Exportar .mid formato 1, trilha por camada, tempo/compasso gravados.
- No Android: compartilhar o .mid.

### RF04 — Interface e estado
- Janela redimensionável, visual moderno e escuro, identidade própria
  (sem marca/imagem do Polyphia).
- Controles: gerar (sempre novo), travar seed, modo, estilo por camada,
  tom/escala, compasso, complexidade, oitavas, bass boost, camadas,
  play e exportar. Piano roll simplificado por camada (Fase 2).
- Presets de fábrica e do usuário; estado completo (parâmetros + seed)
  salvo no projeto da DAW e restaurado ao reabrir.

## 6. Requisitos não funcionais

- Custo zero: só ferramentas/bibliotecas gratuitas.
- Performance: geração < 100 ms, CPU desprezível no preview, sem
  alocações no thread de áudio, nunca travar a DAW.
- Compatibilidade: Windows 10/11 64-bit; VST3 testado em FL Studio e
  Reaper na v1.
- Determinismo por seed; privacidade total (sem rede, sem telemetria).
- Acessibilidade: rótulos, contraste, automação dos parâmetros principais.

## 7. Arquitetura

- `core/` — núcleo C++17 **sem dependências**, compartilhado entre VST3
  e APK: teoria musical, progressões, geradores por camada com RNG
  próprio por camada, seed de 64 bits, escrita de MIDI. Nenhuma regra
  musical mora nas cascas.
- `plugin/` — casca VST3/JUCE (Fase 1). `app-android/` — casca
  standalone/JUCE (Fase 3). `ui/` — editor e piano roll.
- `tools/` — CLI de desenvolvimento que gera .mid a partir do núcleo.
- `prototype/` — protótipo Python descartável da Fase 0 (render de
  preview WAV para validação por audição).
- Testes unitários do núcleo fora da DAW: determinismo, validade
  musical, camadas, compassos quebrados, cabeçalho MIDI.
- CI no GitHub Actions: compila/testa o núcleo em Linux e Windows;
  jobs de VST3 (Fase 1) e APK (Fase 3) publicam binários nas releases.
  Desenvolvimento/validação do núcleo em Linux; binários finais saem
  dos runners do GitHub.

## 8. Estado atual (2026-12-23)

- **Fase 0 concluída:** núcleo C++ implementado com modos, estilos por
  camada, groove trap, pool de progressões, síncope, registros e bass
  boost controláveis, seed de 64 bits; testes passando; exemplos .mid/.wav
  ouvidos e aprovados pelo Wesley ("ficou daora") após iterações de
  densidade, registro e grave.
- Estrutura do repositório pronta para subir (README, CMake, CI,
  .gitignore, docs). Aguardando o repositório do Wesley no GitHub.
- **Fase 1 implementada em código (2026-12-23):** casca VST3/JUCE em
  `plugin/` (interface completa, preview sincronizado com a DAW, saída
  MIDI por canal, exportar MIDI/tab, estado salvo no projeto) e job
  `windows-vst3` no CI gerando .vst3 + standalone. Código validado por
  compilação de sintaxe contra o JUCE 8.0.4; o binário Windows sai do
  GitHub Actions assim que o repositório existir.

## 9. Roadmap

- **Fase 1 — MVP VST3:** casca JUCE, preview sincronizado, controles
  completos, exportação .mid/drag & drop, CI publicando o .vst3.
- **Fase 2 — Polimento:** piano roll, presets, automação, mais padrões
  (empréstimos modais, diminutos de passagem), humanização refinada.
- **Fase 3 — App Android (APK):** implementado em 2026-12-23 em
  `app-android/` com todas as funções do plugin (gerar, modos, estilos
  por camada, tom/escala/compasso, complexidade, oitavas, bass boost,
  humanização, andamento manual, camadas, preview sonoro, tablatura,
  compartilhar MIDI/tab). Como o NDK não coube no ambiente de build, o
  núcleo foi portado fielmente para Java mantendo as mesmas regras;
  unificar via JNI/CI fica como refinamento.
- **Fase 4 — Comunidade:** releases públicas, documentação de uso e
  contribuição; avaliar macOS/Linux e AU.
- **Fase futura — IA opcional:** modelo aberto leve para variações,
  sem quebrar o custo zero.

## 10. Riscos

- Qualidade musical procedural é o maior risco; mitigado por padrões
  curados e iteração por audição com o Wesley (já em andamento).
- Drag & drop de MIDI varia por DAW; exportar .mid é o caminho garantido.
- Preview simples não faz justiça ao loop; deixar claro que o destino é
  tocar com instrumentos da DAW.
- Grave excessivo some em alto-falantes pequenos; padrões devem manter
  o 808 audível, com registro/boost ajustáveis pelo usuário.

## 11. Critérios de aceitação da v1

- Instala e abre como VST3 no Windows em FL Studio e Reaper sem travar.
- Cada clique em gerar produz um loop novo; travar a seed reproduz o loop.
- Modos e estilos por camada trocáveis na mesma seed sem alterar as
  outras camadas; no Backing, a base nunca compete com a guitarra.
- Preview em sincronia com a DAW; MIDI exportado com trilhas separadas
  soa igual ao preview.
- Registros e bass boost respondem nos controles com os padrões aprovados.
