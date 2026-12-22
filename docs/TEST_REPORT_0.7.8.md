# Relatório de testes · 0.7.8 Intelligent Workflows

17/12/2026 · base 0.7.7 (49) → 0.7.8 (50) · ambiente de nuvem Linux, JDK 17, Android SDK 35, Gradle 8.10.2 (wrapper), AGP 8.8.2, Kotlin 2.0.21.

> **APK de teste, não é atualização oficial.** O `app-debug.apk` gerado aqui tem o ID `br.com.helena.mobile.preview.dev`, assinatura de depuração e instala como app separado. A compilação e a assinatura oficiais acontecem no seu ambiente.

## Comandos executados

```bash
./gradlew -I <espelho-externo>.gradle -PhelenaPreview=true --no-configuration-cache --continue :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node tools/test-tab-downloads.js
node tools/test-media-turns.js
```

`-I <espelho-externo>.gradle`: o Maven Central respondeu **429 Too Many Requests** pelo proxy deste ambiente (o mesmo da 0.7.7). Um script de inicialização **fora do projeto** redirecionou `repo.maven.apache.org` para o espelho público do Google (`maven-central.storage-download.googleapis.com`). Ele não acompanha o ZIP e não muda nenhuma dependência. Esse 429 é do ambiente de compilação, não tem relação com os limites de uso de provedores dentro do app (que o app trata como "Limite de uso (429)").

## Resultados

| Verificação | Base 0.7.7 (medida aqui) | 0.7.8 |
|---|---|---|
| Testes unitários | 31 classes, 266 testes, 0 falhas, 0 erros, 3 ignorados | **33 classes, 289 testes, 0 falhas, 0 erros, 3 ignorados** |
| Avisos do compilador Kotlin | 1 (`quadraticBezierTo` em BrainScreen.kt:917) | 1, o mesmo. Nenhum aviso nos arquivos novos |
| `assembleDebug` | OK | OK · versionCode 50 · versionName 0.7.8 · `.preview.dev` · SHA-256 `ed9310633841ec5aa8a0da801ddc26973a86d20e798f23be6f02de4e37e236d4` (só para conferência deste ambiente) |
| `lintDebug` | 18 avisos, 1 informativo, 0 erros | **18 avisos, 1 informativo, 0 erros** — mesmos IDs: GradleDependency 7, ApplySharedPref 6, UsableSpace 2, SetJavaScriptEnabled 1, DataExtractionRules 1, ObsoleteSdkInt 1, AutoboxingStateCreation 1 (info). Nenhum aviso em arquivo novo |
| `tools/test-tab-downloads.js` | OK | OK (saída 0): sprite.png, projeto.zip, build.apk, anuncio.mp4 com início, supressão de duplicata, bytes e nova tentativa |
| `tools/test-media-turns.js` | OK | OK (saída 0): 6 verificações simuladas |

Os 23 testes novos: `Workflows078Test` (18) e `Regression078Test` (5). Os testes 074-01 a 074-06 (`Regression074Test`, 10 testes), o Terminal (`Terminal077Test`, 19; `Regression077Test`, 4) e as Skills (`Skills076Test`, 17) continuam passando sem alteração.

## Cobertura dos critérios de aceite (provedores e abas simulados, sem créditos)

