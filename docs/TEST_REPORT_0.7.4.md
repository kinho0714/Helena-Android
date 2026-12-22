# Relatório de testes · laCreme 0.7.4

Ambiente: contêiner Linux com JDK 17, Android SDK 35 (build-tools 35.0.0), Gradle 8.10.2 e AGP 8.8.2. Sem aparelho e sem emulador (sem KVM).

## Executado aqui

| Etapa | Resultado |
|---|---|
| Base 0.7.3: `assembleDebug` e `testDebugUnitTest` | OK · 180 testes, 0 falhas, 3 ignorados |
| 0.7.4: `./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` | **BUILD SUCCESSFUL** |
| Testes unitários | **207 testes, 0 falhas, 0 erros, 3 ignorados** (os mesmos 3 da base), em 26 classes |
| Lint | 0 erros, 17 avisos (todos já existiam na 0.7.3: `commit()` intencional, versões de dependências, JavaScript no WebView) |
| APK | `br.com.helena.mobile.preview.dev`, versionCode 46, versionName 0.7.4, minSdk 26, targetSdk 35, `libhelena_local.so` arm64 incluída |
| Assinatura do APK | Chave de **depuração** (`CN=Android Debug`, SHA-256 `caabf547…7c7838`). **Não** é a chave definitiva `e59382c3…6773bb`. |

## Testes obrigatórios

| Pedido | Coberto por | Situação |
|---|---|---|
| Funcionários disponíveis | `HelenaToolsTest.identifiesReallyAvailableEmployees`, `naturalStateIntents` | Passa (JVM) |
| Delegar texto e recuperar resultado | `parsesDelegationWithAndWithoutSeparators`, `resolvesEmployeeByNameTabOrProvider`, `delegationCreatesApprovalPlanAndExplainsAssistedWebFlow`, `taskResultIsRecoveredFromOffice` | Passa (JVM). Envio pela aba web: **assistido**, validar no A14 |
| Consultar Cyberfield em linguagem natural | `BrainRelationsTest.naturalQueryFindsEntityAliasesAndRelatedContext`, `memoryQuestionsAreRecognizedWithoutHijackingGeneralChat` | Passa (JVM) |
| Projeto inexistente sem falso positivo | `nonexistentProjectReturnsNothingInsteadOfFalsePositives` ("Projeto Abacaxi Lunar 987654") | Passa (JVM) |
| Criar e aprovar relações | `relationSuggestionsNeedEvidenceAndSkipDuplicates`, `reorganizeStagesWithinQueueCapacityAndApprovalCreatesEdges` | Passa (JVM) |
| Contradição em nova conversa | `contradictionCreatesDivergenceAndPreservesPreviousDecision`, `dateDivergence` (a detecção usa só o grafo aprovado, que é o mesmo em qualquer conversa) | Passa (JVM) |
| LFM3 separado do Gemini | Testes existentes `LocalModelsTest` e `LocalLabMetricsTest` passam. A inferência real **não** foi executada: exige aparelho arm64 | **Pendente no A14** |
| Regressão de login e OTP | Testes existentes (`SavedWebEmailTest`, `BrowserNavigationTest`, `P0StabilityTest`, `HelenaCoreTest`) passam. Nenhum código de login, OTP ou navegador foi alterado | Passa (JVM). Fluxo real no A14 |
| Isolamento de abas e downloads | `TabDownloadsTest`, `BrowserNavigationTest` passam. Código não alterado | Passa (JVM). Real no A14 |
| Preservação na atualização | `UpdateCompatibilityTest` (proposta da 0.7.3 sem `links`; ida e volta com `links`) | Passa (JVM). Instalação por cima: **depende da chave definitiva** |
| Markdown | `ChatMarkdownTest` (tabelas e listas) | Passa |
| Estabilidade | `StabilityTest` (aviso de atividade parada e renovação do wake lock) | Passa |

## Não executado

- Nenhum teste de interface Compose em aparelho, nem instalação. As telas alteradas foram só compiladas.
- Chamadas reais ao Gemini e a outras APIs: o fluxo de ferramenta pelo modelo (segunda chamada) foi compilado e a análise do JSON foi testada, mas a resposta do provedor **não** foi observada.
- LFM3 em hardware.

## Como gerar o APK oficial

```bash
export LACREME_SIGNING_STORE=/caminho/seguro/lacreme.p12
export LACREME_SIGNING_ALIAS=lacreme-release
export LACREME_SIGNING_STORE_PASSWORD=…   # carregue do cofre; não grave em arquivo
export LACREME_SIGNING_KEY_PASSWORD=…
./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

O build confere o certificado `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` e falha se for outro. Com a chave, o pacote é `br.com.helena.mobile.preview`, que instala por cima da 0.7.3.
