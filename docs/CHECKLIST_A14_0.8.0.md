# laCreme • Teste completo no Galaxy A14
Grave em blocos. Comece mostrando versão e build. Use a mesma instalação em todos os blocos. Se a 0.8.0 ainda não estiver pronta, teste a 0.7.9 e marque Hoje como pendente. Oculte notificações, e-mails, chaves e pareamento. Em cada falha, deixe a tela parada por três segundos e anote o minuto.

Antes de gravar, faça backup e use dados fictícios. Aurora tem Nebulosa no resumo e uma tarefa aberta. Aurora II tem Canela. Ative Resumir projeto e Revisar pendências em ambos, Preparar briefing para zEric em Aurora. Confira a aba do zEric no Escritório.

## 1 • Estado inicial e IA local
- Confira abas, contas distintas, histórico, modelo LFM3, grafo e projetos. Tire uma captura das contagens para comparar no fim.
- Com celular frio, escolha Helena Local e peça um resumo de Cyberfield. Alterne de app por 30 segundos. Confira executor, resposta ou pausa. Não force aquecimento. Nenhuma API deve ser acionada sem autorização.
- Em modo avião execute a revisão offline de Aurora II. Espere 2/2 e Canela. Reative a internet.

## 2 • Memória e Workspace
- No chat geral, em conversas novas, pergunte onde parou em Cyberfield, se Vila Sônia e Sandbox3D são o mesmo projeto e qual a relação de Naruto Card Game com o jogo de animais. Abra as fontes. Naruto é referência. Pergunte por Abacaxi Lunar 987654 e confira ausência de invenção.
- Em cada projeto execute Resumir projeto e pergunte “Onde parei?”. Não misturar Nebulosa e Canela. Em Hoje, se disponível, abra a próxima ação e volte.
- Para testar importação, use apenas um Markdown fictício em espaço de teste. Revise propostas, aprove uma, rejeite outra e repita o arquivo. Confira duplicações e vínculos. Não restaure backup na instalação principal.

## 3 • Terminal, Skills e fluxo
- Em Aurora autorize o Terminal. Execute ajuda, projeto, skills, fluxos e tarefas, um por vez. Compare com as telas. Tente consultar uma execução de Aurora II. Deve negar.
- Em Fluxos use Preparar atualização do projeto. Confira o briefing, edite um trecho e aprove. Em 2/3 abra a tarefa, sem enviar. Mude para Aurora II, bloqueie e desbloqueie o aparelho e feche pelos recentes.
- Reabra e retome por Hoje ou Aurora → Fluxos. Envie uma vez na aba do zEric, cole a resposta e registre. Confira tarefa 1/1, fluxo 3/3 e resultado na conversa original. Compare funcionários prontos com o Escritório.

## 4 • Integrações e navegação
- Em Integrações use o servidor MCP de demonstração. Verifique e ative em Aurora. Conte as palavras de “Nebulosa azul brilhante”. Espere 3. Repita recusando a ação e confira que não executou. Em Aurora II confirme isolamento.
- Teste condição e ramos locais com uma etapa ignorada. Agende uma sugestão para poucos minutos depois. Confira se aparece só uma vez ao voltar. Se tiver Termux pronto, proponha um fluxo salvo pela CLI e confira que exige aprovação. Pare a gravação durante o pareamento.
- Alterne duas abas com contas diferentes. Baixe imagem e ZIP de links válidos. Toque duas vezes, troque de app e confira quantidade e abertura. Teste transferência de mídia com arquivo fictício até a prévia, sem autorizar gastos.
- Reinicie o celular. Compare contagens, logins, projetos, resultados e histórico. O Terminal deve solicitar autorização novamente. Não registre como falha o servidor de demonstração pedir nova verificação.

---

# Anexo da entrega 0.8.0 · mapa de estado e caminhos exatos

O texto acima é o roteiro do usuário, mantido sem alteração. Este anexo diz, para cada função do roteiro, se está **implementada**, **parcial** ou **ausente** na 0.8.0, com a evidência e o caminho exato na tela. "Teste" = automatizado nesta entrega; "código" = leitura; nada aqui foi confirmado no aparelho.

Antes de começar: confirme a versão em **Mais → engrenagem (Configurações) → Sobre**: “laCreme 0.8.0” (versionCode 52), pacote `br.com.helena.mobile.preview` (build de prévia `.preview.dev`).

## Caminhos usados no roteiro

