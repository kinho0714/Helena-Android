# Auditoria e pendências · 0.7.7

Base: `HelenaAndroid` da 0.7.6 (48), recebida no kit `laCreme_0.7.7_Kit_Claude.zip`, sem histórico Git. Pacote `br.com.helena.mobile.preview`. Dependências sem alteração: AGP 8.8.2, Kotlin 2.0.21, Gradle 8.10.2, SDK 35. Antes de qualquer mudança, a suíte da base rodou com 243 testes, 0 falhas e 3 ignorados (arquivos privados opcionais ausentes). O lint da base foi guardado para comparação. Cada item da revisão foi verificado no caminho real do código da 0.7.6. Só foi corrigido o que falhava. **Nenhum teste em aparelho físico ou emulador** (o ambiente não tem `/dev/kvm`). A coluna "Confirmação física" fica em aberto até o roteiro do A14.

## Prioridade alta (REVISAO_0.7.6_para_0.7.7.md)

| Área | Reproduzido? | Evidência no código 0.7.6 | Mudança na 0.7.7 | Teste automatizado (passou) | Confirmação física |
|---|---|---|---|---|---|
| Isolamento: Nebulosa × Canela | Não. O isolamento das Skills estava correto. | `SkillRunner.projectData` lê só o projeto da execução. `SkillLedger` recusa outro projeto. | Terminal com espaço próprio por projeto. Toda leitura, `status`, `cancelar`, abertura de fonte e retorno assíncrono validam o ID do projeto. | `auroraAndAuroraIINeverSeeEachOther`, `sameSkillInBothSpacesKeepsResultsApart`, `sameSkillInAuroraAndAuroraIIDoesNotMixData` (0.7.6) | Pendente (passo 3 do roteiro) |
| Isolamento: troca de projeto durante a prévia | **Sim, parcial.** A confirmação (`SkillRunner.confirm`) não verificava de novo se o projeto ainda existia, se a skill continuava ativa e na mesma versão, nem se os dados tinham mudado desde a prévia. | `confirm(runId)` só chamava `SkillLedger.confirm`. | `skillConfirmationIssue` + `skillPreviewFingerprint` (`Skills.kt`). A confirmação recebe o projeto esperado e descarta a prévia desatualizada sem executar. Vale para o Terminal e para a aba Skills. Trocar de espaço no Terminal descarta a prévia aberta. | `switchingDuringConfirmationDiscardsAndLateResultsStayAtOrigin`, `confirmationRechecksProjectAuthorizationAndStalePreview` | Pendente (passo 4) |
| Isolamento: consulta, resultado e cancelamento cruzados | **Sim, parcial.** `SkillRunner.cancel(runId)` aceitava qualquer ID, sem projeto. | Cancelamento sem verificação de origem. | `cancel(runId, expectedProject)` recusa execução de outro projeto. No Terminal, IDs só são procurados dentro do projeto atual. | `auroraAndAuroraIINeverSeeEachOther` (status, cancelar e resultado cruzados) | Pendente (passo 3) |
| Skills importadas: SKILL.md duas vezes, versão nova com permissões ampliadas, Bash | Não. O fluxo já estava correto. | `importPreview` não duplica conteúdo idêntico e marca a versão com alcance maior como "a revisar". `allowed-tools: Bash` vira aviso. | Nenhuma no import. O Terminal mostra "versão nova com alcance a revisar" e não executa. | `importedSkillTwiceThenWiderUpgradeNeedsReviewEverywhere`, `bashDeclaredBySkillIsOnlyAWarning` | Pendente (passo 6) |
| zEric: toque duplo | Não. | `SkillLedger.confirm` só aceita PREPARED. | Também `confirming` (conjunto em memória) no SkillRunner e janela de 1 s para comando repetido no Terminal. | `doubleTapAndSimultaneousEnterDoNotDuplicate`, `doubleTapCancelFailureAndRetryWithoutResend` (0.7.6) | Pendente (passo 5) |
| zEric: duas conversas no mesmo projeto | **Sim.** `recordOfficePlan` gravava o registro na conversa **ativa** no momento, não na que iniciou a execução. Com outro projeto sem conversa "original", o registro era descartado sem aviso. | `HelenaChat.recordOfficePlan` usava `activeThread`. | `officeThreadTarget` (`HelenaThreads.kt`) e parâmetro `thread` em `HelenaOrchestrator.add` e `recordOfficePlan`. A execução da skill leva a conversa de origem. | `officeReturnGoesToTheOriginConversation`, `zEricBriefingFromTerminalKeepsAssistedFlowAndRecordsOneOfOne` | Pendente (passo 5) |
| zEric: consentimento da API | **Sim.** Ao executar via API, o consentimento lido era o da conversa ativa, não o da conversa de origem da execução. | `chat.consent` global. | `HelenaChat.consentFor(projectId, thread)`. | `confirmationRechecksProjectAuthorizationAndStalePreview` | Não exigido (sem API real) |
| Persistência: encerrar e reabrir durante a espera | **Sim, parcial.** Execuções AGUARDANDO só eram sincronizadas com o escritório quando a aba Skills/Workspace estava aberta. Fechado o Workspace, a tarefa concluída não atualizava a execução até a próxima abertura. | Sincronização chamada pela tela. | `SkillRunner.load()` observa `orchestrator.tasks` (`snapshotFlow`) e sincroniza sempre. O Terminal restaura o estado real e marca como interrompida a execução que estava rodando no aparelho. Nada é reenviado. | `processRecreationSignalsInterruptionAndNeverResends`, `terminalRunsPersistAndOldRecordsStillLoad`, `storeSurvivesProcessRecreationWithoutResending` (0.7.6) | Pendente (passo 7) |
| Persistência: projeto removido | **Sim.** `projectData` usava `first {}`: com o projeto apagado, a mensagem era uma exceção técnica (`NoSuchElementException`). | `SkillRunner.projectData`. | `firstOrNull` com "O projeto não existe mais. Nada foi executado." `appendSkillEntries` também deixou de falhar. | `projectRemovedBlocksReadsAndExecution` | Pendente |
| Persistência: perfis Web, abas, tarefas, modelos, downloads | Não verificável sem aparelho. | Nenhum desses módulos foi alterado (ver ARQUIVOS_MODIFICADOS_0.7.7.txt). | Nenhuma. | Suíte completa (266). Node: `test-tab-downloads.js`, `test-media-turns.js`. | Pendente (passo 1) |
| Backup v4 e anteriores | Não. | `PortableBackup.kt` sem alteração. O histórico e a autorização do Terminal não entram no backup e não são restaurados. | Nenhuma. | `backupV4KeepsSpacesAndSkillsWithoutSecrets`, `oldBackupsStillRestoreAndNewDataIsKept`, `skillRestoreNeverOverwritesLocalVersions`, `tamperedBackupIsRejected`, `PortableBackupTest` (5) | Pendente em perfil de teste (passo 8) |
| Executores divergentes | **Sim, menor.** A lista de executores do diálogo Skills era montada na tela. | Duplicação. | `allowedSkillExecutors` e `defaultSkillExecutor` usados pelo diálogo e pelo Terminal. | `executorsMatchBetweenSkillsDialogAndTerminal` | Não exigido |

