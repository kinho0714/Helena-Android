# Auditoria e pendências · 0.7.6

Base `laCreme_0.7.5_source_completo.zip`, sem histórico Git, AGENTS.md ou CLAUDE.md. Versão de entrada 0.7.5 (47), pacote `br.com.helena.mobile.preview`. Dependências sem alteração: AGP 8.8.2, Kotlin 2.0.21, Gradle 8.10.2, SDK 35. A suíte da base rodou antes de qualquer mudança: 216 testes, 0 falhas, 3 ignorados por falta dos arquivos privados opcionais. Os itens 074-01 a 074-06 foram verificados no caminho real do código da 0.7.5. Cada um ganhou um teste de regressão em `Regression074Test.kt`. Só foi corrigido o que ainda falhava. Não houve teste em aparelho físico ou emulador.

## Itens do relatório físico da 0.7.4

| ID | Evidência no código 0.7.5 | Mudança na 0.7.6 | Teste automatizado | Pendente no aparelho |
|---|---|---|---|---|
| 074-01 | `addBrainDocument` deduplica por conteúdo, `mergeReview` preserva IDs e descarta itens decididos, `PartLedger` retoma só as partes faltantes. Projeto, nome anterior e referência saem com tipos distintos. | Nenhuma. O caminho já estava correto. | `reimportAndResumeDoNotDuplicateProposalsOrDocuments`: reimportação com outro nome, reanálise após reabrir, decisão preservada e 503 na parte 5 de 8 com retomada das partes 5 a 8 após serialização. | Contagens reais em dois lotes, interrupção pelo sistema e redações que fogem dos padrões. |
| 074-02 | `recallMemory` exige a linha da versão. Só com objetivo geral, a resposta diz "Falta uma fonte aprovada". | Nenhuma. Nenhuma resposta fixa no código. | `versionAnswerNeedsTheExactApprovedLine`: objetivo geral, duas versões do documento e a versão vizinha 0.7.6 aprovada. | Pergunta livre no A14, abertura do chip no Workspace e fonte. |
| 074-03 | `parseToolCall` aceita só uma chamada completa. `safeAnswer` filtra envelopes, fragmentos e repetições. JSON pedido explicitamente é mantido. | Nenhuma. | `toolProtocolIsNeverShownAndRunsOnce`: chamada repetida, prefixada, truncada, `tool_calls`, argumentos extras, execução única e JSON pedido. | Respostas parciais reais de cada motor. |
| 074-04 | **Falhava.** O painel contava APIs cadastradas sem autorização de uso (`allowsApi`) e ignorava tarefas em andamento. O chat considerava a autorização, mas não a atividade das tarefas. Resultado: 2 prontos no escritório e 1 no chat sob o mesmo estado. | `candidateCanText`, `withTaskActivity` e `readyEmployeeIds` em `ToolRuntime.kt`. O escritório e o chat usam a mesma lista e o mesmo critério. Desconhecidos e APIs avulsas continuam separados. | `officeAndChatCountTheSameReadyEmployees`: a regra antiga é reproduzida (2) junto com a nova (1) e com o funcionário ocupado por uma tarefa (0). | Comparar painel e chat com abas reais no mesmo instante. |
| 074-05 | O modo e o executor estavam separados. A pausa térmica aparecia como falha genérica, sem distinguir o tipo. | `executionStatus` e `pauseKind` em `HelenaCore.kt`. Linha de pausa acima da falha no chat: térmica, memória ou provedor. Texto explícito "nada foi enviado à nuvem". LFM3 e proteções térmicas sem alteração. Sem migração silenciosa. | `modeExecutorAndThermalPauseAreSeparate`. | Aquecimento real, retorno do segundo plano e legibilidade. |
| 074-06 | **Parcial.** A falha 503 durante o envio pendente mostrava uma mensagem sem o prazo informado. A pausa local seguinte perdia o status 503 e parecia limite de uso. | `providerWaitMessage` em `HelenaResilience.kt` diferencia 503, 429 e autenticação, mostra o horário de retomada e oferece consulta às fontes locais. A pausa local guarda o status da causa (`intelligence-cooldown-status-*`) e diz "Nada foi enviado agora". | `unavailableAndRateLimitAreDistinctAndShowTheWait`. | 503 e 429 reais, cancelamento e retomada com rede instável. Não esgote cotas de propósito. |

## Lacuna do backup (space-links-v1)

