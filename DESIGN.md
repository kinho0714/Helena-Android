# Identidade visual da laCreme

Referência aprovada: laCreme 0.6.5 “novo visual paleta original”, consolidada no código e no APK da 0.6.6.

| Peça | Fonte | Referência histórica |
|---|---|---|
| Tema e tipografia | LaCremeTheme.kt | Paleta roxa, cores e hierarquia Compose. |
| Chat | HelenaChatScreen.kt | Tela inicial, atalhos, superfícies, bolhas, entrada, modelo e tempo das respostas. |
| Projetos e navegação | LaCremeScreens.kt / MainActivity.kt | Dock Helena–Abas–Projetos, transições e componentes da 0.6.6. O acesso a backup usa um botão textual e um diálogo Material com o mesmo tema. |
| Marca | lacreme_mark.xml e lacreme_launcher_foreground.xml | Monograma lC desde a 0.7.1.3. |

Revisar capturas da 0.6.6 em comparação com a 0.6.7 no A14. Cobrir teclado, limitações de espaço, contraste e etapas do fluxo Imagem → Vídeo.

## Referência definitiva (0.7.1.9)

Esta seção é a referência para as próximas versões. Quando uma regra daqui conflitar com o histórico abaixo, vale esta seção.

### Paleta

| Token | Valor | Uso |
|---|---|---|
| Night | #1C1625 | Fundo |
| Panel | #292034 | Superfície |
| Selected | #3B2D4C | Seleção e contêiner primário |
| Lavender | #C7A2F0 | Cor primária: ação, modelo principal, em execução |
| Periwinkle | #B4BFFA | Secundária: Equipe, experimentais, pausado |
| Ink / Muted | #F2EDF6 / #BFB2CF | Texto principal e secundário |
| Line / Outline | #51435F / #8D7E9D | Bordas e divisores |
| ActivityMint | #9EDCC4 | Concluído, sucesso, memória |
| ActivityAmber | #F2C872 | Aguarda você, atenção, fora do esquema |
| ActivityPeach | #FFB48F | Benchmarks, laboratório, limites |
| ActivityRose | #F59AAA | Tempo esgotado, divergência |
| scheme.error | do tema | Falha. Sempre acompanhada de texto |

Cor nunca é o único indicador de estado: todo estado tem rótulo em texto. Cores categóricas do grafo (BrainKind) são exceção documentada, pois identificam categorias.

### Tipografia

- Títulos de tela, cabeçalhos, nomes de modelo e totais: FontFamily.Serif.
- Corpo, rótulos e botões: sans do sistema (Material 3).
- Números de métricas, respostas de modelo, caminhos e linhas técnicas: FontFamily.Monospace, sempre em tamanho labelSmall ou bodySmall.
- Não usar mais de três tamanhos de título numa mesma tela.

### Forma e espaçamento

- Margem lateral: 16 dp em telas de lista; 18 dp nas telas de laboratório e modelos.
- Cartão de conteúdo: 24 dp de raio, borda de 1 dp em outlineVariant, preenchimento de 14 a 16 dp.
- Cartão de destaque (modelo principal): 28 dp de raio, borda lavanda com 55% de opacidade.
- Pílulas, atalhos e chips: raio 50%.
- Espaçamento vertical entre blocos: 8, 10, 12 dp. Não usar valores fora desta escala.

### Componentes compartilhados

| Componente | Arquivo | Função |
|---|---|---|
| LaCremePill | LaCremeComponents.kt | Estado em pílula (cor de destaque a 14%). Base de ActivityStatePill e LocalStatePill |
| LaCremeSectionLabel | LaCremeComponents.kt | Rótulo de seção: traço colorido e texto em caixa-alta |
| LaCremeShortcut | LaCremeComponents.kt | Atalho de ação com altura mínima de 48 dp |
| LaCremeEmptyState | LaCremeComponents.kt | Estado vazio sem ilustração decorativa |
| LocalCore | LocalExperience.kt | Núcleo de anéis do modelo; anima só em inferência ou download |
| LocalWorkCard | LocalExperience.kt | Cartão de download e benchmark na Central de Atividades |
| LocalMetricLine | LocalExperience.kt | Linha rótulo/valor com valor monoespaçado |
| LabBar, LabMetricCard, LabComparison | LocalLabResults.kt | Barras, cartões e comparação do laboratório |
| ActivityCard, ActivityBar, DelegationTaskCard | ActivityCenter.kt | Cartões de atividade e tarefas |
| BrainEngineCard, BrainKindPill | BrainExperience.kt | Componentes do Segundo Cérebro |