| Nome no roteiro | Caminho exato |
|---|---|
| Hoje | Barra inferior → **Hoje**; ou ☰ → **Hoje**; ou Helena → botão de ajustes (Opções da Helena) → **Hoje** |
| Chat geral | Barra inferior → **Helena** com o espaço em Geral (Mais → Workspace → “Trocar projeto ou voltar à conversa geral” → Conversa geral; Hoje → **Geral · todos** mostra os itens de todos os espaços sem trocar o chat) |
| Abas | Barra inferior → **Abas** |
| Projetos / Workspace | **Mais → Workspace**; no projeto: chips Resumo, Conversas, Arquivos, Memórias, Tarefas, Resultados, Vínculos, Skills; botões **Fluxos**, **Integrações**, **Terminal** |
| Escritório | **Mais → Escritório** |
| Tarefas | **Mais → Tarefas** (ou um item de tarefa em Hoje) |
| Atividades | **Mais → Atividades** |
| Grafo / memória | **Mais → Segundo Cérebro**; revisão em **Mais → Revisão da memória** |
| Helena Local / LFM3 | **Mais → Modelos locais**; executor no chat: subtítulo do topo (toque) → **Helena Local** |
| Backup | **Mais → Backup** |
| Fluxo da Aurora | Hoje → item **Fluxo “Preparar atualização do projeto”**; ou Mais → Workspace → Aurora → **Fluxos** |
| Proposta da CLI | Hoje → item **CLI propõe “…”**; ou Workspace → **Integrações** |

## Mapa de estado