## Itens da 0.7.4 (suíte reexecutada)

| ID | Estado na 0.7.7 | Teste (passou) | Confirmação física |
|---|---|---|---|
| 074-01 | Sem mudança. Deduplicação e retomada presentes. | `reimportAndResumeDoNotDuplicateProposalsOrDocuments` | Dois lotes reais e interrupção pelo sistema |
| 074-02 | Sem mudança. Versão exige fonte específica. | `versionAnswerNeedsTheExactApprovedLine` | Pergunta livre e abertura da fonte no Workspace |
| 074-03 | Sem mudança. Protocolo interno filtrado. | `toolProtocolIsNeverShownAndRunsOnce` | Respostas fragmentadas de motores reais |
| 074-04 | Sem mudança. Contagem comum. | `officeAndChatCountTheSameReadyEmployees` | Chat × escritório com funcionário ocupado |
| 074-05 | Sem mudança. Pausa por tipo. O Terminal mostra a mesma linha de pausa. | `modeExecutorAndThermalPauseAreSeparate`, `providerAndThermalPausesAreNamedWithTheWait` | Retorno do segundo plano com o aparelho frio. Não provocar aquecimento |
| 074-06 | Sem mudança. 503 e 429 com horário de retomada, sem trocar de provedor. | `unavailableAndRateLimitAreDistinctAndShowTheWait`, `providerAndThermalPausesAreNamedWithTheWait` | Espera, cancelamento e retomada. Não provocar limite real |

## Terminal: requisitos e cobertura

| Requisito | Implementação | Teste |
|---|---|---|
| Lista fechada, sem shell/processos/WebView | `parseTerminalCommand` → `TerminalCommand` tipado. Os arquivos do Terminal não importam `Runtime`, `ProcessBuilder`, `WebView` ou `exec`. | `terminalSourcesNeverReachShellProcessesOrWebView`, `grammarAcceptsQuotesFieldsAndAliases`, `invalidInputIsRefusedWithAUsefulMessage` |
| Erros sem efeitos | Erros param antes de qualquer efeito. | `errorsNeverPrepareCreateTasksOrCallProviders` |
| Autorização por projeto e sessão | `TerminalAccess` ASK/GRANTED/DENIED em memória. Revogar bloqueia de novo. | `nothingIsReadBeforeAuthorizationAndRevocationBlocksAgain` |
| Histórico limitado, sem credenciais | `TerminalHistoryStore` (40 por projeto), apagar separado de `limpar`. | `historyIsPerProjectWithoutCredentialsAndSeparateFromClear` |
| Saída limitada | 6.000 caracteres por comando, 160 linhas, 20 itens por lista. | `longOutputIsClippedAndScreenStaysBounded` |
| Sugestão só preenche | Ações FILL nunca executam. | `pendingSkillKeepsRegisteredAndSuggestionsApartFromTerminal` |
| Cancelamento | Confirmação explícita. Aviso de que não desfaz envio manual. | `cancelAsksForConfirmationAndNeverUndoesAManualSend` |

## Pendências e limites conhecidos

- **Teste físico de toda a entrega** (roteiro CHECKLIST_A14_0.7.7.md): teclado aberto, navegação por gestos e por 3 botões, TalkBack, fonte grande, modo avião, troca de app durante a espera do zEric.
- **Assinatura:** a keystore oficial não estava disponível. O APK deste ambiente é de teste (`br.com.helena.mobile.preview.dev`, certificado Android Debug) e **não atualiza** a instalação oficial. Compile e assine com as variáveis `LACREME_SIGNING_*` no ambiente seguro.
- As telas em `docs/renders_0.7.7/` foram geradas por Robolectric (JVM) com dados fictícios, num projeto de rascunho fora do ZIP. Elas não substituem a verificação no A14: fontes, insets reais e teclado podem diferir.
- A autorização do Terminal vale só na sessão do app, de propósito. Depois de reiniciar, é preciso autorizar de novo.
- O cancelamento local não desfaz um envio manual já feito na aba do zEric. A interface avisa.
- Aviso de compilação herdado da base (`BrainScreen.kt:917`, `quadraticBezierTo` obsoleto). Não foi alterado.
- Fluxos encadeados: 0.7.8. CLI, agentes e MCP: 0.7.9. Nada disso foi antecipado.