Novos componentes de uma tela devem ser criados em LaCremeComponents.kt quando forem usados em mais de uma área. Não duplicar pílulas, rótulos ou estados vazios.

### Estados e feedback

- Em execução: cor lavanda, barra determinada quando o total é conhecido, indeterminada apenas quando não há total.
- Pausado: periwinkle, com ação de retomada visível.
- Aguarda você: âmbar, com ação explícita.
- Falha: cor de erro e mensagem que diz o que fazer em seguida.
- Vazio: uma frase do que aparecerá e como começar. Nunca dados fictícios.
- Animações: somente em estado ativo (núcleo, pulso, barra de execução). Transições de seleção de até 180 ms. Nada anima em repouso.

### Regras de verificação

- Dados mostrados vêm do estado real. Sem total conhecido, nenhum percentual é inventado.
- Nenhuma tela escolhe vencedor automaticamente.
- Área de toque mínima de 48 dp em ações.
- Textos com fonte ampliada não podem cortar: usar maxLines e TextOverflow.Ellipsis, ou quebrar a linha.
- Linhas de Row com conteúdo variável usam horizontalScroll.
- Teclado: a tela principal usa imePadding; telas de lista não têm campos de texto.
- Monograma LC da 0.7.1.3 preservado no logotipo, no ícone e no cabeçalho.

### Verificação visual pendente

Este documento não foi validado num Galaxy A14 real. A conferência de fonte ampliada, teclado, contraste e toque fica para a fase de testes.

---

## Inteligência local e Laboratório de IA (0.7.1.8)

- Fontes: LocalModelsScreen.kt (modelos locais em tela cheia), LocalLabScreen.kt (bancada e abas), LocalLabResults.kt (comparação, casos e histórico), LocalLabMetrics.kt (leitura pura dos relatórios, sem Android) e LocalExperience.kt (núcleo, estados, formatação e cartão de trabalho local).
- Identidade: o modelo principal (LFM3) usa lavanda sólida. Os experimentais usam periwinkle e sempre aparecem como "somente laboratório". Arquivos antigos usam cinza neutro. O núcleo de anéis concêntricos só anima durante inferência ou download.
- Estados de disponibilidade: Indisponível neste aparelho, Não instalado, Baixando, Verificando SHA-256, Download pausado, Instalado e Em uso. Cada estado mostra só as ações que ele permite.
- Armazenamento: barra com bytes reais (modelos instalados, parciais e espaço livre). Medido no sistema de arquivos, sem estimativa.
- Comparação: cada série tem uma cor fixa pela posição no catálogo, não por ranking. Taxas vão de 0 a 100%. Tempos e RAM são normalizados pelo maior valor do grupo, com a direção escrita ao lado. Não há coroa, selo de vencedor nem escolha automática.
- Pontos fortes e fracos: matriz por área com acertos sobre casos executados. "Forte" é área completa; "fraca" é área com menos da metade. Sem dados, a célula mostra traço.
- Estabilidade: casos sem falha de execução sobre casos executados. Não é uma medida de qualidade.
- Tipografia: títulos em serifa, corpo em sans, números e respostas em monoespaçada.
- Animação: apenas no núcleo ativo e na barra de execução. Em repouso não há animação.
- Verificação visual: pendente. Este ambiente não compilou nem renderizou o aplicativo. Conferir no Galaxy A14 com fonte ampliada e teclado aberto.

---

## Experiência do Segundo Cérebro (0.7.1.7)

- Fontes: BrainExperience.kt (componentes compartilhados), BrainScreen.kt (visão geral, biblioteca, detalhes, importação, motor de análise), BrainReviewScreen.kt (revisão).
- Identidade: categorias usam brainKindColor (mesma paleta do grafo). Projetos usam brainIdentityColor, cor estável derivada do id dentro da mesma paleta.
- Tipos de alteração: Adição, Alteração, Divergência, Vínculo e Remoção, derivados dos campos já existentes da proposta (brainChangeOf). Não há tipo "Complemento" no modelo atual.
- Dados: indicadores e contagens vêm do estado real. Barra determinada só com total conhecido; indeterminada ou shimmer quando a operação ainda não revelou progresso.
- Animação: pulso apenas em análise ativa; shimmer apenas durante o carregamento; transições de seleção e borda com animateColorAsState. Pensado para o Galaxy A14.
- Serifa (FontFamily.Serif) para títulos; corpo em sans; monoespaçada apenas na prévia do Markdown.

