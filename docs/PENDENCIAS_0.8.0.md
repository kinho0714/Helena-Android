# Pendências e revisão · 0.8.0

## Tabela da REVISAO_0.7.9_para_0.8.0

Legenda: **código** = verificado por leitura · **teste** = teste automatizado executado nesta entrega · **aparelho** = depende do A14 (não executado aqui).

| Item | Código | Teste automatizado | Resultado | Alteração | Pendência no aparelho |
|---|---|---|---|---|---|
| **Base declarada** (329 / 0 / 3) | — | Suíte da base reexecutada antes de qualquer mudança: 36 classes · 329 · 0 falhas · 0 erros · 3 ignorados | Igual ao relatório. Final: 37 · 343 · 0 · 0 · 3 (os mesmos 3 ignorados, que exigem dados reais) | +14 testes; nenhum anterior alterado | — |
| **MCP: contagem local** | Inalterado | `mcpStepCountsOnlyTheApprovedExcerpt`, `callReturnsStructuredCountJsonAndSse`, `kotlinClientTalksToTheNodeDemoServerInJsonAndSse`, `tools/test-mcp-demo.js` | "A paleta Nebulosa guia a Aurora" = 6; JSON e SSE | Nenhuma | "Nebulosa azul brilhante" = 3 (CHECKLIST bloco 4) |
| **MCP: recusa** | Inalterado | `refusedApprovalMeansZeroCalls` | Recusar = 0 chamadas | Nenhuma | Recusar no aparelho |
| **MCP: troca de projeto** | Inalterado | `changingContentSchemaPermissionOrProjectInvalidatesApproval`, `mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied` | Aprovação invalidada; Aurora II negada | Nenhuma | Aurora II sem a ferramenta |
| **MCP: esquema incompatível** | Inalterado | `schemaSubsetAndArguments`, `schemaHashChangesWhenContractChanges` | Bloqueado com explicação; contrato novo pede revisão | Nenhuma | — |
| **MCP: porta nova após reinício** | `IntegrationsRunner.load` marca o servidor de demonstração como não verificado | `Integrations079Test` (estado "não verificado") | Pede nova verificação; não é falha | Nenhuma | Reiniciar e verificar de novo |
| **MCP: não anunciar OAuth, stdio, retomada de eventos, compatibilidade geral** | Documentação mantida (MCP.md) | — | Nada disso foi adicionado nem anunciado | Nenhuma | — |
| **CLI: expiração, revogação, aprovação no app** | Inalterado | `pairingCodeIsSingleUseExpiresAndLimitsAttempts`, `revokedOrExpiredPairingAndBrowsersAreRefused`, `proposalLimitsRateLimitAndRevocationRefusesPending`, `cliSeesOnlyItsProjectAndProposalsWaitForTheApp` | Verdes. Na 0.8.0 a proposta pendente também aparece em Hoje → Precisa de você (abre Integrações) | Item em Hoje | Termux real e PC (`adb forward`) em aberto |
| **Agendamento: atraso e deduplicação** | `observeSchedule` revisado (F4) | `scheduleCreatesOneDedupedSuggestionAndShowsAndroidDelay`, `scheduleRecoversMissedDayOnceAndNeverAccumulates080`, `scheduleOccurrenceAndTitle080` | Uma sugestão por horário; dia perdido recuperado uma vez com atraso em h/min; sem acúmulo | Ocorrência mais recente, substituição, laço só em primeiro plano, reconciliação ao voltar | Agendar a 2 min, fechar pelos recentes, voltar depois |
| **Agendamento: só com app aberto; não ampliar permissões** | Sem WorkManager, alarme ou notificação nova | — | Nada roda em segundo plano | Laço pausado fora do primeiro plano | — |
| **Ramos A/B com uma junção; repetir só o ramo com falha** | Inalterado | `branchFailureLetsOtherBranchFinishAndRetryRedoesOnlyTheFailure`, `thermalPauseStopsBothBranches`, `conditionsSkipOrRunOnStateAndTypedField` | Verdes | Nenhuma | Revisão em dois ramos no A14 |
| **Regressões 074-01 a 06** | Inalterado | `Regression074Test` (10) | Verdes | Nenhuma | — |
| **Backup** | Exportação lê o disco; Personal OS e horários de conversa fora do backup | `PortableBackupTest`, `backupV5CarriesFlowDefinitionsOnlyAndV4StillReads`, `oldBackupsStillRestoreAndNewDataIsKept`, `integrationsAndPairingsNeverEnterTheBackup` | Formato v5 inalterado; restaurar não reativa permissões externas | Nenhuma | Não restaurar na instalação principal |
| **Terminal** | Inalterado | `Terminal077Test` (19) | Verdes | Nenhuma | Autorização pedida de novo após reiniciar |
| **Skills** | `SkillRunner.load` protegido contra chamada dupla (F6); sincronização única (F7) | `Skills076Test` (17) | Verdes | F6, F7 | — |
| **Fluxo de mídia** | Inalterado | `ImageVideoJobTest`, `tools/test-media-turns.js` | Verdes | Nenhuma | Até a prévia, sem gastos |
| **Abas e downloads** | Inalterado (perfis, login, renderer, limite de WebViews) | `TabDownloadsTest`, `BrowserNavigationTest`, `tools/test-tab-downloads.js` | Verdes | Nenhuma | Duas contas, imagem e ZIP, toque duplo |
| **Estado de cada item e roteiro com nomes reais** | — | — | CHECKLIST_A14_0.8.0.md mantém os 4 blocos do usuário e acrescenta o mapa de estado e os caminhos exatos | Documentação | — |
| **Não apagar código ou recursos para reduzir o ZIP** | — | Pacote validado por extração limpa | `Helena_Genesis_v1.0.zip`, runtime ARM64 e ferramentas mantidos | — | — |

## Pendências abertas

- **Validação física no Galaxy A14 / Android 15**: todo o CHECKLIST_A14_0.8.0.md, em especial Hoje com teclado, gestos, navegação por 3 botões, TalkBack e fonte grande; troca de espaço com a Helena ocupada; registro ausente; voltar dos recentes com sugestão de horário.
- **Métricas físicas**: nenhuma medida nesta entrega (tempo de Hoje, memória, temperatura, bateria).
- **Termux real e PC** para a CLI.
- **MCP**: sem OAuth, stdio, stream `GET`, retomada por `Last-Event-ID`, tasks, recursos ou prompts; servidores de terceiros não testados.
- **Agendamento**: só com o app aberto ou ao voltar a ele. Sem WorkManager (sem notificação ele não acrescentaria nada; com notificação ampliaria permissões). Nenhuma execução pontual é prometida.
- **Hoje**: até 8 itens por grupo; conversas antigas aparecem "sem horário registrado" até a próxima mensagem; a resposta às perguntas vai para a conversa aberta no momento (as fontes levam ao espaço certo).
- **Reformulação visual**: rodada separada (MAPA_VISUAL_0.8.0.md). Esta versão usa o estilo atual.
- **Ramos**: no máximo dois, só locais, uma junção (inalterado).

## Validação do pacote

Extração em pasta limpa, `local.properties` apenas para a validação (não vai no ZIP), suíte, `assembleDebug` e verificação de ausência de segredos, caches, builds e entregas antigas aninhadas. Resultado no fim do TEST_REPORT_0.8.0.md e na resposta da entrega.
