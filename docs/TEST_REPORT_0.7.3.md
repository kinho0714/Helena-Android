# Relatório de testes · laCreme 0.7.3

## Resumo

| Verificação | Resultado |
|---|---|
| Compilação Android (Gradle, AGP, SDK 35) | **Não executada.** O ambiente não tem Android SDK e a rede bloqueia `dl.google.com`, `repo1.maven.org`, `services.gradle.org` e `plugins.gradle.org`. |
| APK 0.7.3 | **Não gerado.** Sem compilação Android e sem a keystore definitiva, que fica sob sua custódia. |
| Assinatura | **Não executada.** O APK 0.7.2 de referência foi conferido: certificado `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`, SHA-256 do APK `eaa16afff290aced7554c63f294a077b53f0efb8d69ebc4a1c4dbb479b43bb76`. |
| Testes JVM (harness local) | 167 executados: 148 aprovados e 19 não executáveis neste ambiente, por dependerem do CommonMark. **Nenhuma falha de lógica.** |
| Compilação Kotlin da lógica | 71 arquivos de produção e 19 de teste compilaram com o compilador Kotlin 2.0.21, incluindo `HelenaChat.kt` com as mudanças da 0.7.3. |
| Interface Compose | **Não compilada.** `LaCremeShell.kt`, `LaCremeHubs.kt`, `HelenaChatScreen.kt`, `MainActivity.kt` e `LaCremeTheme.kt` passaram por revisão manual e checagem de balanceamento. A compilação real fica para a sua bancada. |
| Lint Android | Não executado. |
| Aparelho (Galaxy A14) | Não testado. Veja `CHECKLIST_A14_0.7.3.md`. |

## Como os testes JVM foram executados

O projeto declara `testImplementation("org.json:json:20240303")` e roda testes JVM pelo Gradle. Sem acesso ao Maven, foi montado um harness em `tools/jvm-harness`:

- **Compilador:** `kotlin-compiler-embeddable-2.0.21`, a mesma versão do plugin do projeto, vinda do Gradle instalado.
- **Bibliotecas:** JUnit 4.13.2, Hamcrest 1.3, kotlinx-coroutines 1.6.4 (o projeto usa uma versão mais nova) e Gson 2.13.1 (o projeto usa 2.11.0, e ambas têm `Strictness`).
- **`org.json`:** implementação própria e compatível com a API da JSON-java 20240303, usada **somente nos testes**. O APK usa o `org.json` do Android, como antes.
- **Stubs de compilação:** Android, `androidx.lifecycle`, WebView e CommonMark. Métodos sem implementação lançam exceção, como o `android.jar` de testes. Os únicos com comportamento real são o `mutableStateOf` simplificado, o `SystemClock` e o `Base64`.
- **Arquivos fora do harness:** `AccountBrowser`, `DelegationRuntime`, `OfficeRuntime`, `QuotaBook`, as telas Compose e o `HelenaOrchestrator`, que no harness é só um tipo substituto.

### Resultado por classe

| Classe | Situação |
|---|---|
| `BrainTest`, `BrainReviewTest`, `FunctionalStabilizationTest`, `HybridWorkTest`, `GenesisTest`, `HelenaCoreTest` | Aprovados, exceto os 19 casos que chamam o parser CommonMark e falham no stub com "Stub! CommonMark indisponível". Não houve falha de asserção. |
| `GeminiReviewTest`, `HelenaThreadsTest`, `ImageVideoJobTest`, `IntelligenceTest`, `LocalLabMetricsTest`, `LocalModelsTest`, `OfficeTest`, `P0StabilityTest`, `PortableBackupTest`, `SavedWebEmailTest`, `TabDownloadsTest`, `DelegationTest` | Aprovados integralmente. |
| `HelenaResilienceTest` (novo, 13 casos) | Aprovado integralmente. |
| `BrowserNavigationTest`, `QuotaReadingTest` | Não compilados no harness, porque dependem de `AccountBrowser` e `QuotaBook`. |

A linha de base da 0.7.2 no mesmo harness, só com a separação de arquivos aplicada, teve 154 testes executados, 135 aprovados e os mesmos 19 do CommonMark, sem falha real.

### Casos novos (`HelenaResilienceTest`)

- Alternativas ignoram o motor que falhou e falhas não trocáveis (autenticação, cobrança, configuração).
- A troca automática exige autorização ("Trocar automaticamente…") e só ocorre em limite, indisponibilidade, modelo recusado ou limite diário. Rede e tempo esgotado ficam com o usuário.
- A recuperação de memória ignora palavras vazias e substrings, aceita flexões, considera o corpo, prioriza o projeto ativo e exclui documentos, seções brutas, credenciais e corpos vazios.
- O bloco de referências traz natureza e origem dentro do limite de caracteres.
- O orçamento local encolhe no modo econômico e com aquecimento, e o corte preserva pares substitutos.
- As threads caem para 2 no nível térmico 2.
- `T` com texto vira resposta parcial só no chat. Laboratório e planos mantêm o erro.
- As mensagens de interrupção diferenciam cancelamento, tempo durante a resposta e tempo antes da resposta.
- Registros "em execução" sem job são detectados.
- O motivo de bloqueio do benchmark nomeia a atividade.
- O laboratório classifica a mensagem atual do motor como "Tempo esgotado".

## Compilação na sua bancada

```sh
cd HelenaAndroid
export LACREME_SIGNING_STORE=/caminho/seguro/lacreme.p12
export LACREME_SIGNING_ALIAS=lacreme-release
export LACREME_SIGNING_STORE_PASSWORD=…   # carregue do cofre; não grave em arquivo
export LACREME_SIGNING_KEY_PASSWORD=…
./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
aapt dump badging app/build/outputs/apk/debug/app-debug.apk | grep -E "package|versionCode"
```

O esperado é o pacote `br.com.helena.mobile.preview`, `versionCode='45'`, `versionName='0.7.3'` e o certificado `e59382c3…73bb`. O próprio Gradle recusa a compilação se o certificado não corresponder. Se a compilação da interface acusar erros, os pontos mais prováveis estão em `LaCremeShell.kt` e `LaCremeHubs.kt` (ícones do pacote estendido e assinaturas de `AnimatedVisibility`).

Para repetir o harness, rode `tools/jvm-harness/run_jvm_tests.sh` (instruções no README da pasta).