---

## Central de Atividades e Tarefas (0.7.1.6)

- Fonte: ActivityCenter.kt e DelegationPanel.kt.
- Cores de estado vêm de workStatusColor e delegationStateColor, sobre a paleta roxa existente. Destaques: ActivityLavender, ActivityPeriwinkle, ActivityMint, ActivityAmber, ActivityRose.
- Progresso: barra determinada somente com total mensurável; barra indeterminada somente em execução; nenhum valor inventado.
- Animação: pulso (ActivityPulse) apenas em estado ativo; sem animação contínua em itens inativos. Pensado para o Galaxy A14.
- Títulos em serifa, corpo em sans, cartões em superfícies elevadas com borda de 1 dp.
- Verificação visual: simulação em HTML/PNG com dados fictícios. Não substitui a conferência no aparelho.

---

## Integração do escritório na 0.6.8

A equipe entra pelas opções existentes da Helena. O painel usa diálogos, cores e tipografia do tema do Claude. Avatar de uma letra indica Web, API ou Local. O texto informa o estado da fonte, inclusive quando a disponibilidade é desconhecida. O chat e o dock de três destinos permanecem como entrada do app. Verifique a nova tela com fonte ampliada, teclado ativo e tela curta no A14.

## Diretriz permanente a partir da 0.7.0

A identidade do Claude orienta a paleta, o contraste, a tipografia e a qualidade da interação. A interface evolui com o produto. Telas, componentes, menus, navegação, movimentos e hierarquia podem mudar sempre que uma tarefa ficar mais clara ou mais fácil de concluir.

A navegação principal mostra os quatro destinos com rótulos visíveis. O chat dá acesso direto à Equipe e às Tarefas. A Memória tem sua própria área, com Visão geral, Grafo e Biblioteca. Projetos e Documentos têm entradas na Visão geral. Pesquisa, importação, portabilidade, histórico, detalhes e ações de relacionamento usam componentes coerentes com o restante da laCreme.

O grafo privilegia exploração de um nó por vez. Os vínculos e a origem também aparecem em uma lista com rótulos, útil quando o mapa está denso ou o aparelho usa fonte ampliada. Ações importantes têm texto visível e controles de zoom por gesto e recentralização. A confirmação de exclusão mostra o que será removido.

## Memória inteligente e laboratório na 0.7.1

A aba Revisão fica ao lado de Biblioteca e Grafo. Nela, as propostas exibem a fonte e o trecho, divergências mostram as duas versões e as versões aprovadas mantêm uma ação explícita para desfazer. Barreiras de confirmação aparecem na operação em si. Documentos mostram um ponto de entrada para análise e um indicador de partes concluídas.

O chat mantém Equipe e Tarefas como entradas diretas. Revisão da memória e Laboratório local aparecem abaixo, com rótulos textuais. O laboratório tem tela própria e usa estados reais de download, análise e execução. Ele mostra comparações resumidas na mesma lista e abre um caso individual pelo relatório. A paleta, a tipografia e os padrões de interação continuam a orientar a evolução visual.

## Atividades e análise na 0.7.1.2

Atividades tem acesso direto na navegação de trabalho. O item agrupa estado, detalhe, progresso medido e ação de pausa, cancelamento ou retomada. A seleção de analisador acontece depois da importação ou nos detalhes do original. Conexões externas mostram o consentimento antes do envio. O laboratório usa métricas separadas, com detalhes por caso. O tema roxo se estende às novas telas. As páginas Web usam o espaço integral no modo expandido. Valide a densidade desses elementos no A14 ao gravar a tela.

## Valores conferidos nos recursos da 0.7.1.2

| Token do tema | Valor |
|---|---|
| Night, fundo | #1C1625 |
| Panel, superfície | #292034 |
| Selected, seleção | #3B2D4C |
| Lavender, primária | #C7A2F0 |
| Periwinkle, secundária | #B4BFFA |
| Ink, texto | #F2EDF6 |
| Muted, texto secundário | #BFB2CF |
| Line e Outline | #51435F e #8D7E9D |

