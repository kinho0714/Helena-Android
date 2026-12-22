# Relatório de testes · 0.8.0 Personal OS

18/12/2026 · versionCode 52 (`-PhelenaPreview=true`) · Kotlin 2.0.21, AGP 8.8.2, Gradle 8.10.2, JDK 21 (alvo Java 17), Node 22. Dados fictícios e provedores locais simulados; nenhuma cota gasta, nenhuma rede externa usada nos testes.

Separação usada em todo o relatório: **teste automatizado** (JVM/Node, nesta máquina) × **render** (Robolectric, JVM) × **aparelho** (não executado aqui; ver CHECKLIST_A14_0.8.0.md).

## Resultado geral

| Etapa | Base 0.7.9 (antes de qualquer mudança) | 0.8.0 |
|---|---|---|
| `:app:testDebugUnitTest` | 36 classes · 329 testes · 0 falhas · 0 erros · 3 ignorados | **37 classes · 343 testes · 0 falhas · 0 erros · 3 ignorados** |
| `:app:assembleDebug` | — | OK (APK de depuração de 26,6 MB gerado e descartado; não vai no ZIP) |
| `:app:lintDebug` | 0 erros · 18 avisos · 1 informação | **0 erros · 18 avisos · 1 informação** (mesmos IDs: GradleDependency 7, ApplySharedPref 6, UsableSpace 2, SetJavaScriptEnabled 1, DataExtractionRules 1, ObsoleteSdkInt 1, AutoboxingStateCreation 1) |
| Compilador Kotlin | 1 aviso herdado (`quadraticBezierTo`, BrainScreen) | Igual; nenhum aviso novo |
| `node tools/test-mcp-demo.js` | OK | OK (JSON e SSE) |
| `node tools/test-media-turns.js` | OK | OK (6 verificações) |
| `node tools/test-tab-downloads.js` | OK | OK (zip, apk, mp4: início, duplicidade, bytes, nova tentativa) |

Os 3 ignorados são os mesmos da base e exigem dados reais do usuário: `GenesisTest.privateDossierWhenProvided`, `FunctionalStabilizationTest.realDossierWhenSupplied`, `HybridWorkTest.deviceOutputReplayWhenSupplied`. Nenhum teste anterior foi alterado ou removido; +14 testes.

Comando (o script de espelho de repositório usado aqui contornou limites do Maven Central e não faz parte da entrega):

