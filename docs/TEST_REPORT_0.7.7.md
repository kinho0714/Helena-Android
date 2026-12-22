# Relatório de testes · 0.7.7

17/12/2026 · ambiente de nuvem Linux, OpenJDK 21, Node 22, Android SDK 35 (build-tools 35.0.0). Sem aparelho físico e sem emulador (não há `/dev/kvm`). Nenhum provedor real foi chamado e nenhum crédito foi gasto: 503, 429, pausa térmica, aba do zEric e retorno manual são simulados nos testes.

## Comandos

Todos com o wrapper do projeto (Gradle 8.10.2), em `HelenaAndroid/`:

```bash
./gradlew -I <fora-do-projeto>/mirror.gradle -PhelenaPreview=true --no-configuration-cache --continue :app:clean :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

```bash
node tools/test-tab-downloads.js
```

```bash
node tools/test-media-turns.js
```

**Bloqueio de rede contornado:** o Maven Central respondeu 429 pelo proxy deste ambiente. Um init script **fora do projeto** troca `repo.maven.apache.org` e `plugins.gradle.org` pelo espelho público do Google (`maven-central.storage-download.googleapis.com/maven2`). Os artefatos e versões são os mesmos. Nenhum arquivo do projeto foi alterado para isso, e o script não vai no ZIP. No ambiente de assinatura, o comando normal funciona sem `-I`.

`local.properties` (caminho do SDK) foi criado só neste ambiente e não vai no ZIP.

## Resultados

| Verificação | Base 0.7.6 (antes das mudanças) | 0.7.7 final |
|---|---|---|
| Testes unitários | 29 classes · 243 testes · 0 falhas · 3 ignorados | **31 classes · 266 testes · 0 falhas · 0 erros · 3 ignorados** |
| Compilação `assembleDebug` | OK | OK |
| Avisos do compilador Kotlin | 1 (`BrainScreen.kt:917`, `quadraticBezierTo` obsoleto) | o mesmo 1. **Nenhum aviso novo** |
| Lint (`lintDebug`) | 0 erros · 18 avisos · 1 informativo | **idêntico**: GradleDependency 7, ApplySharedPref 6, UsableSpace 2, SetJavaScriptEnabled 1, DataExtractionRules 1, ObsoleteSdkInt 1, AutoboxingStateCreation 1 (info). **Nenhum problema novo** |
| Node `test-tab-downloads.js` | — | PNG, ZIP, APK e MP4: início, supressão de duplicata, bytes e nova tentativa verificados |
| Node `test-media-turns.js` | — | 6 verificações simuladas passaram |

Os 3 ignorados são os mesmos da base e dependem de arquivos privados opcionais: `FunctionalStabilizationTest.realDossierWhenSupplied`, `GenesisTest.privateDossierWhenProvided`, `HybridWorkTest.deviceOutputReplayWhenSupplied`.

Testes novos: `Terminal077Test` (19) e `Regression077Test` (4). Todas as classes anteriores continuam passando sem alteração, inclusive `Regression074Test` (10), `Skills076Test` (17), `Workspace75Test` (9) e `PortableBackupTest` (5).

### Terminal077Test

| Teste | O que prova |
|---|---|
| `grammarAcceptsQuotesFieldsAndAliases` | Aspas retas e curvas, `campo="valor"`, aliases, sugestão por distância de edição |
| `invalidInputIsRefusedWithAUsefulMessage` | Encadeamento, caminhos, credenciais, aspas, IDs e argumentos inválidos, com mensagem útil |
| `errorsNeverPrepareCreateTasksOrCallProviders` | Nenhum erro gera prévia, tarefa ou chamada |
| `nothingIsReadBeforeAuthorizationAndRevocationBlocksAgain` | Nada é lido antes da autorização. Negar e revogar bloqueiam |
| `auroraAndAuroraIINeverSeeEachOther` | Nebulosa × Canela, `status`/`cancelar`/abertura cruzados recusados, troca de espaço não herda nada |
| `sameSkillInBothSpacesKeepsResultsApart` | Mesma skill nos dois projetos, resultados separados |
| `switchingDuringConfirmationDiscardsAndLateResultsStayAtOrigin` | Troca durante a prévia descarta. Retorno tardio aparece só na origem |
| `doubleTapAndSimultaneousEnterDoNotDuplicate` | Toque duplo e Enter repetido: uma execução |
| `cancelAsksForConfirmationAndNeverUndoesAManualSend` | Cancelamento com confirmação e aviso de envio manual |
| `processRecreationSignalsInterruptionAndNeverResends` | Processo recriado: estado real ou interrompida, sem reenvio |
| `zEricBriefingFromTerminalKeepsAssistedFlowAndRecordsOneOfOne` | Fluxo assistido do zEric e registro 1/1 |
| `officeReturnGoesToTheOriginConversation` | Duas conversas no mesmo projeto: retorno na conversa de origem |
| `confirmationRechecksProjectAuthorizationAndStalePreview` | Revalidação na confirmação: projeto, ativação, versão, prévia desatualizada, consentimento |
| `providerAndThermalPausesAreNamedWithTheWait` | Pausa térmica, 503 e 429 com tipo e horário, sem troca de provedor |
| `historyIsPerProjectWithoutCredentialsAndSeparateFromClear` | Histórico por projeto, sem credenciais, `limpar` ≠ apagar, arquivo corrompido tolerado |
| `longOutputIsClippedAndScreenStaysBounded` | Limites de saída e de linhas |
| `pendingSkillKeepsRegisteredAndSuggestionsApartFromTerminal` | Sugestões só preenchem |
| `projectRemovedBlocksReadsAndExecution` | Projeto removido bloqueia tudo |
| `terminalSourcesNeverReachShellProcessesOrWebView` | Fontes do Terminal sem shell, processos ou WebView |

### Regression077Test

`importedSkillTwiceThenWiderUpgradeNeedsReviewEverywhere`, `bashDeclaredBySkillIsOnlyAWarning`, `terminalRunsPersistAndOldRecordsStillLoad` (registros da 0.7.6 sem `fingerprint` continuam carregando), `executorsMatchBetweenSkillsDialogAndTerminal`.

## APK de teste (não é o artefato oficial)

| Campo | Valor |
|---|---|
| Arquivo | `app/build/outputs/apk/debug/app-debug.apk` (não incluído no ZIP) |
| Tamanho | 26.003.952 bytes |
| SHA-256 | `fefe5d76e77a060738444ba6ba446bc2e057b244e1d14cd0898d2aa16ce1ea4b` |
| Pacote | `br.com.helena.mobile.preview.dev` · versionCode 49 · versionName 0.7.7 · min 26 · target 35 |
| zipalign -c 4 | OK |
| Certificado | Android Debug, SHA-256 `8a4eef65…2350c1`. **Não** é o oficial (`e59382c3…6773bb`) |
| `libhelena_local.so` (arm64) | SHA-256 `e1f2a720…23b7bd`, idêntico à base |

A keystore oficial não estava disponível (`LACREME_SIGNING_*` ausentes). A configuração de assinatura do `build.gradle.kts` não foi alterada. O APK oficial `br.com.helena.mobile.preview` deve ser gerado e assinado no outro ambiente.

## Telas (Robolectric, JVM)

`docs/renders_0.7.7/` traz 7 capturas geradas por Robolectric 4.14 + Compose UI Test num projeto de rascunho, fora da entrega, com dados fictícios: primeiro acesso, leitura, prévia do zEric, resultado e cancelamento, fonte 130%, sem projeto, negado e erros. Elas serviram para encontrar e corrigir texto escuro sobre fundo escuro, Markdown cru no resultado e o exemplo `memoria ""` vazio. **Não substituem o teste no aparelho.**

## Automatizado × físico

| Coberto por teste automatizado | Exige o Galaxy A14 |
|---|---|
| Gramática, erros, escopo, autorização, isolamento, revalidação, duplicação, interrupção, histórico, limites, retorno na origem, backup | Instalação por cima da 0.7.6 oficial, assinatura, preservação de dados |
| Pausas 503/429/térmica simuladas | Teclado aberto, gestos e 3 botões, TalkBack, fonte grande |
| Fluxo do zEric simulado | Troca de app real, aba vinculada, envio e colagem manuais |
| Recriação do processo simulada (arquivos) | Encerrar pelos recentes, modo avião, legibilidade no sol |

Não declaramos aprovação física. O aceite da 0.7.7 depende do roteiro `CHECKLIST_A14_0.7.7.md`.