| Bloco · função | Estado | Evidência | Onde conferir |
|---|---|---|---|
| 1 · Abas, contas distintas, histórico | Implementada (inalterada) | `OfficeTest`, `BrowserNavigationTest` | Abas; ☰ → Conversas |
| 1 · LFM3, grafo, projetos (contagens) | Implementada (inalterada) | `LocalModelsTest`, `BrainTest` | Mais → Modelos locais; Mais → Segundo Cérebro; Mais → Workspace |
| 1 · Helena Local com celular frio; troca de app 30 s; executor e pausa | Implementada (inalterada); executor também no cartão de Hoje | `modeExecutorAndThermalPauseAreSeparate`; código | Topo do chat (subtítulo) e Hoje → "A próxima mensagem vai para" |
| 1 · Nenhuma API sem autorização | Implementada | `IntelligenceTest`; perguntas de continuidade não usam provedor (código) | — |
| 1 · Revisão offline de Aurora II em modo avião (2/2, Canela) | Implementada | `offlineTemplateConsolidatesAndFirstStepDataInfluencesOutput`, `personalOsFollowsA14DemoWithoutLeakOrDuplicates080` | Workspace → Aurora II → Fluxos → Revisão offline; depois Hoje → Resultados recentes |
| 2 · Onde parou em Cyberfield (chat geral, conversa nova) | Implementada | `personalQuestion` reconhece "onde parei em Cyberfield"; `whereStoppedUsesOnlyRecordsOfTheProjectWithSources` | Helena: "Onde parei em Cyberfield?" (se Cyberfield for um espaço; se for só memória, a resposta diz que não encontrou o espaço e sugere perguntar à memória) |
| 2 · Vila Sônia × Sandbox3D, Naruto Card Game (fontes) | Implementada (memória, inalterada) | `BrainRelationsTest`, `HelenaCoreTest` | Chips "Fontes consultadas" → Segundo Cérebro |
| 2 · Abacaxi Lunar 987654 sem invenção | Implementada | `nothingRecordedMeansNothingInvented`; memória inalterada | Helena: "Onde parei em Abacaxi Lunar 987654?" → "Nada foi inventado" |
| 2 · Resumir projeto + "Onde parei?" por projeto, sem misturar Nebulosa e Canela | Implementada | `whereStoppedUsesOnlyRecordsOfTheProjectWithSources`, `ambiguityAsksForSelectionAndExactNameWins` | Helena no projeto: "Onde parei?" |
| 2 · Hoje: abrir a próxima ação e voltar | Implementada | Código (`openOs`); render 01 | Hoje → item → voltar (gesto ou botão ←) |
| 2 · Importação de Markdown fictício, aprovar/rejeitar, repetir | Implementada (inalterada) | `reimportAndResumeDoNotDuplicateProposalsOrDocuments` | Mais → Segundo Cérebro (importar) → Mais → Revisão da memória |
| 3 · Terminal em Aurora: ajuda, projeto, skills, fluxos, tarefas; Aurora II negada | Implementada (inalterada) | `Terminal077Test` | Workspace → Aurora → Terminal |
| 3 · Preparar atualização: briefing, editar trecho, aprovar | Implementada (inalterada) | `updateTemplateRunsEndToEndWithManualSendAndProjectSwitch` | Workspace → Aurora → Fluxos; ou Hoje → item (Aguardando sua aprovação) |
| 3 · Em 2/3 abrir a tarefa sem enviar; trocar para Aurora II; bloquear; fechar pelos recentes | Implementada | `personalOsFollowsA14DemoWithoutLeakOrDuplicates080`; reconciliação ao voltar (código) | Hoje → Fluxo (Aguardando você · 2/3) → tarefa |
| 3 · Reabrir e retomar por Hoje | Implementada (novo) | Mesmo teste; código | **Hoje → Precisa de você → Fluxo “Preparar atualização do projeto”** |
| 3 · Enviar uma vez, colar resposta, registrar; tarefa 1/1, fluxo 3/3, resultado na conversa original | Implementada | Mesmo teste (1 entrega na conversa de origem; evento repetido sem duplicar) | Mais → Tarefas → tarefa; depois Hoje → Resultados recentes |
| 3 · Funcionários prontos iguais ao Escritório | Implementada (inalterada) | `officeAndChatCountTheSameReadyEmployees` | Mais → Escritório |
| 4 · MCP de demonstração: verificar, ativar em Aurora, contar "Nebulosa azul brilhante" = 3 | Implementada (inalterada) | `mcpStepCountsOnlyTheApprovedExcerpt` (6 palavras em outro texto), `tools/test-mcp-demo.js` | Workspace → Aurora → Integrações |
| 4 · Recusar e confirmar que não executou; Aurora II isolada | Implementada | `refusedApprovalMeansZeroCalls`, `mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied` | Integrações / Fluxos |
| 4 · Resultado incerto do MCP aparece como conferência | Implementada (novo em Hoje) | `personalOsShowsMcpApprovalThenUncertainCheck080` | Hoje → Precisa de você → "Conferência necessária" |
| 4 · Condição e ramos com etapa ignorada | Implementada (inalterada) | `conditionsSkipOrRunOnStateAndTypedField` | Fluxos → Revisão em dois ramos |
| 4 · Agendar sugestão; aparece só uma vez ao voltar | Implementada (revisada) | `scheduleCreatesOneDedupedSuggestionAndShowsAndroidDelay`, `scheduleRecoversMissedDayOnceAndNeverAccumulates080` | Hoje → Precisa de você → "Sugestão: …" (abre só a prévia) |
| 4 · Proposta pela CLI exige aprovação | Implementada (aparece também em Hoje) | `cliSeesOnlyItsProjectAndProposalsWaitForTheApp` | Hoje → "CLI propõe …" → Integrações |
| 4 · Duas abas com contas diferentes; imagem e ZIP; toque duplo; troca de app | Implementada (inalterada) | `TabDownloadsTest`, `tools/test-tab-downloads.js` | Abas |
| 4 · Transferência de mídia até a prévia | Implementada (inalterada) | `ImageVideoJobTest`, `tools/test-media-turns.js` | Helena → + → mídia |
| 4 · Reiniciar: contagens, logins, projetos, resultados, histórico; Terminal pede autorização; demo pede nova verificação | Implementada | `nothingIsReadBeforeAuthorizationAndRevocationBlocksAgain`; `Integrations079Test` (não verificado) | Comparar com a captura do bloco 1 |
| Hoje · destino (espaço, conversa, executor) | Implementada (novo) | Render 01/02 | Hoje → cartão "A próxima mensagem vai para" |
| Hoje · troca recusada com motivo (Helena respondendo) | Implementada (novo) | Código (`switchSpace`) | Enviar uma pergunta longa e tocar num item de outro projeto em Hoje |
| Hoje · registro ausente explicado | Implementada (novo) | Código (`osMissing`) | Cancelar/apagar um registro e tocar na fonte antiga no chat |
| Hoje · TalkBack, fonte grande, 3 botões, teclado | Parcial | Render 04 (fonte 1,5×); descrições por item; alvos ≥ 48 dp. Não testado com TalkBack real | Hoje com TalkBack ligado e fonte no máximo |
| Métricas de desempenho no A14 | Ausente | Nenhuma medida física nesta entrega | — |
| Agendamento com o app fechado (execução pontual) | Ausente por decisão | Sem WorkManager nem notificação; nada roda em segundo plano | — |

## Passos extras da 0.8.0 (curtos)

1. **Hoje vazio**: em um espaço de teste sem registros, abra Hoje. Deve dizer como começar.
2. **Ambiguidade**: no Geral, com atividade em Aurora e Aurora II, pergunte "Qual é o próximo passo?". Deve pedir o espaço; toque em **Aurora · Responder com este espaço**: abre Aurora e responde só com Nebulosa.
3. **Ocupada**: com a Helena respondendo, toque em um item de Aurora II em Hoje. Deve aparecer o motivo e nada muda.
4. **Recentes**: com um horário agendado para 2 min, feche pelos recentes, espere 5 min e volte. Hoje mostra uma sugestão com o atraso. Volte de novo: continua uma.