```bash
./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

## Testes novos

| Teste | Cobre |
|---|---|
| `PersonalOs080Test.todayPrioritizesWhatNeedsYouAndNeverDuplicatesTheSameWork` | Conjunto A (Aurora/Nebulosa, Aurora II/Canela): fluxo 2/3 esperando zEric é um único item "Aguardando você"; tarefa e skill do fluxo não duplicam; Aurora não vê Canela e vice-versa; geral mostra origem; conversas do geral só no geral |
| `PersonalOs080Test.secondDatasetGivesDifferentPriorities` | Conjunto B (Sandbox3D/Vila Sônia): skill preparada, proposta da CLI e tarefa com 429 em ordem de prioridade, cada uma com origem |
| `PersonalOs080Test.questionsAreRecognizedWithOptionalSpace` | Frases reconhecidas com e sem espaço citado; perguntas de memória não são capturadas |
| `PersonalOs080Test.whereStoppedUsesOnlyRecordsOfTheProjectWithSources` | "Onde parei?" usa só registros do espaço, separa registro de sugestão, fontes clicáveis do mesmo projeto; respostas diferentes por projeto |
| `PersonalOs080Test.nothingRecordedMeansNothingInvented` | Sem dados: diz que não há; espaço inexistente (Abacaxi Lunar 987654): "Nada foi inventado" |
| `PersonalOs080Test.ambiguityAsksForSelectionAndExactNameWins` | Geral com dois espaços ativos pede seleção; "Aurora" exato não pega Aurora II; "aur" é ambíguo; "O que precisa de mim?" no geral lista os dois com origem |
| `PersonalOs080Test.nextStepSeparatesRecordFromSuggestionPerDataset` | Próximo passo muda com o conjunto e com o espaço citado |
| `PersonalOs080Test.refsRoundTripAndRejectForeignIds` | IDs codificados; caminhos e IDs inválidos recusados |
| `PersonalOs080Test.chatSourcesKeepLegacyMemoryAndAcceptOnlyValidRecords` | Fontes antigas de memória continuam válidas; ref adulterado descartado; conversa legada aceita |
| `PersonalOs080Test.answersFollowDataChanges` | Mesmo projeto, dados mudados (retorno registrado): resposta muda, fluxo vira resultado 3/3, tarefa 1/1 não duplica |
| `Workflows078Test.personalOsFollowsA14DemoWithoutLeakOrDuplicates080` | Demonstração A14 com o motor real: Aurora em 2/3 esperando zEric, Aurora II offline concluída, motor recriado (fechar e reabrir), Hoje com um item por trabalho, "Onde parei em Aurora" sem Canela, retorno registrado uma vez (evento repetido), tarefa 1/1, fluxo 3/3, uma entrega na conversa de origem |
| `Workflows079Test.personalOsShowsMcpApprovalThenUncertainCheck080` | Demonstração MCP repetida. **Real**: servidor de demonstração em 127.0.0.1 e cliente HTTP. **Simulado**: projetos, grafo, skills e relógio. Aprovação da chamada → tempo esgotado depois do envio → motor recriado → Hoje mostra "Conferência necessária" com origem; próximo passo manda conferir antes de repetir; uma única chamada |
| `Workflows079Test.scheduleRecoversMissedDayOnceAndNeverAccumulates080` | F4: dia perdido gera uma sugestão com "22 h 30 min"; a nova substitui a antiga; persistida sem duplicar em outro motor; dispensada não volta; nenhuma execução criada |
| `Workflows079Test.scheduleOccurrenceAndTitle080` | Cálculo da ocorrência (hoje ou ontem) e títulos com atraso |

### Antes e depois (F4)

Com `WorkflowEngine.kt` da 0.7.9 (e apenas as funções puras novas acrescentadas para compilar), `scheduleRecoversMissedDayOnceAndNeverAccumulates080` **falha** com `NoSuchElementException: List is empty` (nenhuma sugestão para o dia perdido). Com a 0.8.0, passa.

## Regressões herdadas (revalidadas, todas verdes)

| Área | Testes |
|---|---|
| 074-01 a 06 | `Regression074Test` (10): reimportação sem duplicar, versão aprovada exata, protocolo de ferramenta nunca exibido e executado uma vez, mesmos funcionários prontos no Escritório e no chat, modo × executor × pausa térmica, indisponível × limite com espera, backup v4, backups antigos, skills restauradas sem sobrescrever, backup adulterado |
| Backup | `PortableBackupTest` (5), `Regression074Test` (backup), `integrationsAndPairingsNeverEnterTheBackup`, `backupV5CarriesFlowDefinitionsOnlyAndV4StillReads` |
| Terminal | `Terminal077Test` (19) |
| Skills | `Skills076Test` (17) |
| Fluxos | `Workflows078Test` (19), `Workflows079Test` (20) |
| MCP | `Mcp079Test` (12): contagem, erro nunca é sucesso, tempo esgotado incerto, esquema incompatível, sessão expirada sem reenvio |
| CLI | `Integrations079Test` (11): código de uso único com expiração, revogação, aprovação no app, projeto isolado; servidor de demonstração volta a "não verificado" ao reabrir (porta nova) |
| Mídia | `ImageVideoJobTest` (11), `tools/test-media-turns.js` |
| Abas e downloads | `TabDownloadsTest` (3), `BrowserNavigationTest` (10), `tools/test-tab-downloads.js` |

## Por classe (0.8.0)

| Classe | Testes | Ignorados | Falhas | Erros |
|---|---|---|---|---|
| BrainRelationsTest | 11 | 0 | 0 | 0 |
| BrainReviewTest | 12 | 0 | 0 | 0 |
| BrainTest | 12 | 0 | 0 | 0 |
| BrowserNavigationTest | 10 | 0 | 0 | 0 |
| ChatMarkdownTest | 2 | 0 | 0 | 0 |
| DelegationTest | 14 | 0 | 0 | 0 |
| FunctionalStabilizationTest | 15 | 1 | 0 | 0 |
| GeminiReviewTest | 5 | 0 | 0 | 0 |
| GenesisTest | 8 | 1 | 0 | 0 |
| HelenaCoreTest | 13 | 0 | 0 | 0 |
| HelenaResilienceTest | 13 | 0 | 0 | 0 |
| HelenaThreadsTest | 2 | 0 | 0 | 0 |
| HelenaToolsTest | 10 | 0 | 0 | 0 |
| HybridWorkTest | 11 | 1 | 0 | 0 |
| ImageVideoJobTest | 11 | 0 | 0 | 0 |
| Integrations079Test | 11 | 0 | 0 | 0 |
| IntelligenceTest | 12 | 0 | 0 | 0 |
| LocalLabMetricsTest | 3 | 0 | 0 | 0 |
| LocalModelsTest | 5 | 0 | 0 | 0 |
| Mcp079Test | 12 | 0 | 0 | 0 |
| OfficeTest | 13 | 0 | 0 | 0 |
| P0StabilityTest | 7 | 0 | 0 | 0 |
| **PersonalOs080Test** | **10** | 0 | 0 | 0 |
| PortableBackupTest | 5 | 0 | 0 | 0 |
| QuotaReadingTest | 3 | 0 | 0 | 0 |
| Regression074Test | 10 | 0 | 0 | 0 |
| Regression077Test | 4 | 0 | 0 | 0 |
| Regression078Test | 5 | 0 | 0 | 0 |
| SavedWebEmailTest | 3 | 0 | 0 | 0 |
| Skills076Test | 17 | 0 | 0 | 0 |
| StabilityTest | 2 | 0 | 0 | 0 |
| TabDownloadsTest | 3 | 0 | 0 | 0 |
| Terminal077Test | 19 | 0 | 0 | 0 |
| UpdateCompatibilityTest | 2 | 0 | 0 | 0 |
| Workflows078Test | 19 (+1) | 0 | 0 | 0 |
| Workflows079Test | 20 (+3) | 0 | 0 | 0 |
| Workspace75Test | 9 | 0 | 0 | 0 |

## Renders (Robolectric, 360 dp, fora da suíte entregue)

`docs/renders_0.8.0/`: 01 Hoje do projeto Aurora · 02 Hoje geral com origens · 03 Hoje vazio · 04 Hoje com fonte 1,5× · 05 resposta "Onde parei?" em Aurora · 06 próximo passo ambíguo no geral com escolha de espaço. Dois ajustes feitos depois dos renders: perguntas em linhas que quebram (o texto cortava em 3 colunas) e fontes do chat sem o tipo repetido ("Fluxo · Fluxo"). O teste de render usa uma cópia do projeto com Robolectric e não faz parte do código entregue.

## Não verificado aqui

- Nada foi medido no Galaxy A14 (tempo de Hoje, memória, temperatura, bateria). Nenhuma métrica física é declarada.
- `switchSpace`, o diálogo de registro ausente, o ciclo `onStart`/`onStop` e o TalkBack dependem do Android real: conferidos por leitura de código e pelos renders, com roteiro no CHECKLIST_A14_0.8.0.md.
- Termux real e `adb forward` no PC continuam em aberto.

## Validação do pacote

`laCreme_0.8.0_COMPLETO.zip` extraído em pasta limpa, com `local.properties` copiado só para a validação: `:app:testDebugUnitTest` → 37 classes · 343 testes · 0 falhas · 0 erros · 3 ignorados; `:app:assembleDebug` → APK gerado. Nenhum arquivo da entrega 0.7.9 ausente; varredura de chaves, tokens e e-mails reais sem ocorrências (o único e-mail encontrado é fictício, de teste).
