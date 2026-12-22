# Verificação da laCreme 0.7.1.12 · Helena Genesis

## Atualização Android

O apksigner dos Build Tools 35.0.0 verificou a assinatura v2 de ambos os APKs. O aapt2 confirmou br.com.helena.mobile.preview nas versões 0.7.1.11 (42) e 0.7.1.12 (43). O Android deve oferecer atualização sobre a instalação oficial. Não foi feita instalação física.

- SHA-256 do certificado em ambos os arquivos — e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb
- APK 0.7.1.12 — 8870b88c2abf392a2728f2c900d43c8d5ab40b59c8d8c86e41ca99f38408bfac
- APK anterior — 20c7b13cb2b93a487873b342ed637254e2f72a2bf5c7f56d209247a76cfb247d
- Fonte anterior — 5bb4f0fca141f330d08c80d7a0a834a2d6294760a5d120cee08b4db62ab2b572
- libhelena_local.so em ambos — e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd

A integridade ZIP dos APKs, o alinhamento de quatro bytes do novo APK e a igualdade byte a byte entre o pacote Genesis original e o asset foram verificados. O código de autenticação, navegação Web, perfis, armazenamento de credenciais e downloads foi mantido. O novo armazenamento de revisões é separado. Não foi executada migração destrutiva.

## Compilação reproduzível

JDK 21.0.7, Gradle 8.10.2, AGP 8.8.2, Kotlin 2.0.21, SDK 35, mínimo 26. Usei a distribuição Gradle local com dependências previamente resolvidas por espelhos Maven e a variante debug da linha oficial helenaPreview. A chave permanente foi fornecida externamente ao Gradle. A configuração oficial desabilita a depuração. O Wrapper equivalente é executado na raiz do projeto.

```sh
./gradlew -PhelenaPreview=true --offline --no-daemon --no-configuration-cache --console=plain --continue :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node tools/test-tab-downloads.js
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

Em máquina limpa, remova --offline para resolver as dependências. A assinatura oficial exige LACREME_SIGNING_STORE, LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD em ambiente privado autorizado. Sem a configuração, a variante .preview.dev não atualiza a instalação oficial. O runtime ARM64 pré-compilado acompanha o projeto. Para recompilá-lo, consulte tools/build-local-runtime.sh. Os pesos GGUF e a chave privada não acompanham o ZIP.

## Resultados

- Build final aprovado. 154 testes JVM, zero erros, falhas ou testes ignorados. Os totais incluem os 146 anteriores e oito de Genesis. Lint com zero erros e nove avisos (quatro ApplySharedPref, dois UsableSpace, SetJavaScriptEnabled, DataExtractionRules e ObsoleteSdkInt).
- O primeiro ensaio com os módulos detectou falso positivo da frase educativa sobre OTP. A correção preserva a rejeição do padrão de código, testada com dados sintéticos. O teste de adulteração passou a modificar o módulo sem refazer o manifesto. O teste de subtítulo passou a esperar o nome de projeto sem numeração, conferindo os IDs associados e o limite entre seções.
- O ZIP fornecido foi lido na suíte. Foram testados importação completa e individual, reimportação, revisão aprovada e rascunho, reabertura do arquivo privado, desativação, restauração, exportação, contexto local formatado pela LFM, seleção por tarefa, permissão para contexto remoto, adulteração, classificação, dossiê privado, destino e subprojeto, edição, conflitos, aprovação de lote em memória, reversão e serialização. Os dados privados de regressão LACREME_DOSSIER e LACREME_REPLAY_REPORT foram usados externamente. Sem esses insumos os testes condicionais não equivalem à execução registrada.
- A suíte herdada verifica regras de separação de perfis, preservação da aba em login, restauração, permissões, atividades, conversas e retomada. O script Node simulou PNG, ZIP, APK e MP4 com início, supressão de duplicatas, bytes e nova tentativa. Não é um teste de rede ou armazenamento do Android.
- Sem aparelho ou emulador, chamadas a APIs externas de IA ou execução de pesos. Não foram comprovados o comportamento de modelos, a persistência após instalação real, o OTP do provedor, os controles Compose, a rejeição pela tela, o consumo térmico ou as transferências em segundo plano no A14. Use o checklist físico.

## Resultados JVM por classe

| Classe | Aprovados |
|---|---:|
| BrainReviewTest | 12 |
| BrainTest | 12 |
| BrowserNavigationTest | 10 |
| DelegationTest | 14 |
| FunctionalStabilizationTest | 15 |
| GeminiReviewTest | 5 |
| GenesisTest | 8 |
| HelenaThreadsTest | 2 |
| HybridWorkTest | 11 |
| ImageVideoJobTest | 11 |
| IntelligenceTest | 12 |
| LocalLabMetricsTest | 3 |
| LocalModelsTest | 5 |
| OfficeTest | 13 |
| P0StabilityTest | 7 |
| PortableBackupTest | 5 |
| QuotaReadingTest | 3 |
| SavedWebEmailTest | 3 |
| TabDownloadsTest | 3 |
