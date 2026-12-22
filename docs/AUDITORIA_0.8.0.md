# Auditoria · 0.8.0 (base 0.7.9, versionCode 51)

Escopo: o código-fonte da 0.7.9 do kit (o mesmo da entrega 0.7.9 mais o CHECKLIST_A14_0.8.0.md do usuário). Prioridades, em ordem: perda de dados, quebra de isolamento, envio indevido, travamento e duplicação. Cada causa reproduzida foi corrigida sem reescrita geral, com teste antes e depois quando o comportamento é testável fora do aparelho.

Legenda da evidência: **código** = leitura do código; **teste** = teste automatizado executado nesta entrega; **A14** = só no aparelho (pendente, ver CHECKLIST_A14_0.8.0.md).

## Achados corrigidos

| ID | Prioridade | Achado (causa) | Efeito observado | Correção | Evidência |
|---|---|---|---|---|---|
| F1 | Duplicação / continuidade | `WorkflowRunner.load()` só era chamado ao abrir Workspace, Terminal ou Integrações. Sem isso, o acompanhamento de tarefas e o laço de horários não existiam | Fluxo esperando o zEric não avançava com o retorno registrado pelo Escritório enquanto o usuário ficava no chat geral; horários não eram observados | O `PersonalOsRunner.start()` carrega os motores locais na abertura do app (sem rede), e `MainActivity.onStart` chama `workflows.resume()` | código; teste `personalOsFollowsA14DemoWithoutLeakOrDuplicates080` (reconciliação após reabrir) |
| F2 | Desempenho / segundo plano | O laço de horários lia `events.json` e as definições a cada 60 s mesmo com o app em segundo plano, e não reconciliava imediatamente ao voltar | Leitura de disco periódica em segundo plano; sugestão só aparecia até 60 s depois de voltar | Laço só com o app visível (`foreground`); `onStop` → `background()`; `onStart` → `resume()` reconcilia retornos, tarefas e horários uma vez, com proteção contra chamadas repetidas | código; testes de horário (abaixo) |
| F3 | Travamento aparente | `HelenaChat.selectProject` retornava em silêncio com a Helena ocupada, importando ou roteando | Toque em fonte, Atividades ou Hoje parecia não responder | `switchSpace(projectId, threadId)` devolve o motivo ("A Helena está respondendo…", "projeto não existe mais", "conversa de origem foi apagada"), mostrado em Hoje; nada muda quando recusado | código; render 01/02 |
| F4 | Perda de evento | `observeSchedule` só considerava o horário de **hoje** (`minute >= slot`). App fechado no horário e reaberto no dia seguinte antes do horário: a ocorrência anterior se perdia sem aviso. Ao mesmo tempo, sugestões de dias sem abrir podiam acumular | Ocorrência perdida; possível acúmulo | Ocorrência mais recente (`latestScheduleOccurrence`); uma sugestão pendente por fluxo (a nova substitui a antiga, marcada como tratada); título com atraso em h/min | **antes**: o teste novo falha na 0.7.9 (`NoSuchElementException: List is empty`, nenhuma sugestão). **depois**: `scheduleRecoversMissedDayOnceAndNeverAccumulates080` e `scheduleOccurrenceAndTitle080` passam; `scheduleCreatesOneDedupedSuggestionAndShowsAndroidDelay` (0.7.9) segue verde |
| F5 | Continuidade | Conversas não tinham horário; não havia como listar as recentes nem dizer "há 35 min" | — | Chave separada `updated` por conversa (`helenaThreadKey("updated", projeto, conversa)`), gravada quando entradas mudam (chat e retornos do escritório). Lista de conversas inalterada (compatível) | código; `PersonalOs080Test` |
| F6 | Duplicação | `SkillRunner.load()` não tinha proteção contra chamadas simultâneas (Workspace, fluxos e Hoje) e podia criar dois coletores de tarefas | Sincronização de execuções em dobro (idempotente, mas trabalho e gravação repetidos) | Bandeira `loading` | código |
| F7 | Desempenho | `ProjectDesk` também sincronizava as skills com as tarefas a cada mudança, além do coletor do `SkillRunner` | Duas sincronizações por mudança de tarefa com o Workspace aberto | Removida a do `ProjectDesk`; fica só a do `SkillRunner` | código; suíte completa verde |
| F8 | Clareza / duplicação de status | Um fluxo esperando tarefa aparecia como "Aguardando resposta" mesmo quando a tarefa pedia aprovação do plano ou envio manual; a tarefa também aparecia separada em Tarefas | Duas entradas para o mesmo trabalho, sem dizer o que fazer | No Personal OS o fluxo é o registro de topo e herda o estado da tarefa vinculada (aprovar, enviar, conferir, falha). A tarefa e as execuções de skill do fluxo não são listadas de novo | `todayPrioritizesWhatNeedsYouAndNeverDuplicatesTheSameWork`, `personalOsFollowsA14DemoWithoutLeakOrDuplicates080` |