LaCremeTheme usa Serif da plataforma nos estilos display, headline e titleLarge. O corpo utiliza a base de Typography do Material 3, e os rótulos pequenos e médios têm peso seminegrito. As formas compartilhadas têm raios de 8, 12, 18, 24 e 32 dp. O dock tem margem horizontal de 16 dp, espaço interno de 5 dp, intervalo de 4 dp e alvos com altura mínima de 48 dp. O ícone do Android referencia mipmap-anydpi-v26/ic_lacreme.xml, com fundo lacreme_night e primeiro plano vetorial de 108 dp em drawable/lacreme_launcher_foreground.xml. A marca interna usa o recurso separado drawable/lacreme_mark.xml. As referências exatas ficam em HelenaAndroid/app/src/main/.

## Ícone e marca na 0.7.1.3

- Monograma lC: L em Lavender (#C7A2F0), C em Periwinkle (#B4BFFA), sobre o fundo Night (#1C1625). Traçado de 8 unidades com cantos arredondados.
- Vetores: lacreme_mark.xml (cabeçalho, viewport 52), lacreme_launcher_foreground.xml (Adaptive Icon, viewport 108, glifo dentro da área segura de 66dp) e lacreme_launcher_monochrome.xml (camada temática, somente alfa).
- Evitar símbolos de IA, cérebro, robô, estrela e camadas.
- Conferir no A14 o recorte circular, o squircle e o ícone temático após instalar sobre a 0.7.1.2.

## Grafo do Segundo Cérebro na 0.7.1.4

- Cor por categoria: Projeto lavanda, Pessoa periwinkle, Conhecimento menta, Tecnologia azul, Conceito rosa, Decisão âmbar, Documento lilás claro, Objetivo rosa-vivo, Funcionário verde, Tarefa pêssego e Resultado turquesa. A legenda mostra o total por categoria e rola na horizontal.
- Vizinhos são ordenados por categoria e distribuídos em arcos contínuos no anel. Conexões ligadas ao nó em foco ficam mais fortes e curvas; as demais ficam atenuadas.
- O nó em foco fica maior, com halo e contorno. Toque nos vizinhos para explorar, no centro para abrir o conteúdo e duas vezes no fundo para recentralizar.
- Entrada animada de 380 ms a partir do centro, com um único valor animado por foco. Sem animação contínua em repouso, para poupar bateria no A14.

## Escritório de IA e funcionários na 0.7.1.5

- Arquivo redesenhado: OfficePanel.kt. Os modelos, o status e as regras continuam em Office.kt e nos arquivos de delegação.
- Painel da equipe: cabeçalho com o título serifado, indicadores reais (Trabalhando, Aguardando, Prontos, Atenção) e cartões de equipe em tela cheia. O botão de contratar fica fixo na base.
- Avatar: fundo com acento estável por funcionário (lavanda, periwinkle, menta, pêssego, rosa, âmbar), iniciais em serifa, letra do tipo de conexão no canto e ponto de estado. O pulso só existe enquanto o estado é Trabalhando.
- Cores de estado: Trabalhando lavanda, Aguardando âmbar, Disponível menta, Configurado periwinkle, Indisponível erro do tema, Desconhecido contorno.
- Ficha individual: estado e detalhe em destaque, capacidades em pílulas, conversas como linhas de ação, especialidades e permissões com interruptores, preferência em controle segmentado, uso da equipe e histórico em linha do tempo. Ações de salvar e voltar ficam na base.
- Microinterações: cartões reduzem levemente a escala ao toque, e o controle segmentado anima a cor do item escolhido em 180 ms.
- Estados vazios, erros e carregamento tratados em cada tela.
- Otimização para o Galaxy A14: animações contínuas só para o pulso de quem trabalha; demais transições são pontuais.

## Handoff da 0.7.1.10

O visual do Claude e o monograma LC são a base da próxima manutenção. Para os ajustes de navegação, mantenha tipografia, cores, estados e espaçamentos dos componentes. Compare a tela do diálogo e o conteúdo rolável separadamente no A14 com teclado e nos dois modos de navegação. O novo atalho de histórico já usa o tema em `HelenaChatScreen.kt`. Use o APK de referência e o roteiro `docs/PHYSICAL_TESTS.md` para comparar a linha de base.