| Critério | Teste | Evidência |
|---|---|---|
| Modelo "Preparar atualização" ponta a ponta | `updateTemplateRunsEndToEndWithManualSendAndProjectSwitch` | 2/3 locais sem aprovação; briefing para em aprovação com destino zEric; texto com Nebulosa e sem Canela; retirar trecho muda o hash; toque duplo recusado; uma tarefa; resposta registrada → tarefa 1/1, fluxo 3/3, uma entrega na conversa t1 com `workflow:<id>` |
| Troca para Aurora II e fechar dos recentes durante a espera | mesmo teste + teste Android abaixo | Aurora II roda o modelo offline (Canela, sem Nebulosa); motor recriado do disco encontra a mesma execução em Aguardando resposta; nenhuma etapa local refeita, nenhuma tarefa nova |
| Modelo offline e saída consolidada | `offlineTemplateConsolidatesAndFirstStepDataInfluencesOutput` | 2 etapas no aparelho, nenhum executor externo, seções 1 e 2 |
| Resultado da 1ª etapa influencia o final (2 conjuntos de dados) | mesmo teste | Aurora × Aurora II e foco "acessibilidade" × "tipografia" geram textos finais diferentes e exclusivos |
| Fluxo personalizado | mesmo teste e `changedInputInvalidatesDependentsAndAsksReview` | resumo → briefing com mapeamento de dados |
| Validação do editor | `validationBlocksCircularForwardForeignAndIncompatibleMappings` | circular, futura, saída inexistente, entrada de texto recebendo saída, outro projeto, citação de outro projeto, obrigatória vazia, ativação faltando com botão |
| Editar não altera execução iniciada | `editingDefinitionNeverChangesStartedRunAndRevisionGrows` | revisão +1; execução mantém nome e etapas; um aberto por fluxo; remover bloqueado |
| Recusa | `refusalCancelsWithoutSending` | cancelado, "Nada foi enviado", nenhuma execução externa |
| Revogação e versão | `revocationAndVersionChangeBlockResume` | aprovação e Continuar recusados com "revogada", sem confirmações; versão congelada na execução |
| Interrupção antes/depois do envio | `appKilledBeforeAndAfterSendIsReconciledWithoutDuplicates`, `localStepInterruptedIsRepeatedOnlyOnContinue` | antes: "é seguro repetir", repetir sem refazer locais; depois: tarefa reencontrada pelo texto; duas candidatas: Conferência necessária e escolha manual; nada é retomado sozinho |
| Entrada alterada | `changedInputInvalidatesDependentsAndAsksReview` | etapa e dependentes "Refazer", pausa, novo texto exige nova aprovação; dados mudados após a prévia não enviam |
| Evento duplicado e autodisparo | `taskCompletionOnlySuggestsOnceAndNeverSelfTriggers` | linha de base, uma sugestão, outro projeto ignorado, mesmo evento não inicia duas vezes, tarefas de fluxos não sugerem |
| Retorno tardio | `cancelExplainsManualSendAndLateReturnDoesNotResume` | aviso único, fluxo continua cancelado, nada entregue |
| 503, 429, rede, térmica | `providerFailuresPauseRespectWaitAndNeverSwitchProvider` | causa nomeada, espera do 429 respeitada, "Nenhum outro provedor", Continuar repete só a etapa |
| Memória sem consentimento | `memoryExcerptsStayOutWithoutConversationConsent` | trecho "fontes" travado e fora do texto |
| Conversa removida | `deliveryFallsBackToProjectResultsWhenConversationIsGone` | resultado guardado e aviso de Resultados |
| Restauração | `recordsRoundTripAndRestoreDisablesTriggersWithoutRuns`, `backupV5CarriesFlowDefinitionsOnlyAndV4StillReads` | projeto remapeado, gatilho desligado, nenhuma execução; v5 só com fluxos, v4 continua v4 e é lida |
| IDs inválidos | `invalidStoredIdsAreRejected` | caminho, projeto sem UUID e prefixo de modelo recusados |
| Terminal | `terminalFlowCommandsRespectAuthorizationScopeAndPreview`, `terminalGrammarForFlows`, `helpDocumentsFlowCommands` | nada listado sem autorização; escopo por projeto; prévia não autoriza envio; toque duplo; status/retomar/cancelar por ID curto; ajuda e docs |
| Compatibilidade | `oldSkillRunRecordsDecodeAndNewFieldsRoundTrip`, `briefingDeclaresDataInputsAndKeepsRegisteredApartFromSuggestions` | registros 0.7.7 carregam; briefing 1.1.0; `(dados)` no SKILL.md |
| Downloads, abas e mídia | scripts Node + `TabDownloadsTest`, `ImageVideoJobTest` | sem alteração em ImageVideoWorkflow.kt, TabDownloads.kt ou scripts de mídia; fluxo de texto não exige provedor de mídia |

## Verificação no app Android real (Robolectric, fora da entrega)

Num rascunho separado (cópia do projeto com Robolectric 4.14.1 e Compose UI Test, não incluídos no ZIP), três testes usaram o `HelenaChat`, o `SkillRunner`, o `HelenaOrchestrator` e os arquivos reais, com dados fictícios e um zEric simulado:

1. Jornada completa: modelo → salvar → prévia → iniciar → 2/3 e aprovação com o texto exato → aprovar → tarefa assistida → aprovar plano, assumir e colar a resposta → **3/3** e resultado final.
2. **Troca de projeto e reabertura**: com Aurora aguardando o zEric, Aurora II ativa as skills e roda o modelo offline (Canela, sem Nebulosa); um novo `HelenaChat` (app reaberto) encontra a execução da Aurora em Aguardando resposta com a mesma tarefa; a resposta conclui 3/3 sem tarefa nova e o resultado é entregue.
3. Fonte 130%: modelo offline concluído.

As capturas estão em `docs/renders_0.7.8/` (01 início vazio, 02 editor do modelo, 03 início com fluxo, 04 prévia, 05 aprovação do briefing, 06 aguardando resposta, 07 concluído, 08 início com histórico, 09 offline em fonte 130%). Elas levaram a três ajustes: o botão "Alterar pedido" sumia durante a espera, a prévia de trechos mostrava `##` do Markdown e o aviso do topo ficava velho; também o histórico passou para antes dos modelos. **Não substituem o teste no A14.**

## Bloqueios reais

- Sem aparelho: teclado, gestos, 3 botões, TalkBack, aba real do zEric, modo avião, A14 frio e aquecimento não foram verificados fisicamente.
- O 429 do Maven Central exigiu o espelho externo descrito acima.

## Validação do pacote

`laCreme_0.7.8_source_completo.zip` foi extraído numa pasta vazia e compilado só com o wrapper incluído (mais `local.properties` apontando o SDK e o espelho externo do Maven, ambos fora do pacote): `:app:testDebugUnitTest :app:assembleDebug` → 289 testes, 0 falhas, 3 ignorados; APK de teste 0.7.8 (50). O pacote exclui `.git`, `.gradle`, `.kotlin`, `build/`, `local.properties`, o script de espelho, credenciais e dados pessoais. O SHA-256 do ZIP é informado fora dele (`laCreme_0.7.8_source_completo.zip.sha256`).
