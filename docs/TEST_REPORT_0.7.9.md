# Relatório de testes · 0.7.9 Advanced Agent Integration, CLI e MCP

18/12/2026 · base 0.7.8 (50) → 0.7.9 (51) · ambiente de nuvem Linux, JDK 17, Android SDK 35, Gradle 8.10.2 (wrapper), AGP 8.8.2, Kotlin 2.0.21, Node 22.

> **APK de teste, não é atualização oficial.** O `app-debug.apk` gerado aqui tem o ID `br.com.helena.mobile.preview.dev`, assinatura de depuração e instala como app separado. A compilação e a assinatura oficiais acontecem no seu ambiente. Nada foi publicado, desinstalado ou assinado com chave nova.

## Comandos executados

```bash
./gradlew -I <espelho-externo>.gradle -PhelenaPreview=true --no-configuration-cache --continue :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node tools/test-tab-downloads.js
node tools/test-media-turns.js
node tools/test-mcp-demo.js
```

`-I <espelho-externo>.gradle`: como na 0.7.7 e 0.7.8, o Maven Central respondeu **429** pelo proxy deste ambiente. Um script **fora do projeto** apontou `repo.maven.apache.org` para o espelho público do Google. Ele não acompanha o ZIP e não muda dependências.

## Resultados

| Verificação | Base 0.7.8 (medida aqui antes de mudar) | 0.7.9 |
|---|---|---|
| Testes unitários | 33 classes, 289 testes, 0 falhas, 0 erros, 3 ignorados | **36 classes, 329 testes, 0 falhas, 0 erros, 3 ignorados** |
| Ignorados | `GenesisTest.privateDossierWhenProvided`, `FunctionalStabilizationTest.realDossierWhenSupplied`, `HybridWorkTest.deviceOutputReplayWhenSupplied` (exigem dados reais do usuário) | os mesmos 3 |
| Avisos do compilador Kotlin | 1 (`quadraticBezierTo`, BrainScreen.kt:917) | 1, o mesmo (um aviso novo de tipo anulável em WorkflowEngine.kt foi corrigido) |
| `assembleDebug` | OK | OK · versionCode **51** · versionName **0.7.9** · `.preview.dev` · SHA-256 `fb6a851a90daf46cf65ba995d4c1e257741a6e079ec23497386e5ea35b27665d` (só para conferência deste ambiente) |
| `lintDebug` | 18 avisos, 1 informativo, 0 erros | **18 avisos, 1 informativo, 0 erros** — mesmos IDs: GradleDependency 7, ApplySharedPref 6, UsableSpace 2, SetJavaScriptEnabled 1, DataExtractionRules 1, ObsoleteSdkInt 1, AutoboxingStateCreation 1 (info). Os 4 achados que surgiram nos arquivos novos foram corrigidos (3 estados com boxing) ou justificados no código (`commit()` síncrono ao apagar token) |
| `tools/test-tab-downloads.js` | OK | OK (saída 0) |
| `tools/test-media-turns.js` | OK | OK (saída 0): 6 verificações |
| `tools/test-mcp-demo.js` (novo) | — | OK (saída 0): servidor Node em JSON e SSE, sessão, Origin, versão, erro da ferramenta; CLI sem app (uso, porta, sem pareamento, app desligado) |

**Diferença de testes (+40, +3 classes):** `Mcp079Test` (12), `Workflows079Test` (17), `Integrations079Test` (11). Nenhum teste anterior foi alterado, removido ou ignorado. `Workflows078Test` (18), `Regression078Test` (5), `Terminal077Test` (19), `Skills076Test` (17) e `Regression074Test` (10) passam sem mudança — inclusive os fluxos lineares, depois de o motor passar a tratar dependências como grafo.

## Demonstração obrigatória (automatizada)

`Workflows079Test.mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied` usa o **motor real**, o **cliente MCP real** por HTTP, o **servidor de demonstração** em 127.0.0.1, o **canal local real** (`LoopbackServer` + `AgentBridge`) e a **CLI Node real** (`tools/lacreme-cli.js` via `ProcessBuilder`):

