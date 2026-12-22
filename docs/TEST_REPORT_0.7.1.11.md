# Relatório de build e testes · laCreme 0.7.1.11

## Verificação dos artefatos

| Propriedade | 0.7.1.10 de referência | 0.7.1.11 final |
|---|---|---|
| ApplicationId | br.com.helena.mobile.preview | br.com.helena.mobile.preview |
| VersionCode | 41 | 42 |
| APK Signature Scheme v2 | válido | válido |
| Certificado | CN=laCreme Android Release | CN=laCreme Android Release |
| libhelena_local.so ARM64 | referência | idêntica byte a byte |

SHA-256 do certificado de ambos os APKs conforme apksigner verify --verbose --print-certs

`e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`

SHA-256 do APK final de 19.089.669 bytes

`20c7b13cb2b93a487873b342ed637254e2f72a2bf5c7f56d209247a76cfb247d`

Conferidos o manifesto compilado com aapt2 dump badging, a validação da assinatura, zipalign -c 4 e a integridade dos ZIPs. O pacote, a versão crescente e a assinatura permitem uma atualização compatível sobre a referência. Não foi feita instalação no A14.

## Ambiente

Zulu OpenJDK 21.0.7, Gradle 8.10.2, AGP 8.8.2, Kotlin 2.0.21, plataforma e Build Tools 35 / 35.0.0. A distribuição histórica usa a variante debug com helenaPreview=true, assinatura externa e isDebuggable=false. Com a chave configurada, o Gradle verifica a impressão digital antes de assinar. Sem ela a compilação local gera o pacote .preview.dev, que não atualiza a instalação oficial. Variáveis LACREME_SIGNING_STORE, LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD são externas ao ZIP.

O SDK não atualizou os índices remotos no primeiro build. O SDK local e o cache preparado via espelhos Maven permitiram a compilação. As bibliotecas nativas foram empacotadas como fornecidas, sem nova remoção de símbolos. O script tools/build-local-runtime.sh requer NDK, CMake, Ninja e fontes externas llama.cpp b12088 somente para recompilar o runtime. O ZIP contém JNI, CMake, .so pré-compilada e o projeto Gradle, sem pesos, dados pessoais ou material de assinatura.

## Execução

O primeiro ciclo de build e lint passou. Após os últimos ajustes o ciclo final usou as dependências já resolvidas. Comando equivalente na raiz do projeto com o Wrapper já disponível

```sh
bash gradlew -PhelenaPreview=true --console=plain --no-daemon --no-configuration-cache --offline :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --continue
node tools/test-tab-downloads.js
```

Em uma máquina limpa, remover --offline para resolver as dependências. Nesta execução foi usado o binário Gradle 8.10.2 com cache externo. O APK sai em app/build/outputs/apk/debug/app-debug.apk. Para reproduzir os dois testes com insumos privados, apontar LACREME_DOSSIER ao Markdown e LACREME_REPLAY_REPORT ao relatório anterior de MiniCPM. Sem esses arquivos os dois testes são ignorados.

- Build final bem-sucedido em 1 min 30 s. 63 tarefas Gradle, 19 executadas e 44 atualizadas.
- JVM com JUnit. 146 testes, 0 falhas, 0 erros, 0 ignorados. As execuções de desenvolvimento não são somadas.
- Lint. 0 erros, 9 avisos. Quatro usos de commit síncrono em preferências, JavaScript na WebView, regras de extração de dados, recurso mipmap v26 e duas consultas de espaço livre. O compilador também indicou quadraticBezierTo obsoleto no grafo.
- Dossiê real lido localmente em grafo isolado. Nove partes de processamento, 40 propostas distintas, 40 aprovações simuladas por decideBrain, serialização e releitura do grafo com igualdade verificada. O original permaneceu separado. Isso não mede a qualidade semântica nem aprova dados do usuário.
- Relatório histórico do MiniCPM reavaliado pelo teste existente. 16 acertos semânticos, 17 JSON válidos e 13 operacionais. Nenhuma inferência nova.
- Simulação Node do script de downloads para PNG, ZIP, APK e MP4. Início, bloqueio de repetição, bytes e nova tentativa passaram nos quatro casos. Não é um teste de rede Android.

## Limites da verificação

A JVM cobre as regras e a persistência serializada. Os testes de conversa exercitam chaves, pesquisa e índice, sem simular todo o armazenamento Android. A pausa após quatro casos foi reproduzida por condições sintéticas e checkpoints, sem medir RAM ou temperatura do Qwen real. O ambiente não dispunha do Galaxy A14 nem de emulador para testar insets, gestos, IME, WebView, OTP, notificações, reinício real, downloads pelo sistema e execução em segundo plano. Sem chamadas reais a Gemini, OpenRouter ou contas Web. Consulte o checklist antes de aprovar a próxima fase.

## Resultado por classe JUnit

| Classe | Testes | Falhas | Erros | Ignorados |
|---|---:|---:|---:|---:|
| BrainReviewTest | 12 | 0 | 0 | 0 |
| BrainTest | 12 | 0 | 0 | 0 |
| BrowserNavigationTest | 10 | 0 | 0 | 0 |
| DelegationTest | 14 | 0 | 0 | 0 |
| FunctionalStabilizationTest | 15 | 0 | 0 | 0 |
| GeminiReviewTest | 5 | 0 | 0 | 0 |
| HelenaThreadsTest | 2 | 0 | 0 | 0 |
| HybridWorkTest | 11 | 0 | 0 | 0 |
| ImageVideoJobTest | 11 | 0 | 0 | 0 |
| IntelligenceTest | 12 | 0 | 0 | 0 |
| LocalLabMetricsTest | 3 | 0 | 0 | 0 |
| LocalModelsTest | 5 | 0 | 0 | 0 |
| OfficeTest | 13 | 0 | 0 | 0 |
| P0StabilityTest | 7 | 0 | 0 | 0 |
| PortableBackupTest | 5 | 0 | 0 | 0 |
| QuotaReadingTest | 3 | 0 | 0 | 0 |
| SavedWebEmailTest | 3 | 0 | 0 | 0 |
| TabDownloadsTest | 3 | 0 | 0 | 0 |
