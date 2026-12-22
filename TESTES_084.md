# Evidências da integração 0.8.4

Ambiente Linux, JDK 21, Gradle 8.10.2, SDK e Build Tools 35, Node v24.24.0. Dependências resolvidas por espelho temporário local. Assinatura externa, sem segredos no fonte.

```sh
./gradlew -PhelenaPreview=true --no-configuration-cache --continue :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node --test tools/helena-bridge/bridge.test.js tools/helena-bridge/codex/adapter.test.js docs/083_C/control.test.js
NODE_USE_ENV_PROXY=0 node docs/083_C/merged-fixture.js
node tools/test-tab-downloads.js
node tools/test-media-turns.js
node tools/test-mcp-demo.js
```

O primeiro comando é o equivalente via wrapper do Gradle instalado. Os XML de 45 suítes registram 430 casos, 427 aprovados, zero erros ou falhas e três omitidos por falta de entradas opcionais (privateDossierWhenProvided, realDossierWhenSupplied e deviceOutputReplayWhenSupplied). Inclui 10 testes de abas internas e 5 de lógica visual.

Regressões novas em BrainRelationsTest (vizinho, relação, fonte, Markdown e corpo de API), Codex083Test (cancelamento único, recibos simulados, revisão posterior em snapshot legado, recuperação de arquivo Unicode maior que 6 MiB, orçamento e preservação de abertas), Mcp079Test (diagnóstico na mesma sessão) e control.test.js (segunda sessão sem acesso ao resultado da primeira). Os testes Node da ponte e adaptador tiveram 32 aprovações. Integração B+C com CLI de teste, demonstração MCP JSON/SSE, seis verificações de transcrição e simulações de download PNG, ZIP, APK e MP4 passaram. Sem chamadas pagas.

## Artefato

apksigner verify --verbose --print-certs nos APKs 55 e 56 confirmou assinatura v2 e certificado SHA-256 e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb. aapt2 dump badging confirmou o mesmo pacote e ausência de application-debuggable. zipalign -c 4 e unzip -t passaram. Runtime ARM64 e Genesis idênticos à 0.8.3. Os 15 arquivos da ponte extraída do APK coincidem byte a byte com tools/helena-bridge.

## Limites

Sem aparelho, emulador ou suíte instrumentada no projeto. Não foram validados instalação real, OAuth, OTP, cookies, renderização, teclado, memória sob pressão, encerramento pelo Android, Codex real ou cancelamento remoto em produção. Não há aprovação para uso normal nesta etapa. A presença de proteção por padrões não comprova ausência de vazamento para formatos desconhecidos. O roteiro físico acompanha a entrega.

## Resultado Gradle

BUILD SUCCESSFUL em 10 min 28 s, 63 tarefas executadas. Lint com zero erros e 11 avisos. A revisão da WebView continua necessária. JavaScript está habilitado para os aplicativos web. Demais avisos listados abaixo por arquivo e categoria.
- HelenaChat.kt 1036 ApplySharedPref
- HelenaChat.kt 1048 ApplySharedPref
- HelenaChat.kt 1056 ApplySharedPref
- HelenaChat.kt 1131 ApplySharedPref
- ProjectStore.kt 163 ApplySharedPref
- Workspace.kt 165 ApplySharedPref
- AccountBrowser.kt 864 SetJavaScriptEnabled
- AndroidManifest.xml 22 DataExtractionRules
- mipmap-anydpi-v26  ObsoleteSdkInt
- LocalModels.kt 99 AutoboxingStateCreation
- LocalModels.kt 209 UsableSpace
- LocalModelsScreen.kt 41 UsableSpace