1. Aurora: a CLI pareia (código lido da entrada, não de argumento) e propõe o fluxo; nada roda até a aprovação no app.
2. Aprovada a proposta, o resumo local roda (contém "Nebulosa") e a etapa MCP para em aprovação; **0** chamadas até aqui.
3. Só o trecho `A paleta Nebulosa guia a Aurora` é enviado: o servidor recebeu exatamente `{"texto":"A paleta Nebulosa guia a Aurora"}`; a etapa mostra `palavras = 6`.
4. `lacreme status <proposta>` e `status <execução>` mostram `palavras=6`.
5. Aurora II (Canela) pareia outra CLI: `status <ID da Aurora>` → saída 1, "Nenhuma proposta ou execução…"; `ferramentas` → nenhum servidor ativo.
6. Nova proposta em Aurora, aprovação da chamada **recusada**: fluxo cancelado e **nenhum tools/call novo** (contador continua 1).

Isso prova o **protocolo e a lógica**. Não é validação física: Termux real, toque, TalkBack, rede e temperatura do A14 continuam no CHECKLIST_A14_0.7.9.md.

## Cobertura dos critérios

| Critério | Teste | Evidência |
|---|---|---|
| MCP: initialize, initialized, tools/list paginado, tools/call | `initializeNegotiatesVersionAndListsToolsAcrossPages`, `callReturnsStructuredCountJsonAndSse` | versão negociada; 2 páginas; contagem 6 em JSON e SSE |
| Sessão expirada, sem reenvio | `expiredSessionReinitializesForListingButNeverResendsCalls` | listar reinicializa; `tools/call` com sessão encerrada vira falha sem reenvio |
| Tempo esgotado depois do envio | `timeoutAfterSendIsUncertainAndServerIsToldToCancel`, `timeoutAfterSendNeedsCheckAndNeverResends` | `notifications/cancelled` recebido; etapa em Conferência; 1 chamada |
| Cancelamento / desconexão | `abortFromAnotherThreadCancels`, `restartDuringCallBecomesUncertain` | aborto em outra thread; app reiniciado no meio → Conferência |
| Falhas distinguidas (429, 503, rede, redirecionamento, malformado) | `failuresAreDistinguished`, `rateLimitPausesWithWaitAndNoCall`, `malformedOutputIsUncertainAndLimitsAreDistinguished` | tipos distintos; `Retry-After` respeitado; redirecionamento recusado |
| Erro da ferramenta nunca é sucesso | `Mcp079Test.toolErrorIsNeverSuccess`, `Workflows079Test.toolErrorIsNeverSuccess` | etapa FAILED, sem saídas, sem resultado final |
| Esquemas | `schemaSubsetAndArguments`, `schemaHashChangesWhenContractChanges` | lista bloqueada com o motivo (`itens`); argumento acima do limite não é truncado |
| Saída é dado | `toolOutputIsDataNeverCommand` | caracteres de controle e blocos de código removidos; credenciais omitidas |
| Política de destino | `endpointPolicy`, `configuredIsNeverReadyAndNothingIsActiveByDefault` | só HTTPS; HTTP só loopback; credenciais na URL recusadas |
| Só o trecho aprovado sai | `mcpStepCountsOnlyTheApprovedExcerpt` | argumento recebido igual ao aprovado |
| Recusa = zero chamadas | `refusedApprovalMeansZeroCalls` + demonstração | 0 chamadas |
| Confirmação dupla | `doubleConfirmationCallsOnce` | 1 chamada |
| Mudança invalida aprovação | `changingContentSchemaPermissionOrProjectInvalidatesApproval` | conteúdo, projeto, permissão e contrato |
| Limites 3.000/6.000/12.000 | `limitsWarnOnTruncationAndOverLimitArgumentsAreNeverSent` | aviso "trecho truncado"; argumento acima de 3.000 sem hash e sem envio |
| Ramos, junção, retomada por ramo | `branchFailureLetsOtherBranchFinishAndRetryRedoesOnlyTheFailure`, `thermalPauseStopsBothBranches` | ramo B termina; repetir refaz só a falha; térmica para os dois |
| Condição | `conditionsSkipOrRunOnStateAndTypedField` | estado e campo numérico |
| Validação e ciclos | `validationBlocksUnsafeGraphs` | ramos que se enxergam, junção sem ramos, ciclo por condição |
| Agendamento | `scheduleCreatesOneDedupedSuggestionAndShowsAndroidDelay` | uma sugestão por dia/horário; atraso mostrado; nunca inicia |
| Restauração | `restoreOfToolFlowNeedsReviewAndNeverReactivates`, `integrationsAndPairingsNeverEnterTheBackup` | fluxo com MCP restaurado bloqueado; integrações fora do backup |
| Pareamento expirado / revogado | `pairingCodeIsSingleUseExpiresAndLimitsAttempts`, `revokedOrExpiredPairingAndBrowsersAreRefused`, `proposalLimitsRateLimitAndRevocationRefusesPending` | código único, 5 min, 5 tentativas; token revogado/expirado → 401; propostas pendentes recusadas |
| Navegador e DNS rebinding | `realLoopbackServerRefusesNonJsonHostsAndOversize` | Origin e Host estranho → 403 pelo socket real; corpo grande recusado |
| Entre projetos | `cliSeesOnlyItsProjectAndProposalsWaitForTheApp` + demonstração | Aurora II não vê ferramentas, fluxos nem IDs de Aurora |
| Credencial fora do histórico | `nodeCliPairsWithoutTheCodeInArgumentsAndKeepsTheTokenPrivate` | código em argumento recusado; token não aparece na saída; arquivo 600 |
| Kotlin ↔ servidor Node | `kotlinClientTalksToTheNodeDemoServerInJsonAndSse` | contagem 6 nos dois modos |
| Terminal | `terminalListsAgentsToolsAndSuggestionsPerProject` | sem autorização nada; ferramenta bloqueada com motivo; sugestão diz "não é decisão do modelo" |
| Sugestão por regra | `suggestionExplainsItsRuleAndNeverClaimsTheModel` | MCP só onde ativo; privado fica no aparelho |
| Interrupção esperando o zEric | `Workflows078Test.updateTemplateRunsEndToEndWithManualSendAndProjectSwitch`, `appKilledBeforeAndAfterSendIsReconciledWithoutDuplicates` (inalterados) | mesma execução e tarefa após recriar o motor |