## Verificado sem alteração

| Área | Resultado | Evidência |
|---|---|---|
| Backup | Exportação lê os registros do disco (snapshots), não o estado da tela. Conversas, preferências do Personal OS (`helena_os`) e horários das conversas não entram no backup; integrações, tokens e pareamentos continuam fora; restaurar não reativa permissões externas | código; `integrationsAndPairingsNeverEnterTheBackup`, `oldBackupsStillRestoreAndNewDataIsKept`, `backupV4KeepsSpacesAndSkillsWithoutSecrets`, `tamperedBackupIsRejected` |
| Migração | Listas de conversas antigas, fontes antigas do chat (sem `ref`) e `events.json` antigo são lidos sem mudança; nenhum dado é apagado | `chatSourcesKeepLegacyMemoryAndAcceptOnlyValidRecords`, `UpdateCompatibilityTest`, `HelenaThreadsTest` |
| Grafo e memória | `brainStore.load`, `scopedGraph` e `stageDivergence` rodam em IO; Hoje lê só `links()` (preferências) | código |
| Hoje | Montagem fora da thread principal (IO + Default), atraso de 300 ms para agrupar rajadas; listas imutáveis lidas na principal | código |
| WebViews | Sem mudança em perfis, login, retorno de autenticação, troca de app, recuperação do renderer, downloads ou limite de WebViews (`trimViewsUnderPressure`) | código; `TabDownloadsTest`, scripts Node de downloads |
| Isolamento | Hoje e respostas filtram por projeto; "Aurora" ≠ "Aurora II"; no geral cada item tem origem | `PersonalOs080Test` (10 testes), `auroraAndAuroraIINeverSeeEachOther` |
| Envio indevido | Nada em Hoje aprova, envia ou inicia; sugestão só abre prévia; perguntas não chamam provedor | código; testes de fluxo (aprovação, recusa = 0 chamadas) |
| 429 / 503 / rede / tardio | Inalterados e verdes | `providerFailuresPauseRespectWaitAndNeverSwitchProvider`, `rateLimitPausesWithWaitAndNoCall`, `cancelExplainsManualSendAndLateReturnDoesNotResume` |
| Resultado externo incerto | Vai para conferência; Hoje mostra "Conferência necessária" em primeiro e a sugestão manda conferir antes de repetir | `timeoutAfterSendNeedsCheckAndNeverResends`, `personalOsShowsMcpApprovalThenUncertainCheck080` |
| Proteção térmica e consentimento por conversa | Inalterados | `thermalPauseStopsBothBranches`, `memoryExcerptsStayOutWithoutConversationConsent`, `modeExecutorAndThermalPauseAreSeparate` |
| CLI | Pareamento por projeto, expiração, revogação, aprovação no app | `pairingCodeIsSingleUseExpiresAndLimitsAttempts`, `revokedOrExpiredPairingAndBrowsersAreRefused`, `proposalLimitsRateLimitAndRevocationRefusesPending` |

## Decisões

- **Sem WorkManager**: sem notificação (que ampliaria permissões), ele não entregaria nada além da reconciliação ao voltar ao app, e nada pode executar sozinho. Registrado em PENDENCIAS_0.8.0.md.
- **Sem executor novo**: Hoje e as respostas reutilizam WorkflowRunner, SkillRunner, orquestrador, stores e integrações. O status mostrado é o título do próprio registro (`WorkflowRunState.title`, `DelegationState.title`, `SkillRunState.title`, `ProposalState.title`).
- **Sem medições inventadas**: não há métrica física nesta entrega. Tempo de montagem de Hoje e consumo no A14 ficam para o roteiro físico.

## Mapa das funções do checklist

Ver a seção "Mapa de estado" em CHECKLIST_A14_0.8.0.md (implementada / parcial / ausente, com evidência e caminho exato).