| Evidência | Mudança | Teste | Pendente |
|---|---|---|---|
| O backup 0.7.5 (versão 3) não incluía resumo, próxima ação e vínculos do Workspace, guardados em `space-links-v1`. | Formato **versão 4**: `workspace/spaces.json` e `skills/library.json`, com indicadores no cabeçalho. A leitura aceita as versões 1 a 4. Na restauração, os IDs de projeto são remapeados. Vínculos para nós ausentes são descartados. Resumo e próxima ação locais preenchidos vencem. Skills locais nunca são sobrescritas. `envio.externo` não é restaurado automaticamente. Sem segredos no arquivo. | `backupV4KeepsSpacesAndSkillsWithoutSecrets`, `oldBackupsStillRestoreAndNewDataIsKept`, `skillRestoreNeverOverwritesLocalVersions`, `tamperedBackupIsRejected`. Dados fictícios. | Exportar e restaurar no A14 com um backup 0.7.5 real. |

## Skills Engine

| Requisito | Implementação | Teste |
|---|---|---|
| Biblioteca no Workspace e no chat | Aba **Skills** no Workspace e item **Executar skill** no menu + do chat. Sugestão por chip que espera confirmação. | `suggestionsWaitForConfirmation` |
| Importação SKILL.md | Prévia, avisos e conflitos. Reimportação idêntica sem cópia. Nova versão pede confirmação. Dependências externas listadas e ignoradas. | `documentedExampleIsValidAndRoundTrips`, `minimalNameDescriptionAndInstructionsImport`, `malformedFilesAreRefusedWithUsefulMessages`, `importPreviewHandlesRepeatedVersionsConflictsAndReservedIds`, `externalDependenciesAndScriptsAreReportedAndNeverRun` |
| Sem privilégios próprios | Recusa de autoaprovação, ampliação de permissões, credenciais, envio de arquivos e aprovação de memória. Até 24 KB. | `importedContentCannotGrantItselfPrivileges` |
| Escopo e consentimento | Ativação por projeto com capacidades aprovadas. Recusa de outro projeto. Envio externo desligado por padrão. Memória fora do texto externo sem consentimento. | `sameSkillInAuroraAndAuroraIIDoesNotMixData`, `accessToAnotherProjectIsRefused`, `permissionsConsentAndActivationAreEnforced`, `briefingSendsOnlyAuthorizedContext` |
| Execução rastreável | ID da execução, versão, projeto, origem, estado e resultado em `skills/runs-v1.json`, gravado de forma atômica. Toque duplo, cancelamento, falha e nova tentativa sem reenvio. Após a recriação do processo, a execução fica interrompida. | `doubleTapCancelFailureAndRetryWithoutResend`, `storeSurvivesProcessRecreationWithoutResending`, `switchingProjectKeepsOriginOfRunningExecution`, `libraryStateRoundTripsAndDropsInvalidEntries` |
| Três skills de ponta a ponta | `lacreme.resumir_projeto` (local, sem API), `lacreme.revisar_pendencias` (registrado × sugestões), `lacreme.briefing_zeric` (contexto autorizado, plano, aprovação, envio manual, colar, 1/1). | `builtinSkillsAreValidSkillFiles`, `zEricReturnCompletesRunFromTheTaskWithoutDivergentCopy` |

## Decisões e limites

- Os módulos Genesis foram inspecionados. Eles são contexto de identidade e não procedimentos, por isso não há duplicação. As skills reutilizam ProjectStore, BrainGraph (somente aprovados), a fila do orquestrador, a equipe e o histórico de conversas.
- O executor `aparelho` não interpreta instruções com modelo. Ele gera saída estruturada a partir dos dados autorizados. Skills personalizadas que precisam de redação usam `helena_local` ou, com consentimento, `api`.
- Na skill assistida, o resultado vem da etapa da tarefa e não é copiado. A conversa recebe o registro da Helena pelo fluxo existente do escritório: na conversa ativa, se ela for do mesmo projeto, ou na conversa do projeto, nos demais casos.
- Testes com provedores simulados. Nenhum crédito real foi consumido.
- Terminal, workflows, CLI e MCP não foram iniciados.
- **Assinatura:** a keystore oficial não estava disponível. O APK gerado aqui é **de teste** (`br.com.helena.mobile.preview.dev`, certificado Android Debug) e **não atualiza** a instalação oficial. Para o pacote oficial, compile com as variáveis `LACREME_SIGNING_*` em ambiente seguro. Nenhuma chave foi incluída no ZIP.