## Verificação visual (Robolectric, fora da entrega)

Numa cópia separada do projeto (Robolectric 4.14.1 + Compose UI Test, não incluídos no ZIP), `Render079Test` usou o `HelenaChat` real: servidor de demonstração ligado e verificado, ativado em Aurora, canal da CLI ligado, pareamento e proposta pelo `AgentBridge` real, fluxo "Contar palavras do resumo" criado pela prévia da ferramenta, aprovação do trecho e conclusão com **palavras 6**. Capturas em `docs/renders_0.7.9/` (01 a 07). Elas levaram a 3 ajustes: botão "Parar demonstração" cortado na largura de 360 dp (agora em coluna), ID interno do perfil (`helena-…`) aparecendo na origem do zEric, e rótulo do campo de argumento longo demais sobre a borda. **Não substituem o A14.**

## Bloqueios reais

- Sem aparelho: Termux real, `adb forward`, teclado, TalkBack, 3 botões, modo avião, temperatura e a aba real do zEric não foram verificados fisicamente.
- Nenhum servidor MCP de terceiros foi usado (sem conta, sem custo). A compatibilidade foi verificada contra a especificação e contra dois servidores próprios (Kotlin e Node).
- O 429 do Maven exigiu o espelho externo descrito acima.

## Validação do pacote

O ZIP foi extraído numa pasta vazia e compilado com o wrapper incluído: `-PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug` → 36 classes, 329 testes, 0 falhas, 3 ignorados; APK 0.7.9 (51); scripts Node com saída 0. Detalhes e exclusões no fim de PENDENCIAS_0.7.9.md.
