# Verificação da laCreme 0.7.6 · 17/12/2026

## Origem e ambiente

Base `laCreme_0.7.5_source_completo.zip` (0.7.5, versionCode 47), sem `.git`. Não houve reset, commit no projeto, push ou publicação. Gradle 8.10.2 (Wrapper), JDK 21 (alvo JVM 17), AGP 8.8.2, Kotlin 2.0.21, SDK 35 e build-tools 35.0.0 instalados em `/opt/android-sdk`. O runtime nativo ARM64 é o pré-compilado da base, sem rebuild do C++.

O Maven Central respondia HTTP 429 pelo proxy deste ambiente. Um init script **fora do projeto** redirecionou o Central para o espelho público do Google (`maven-central.storage-download.googleapis.com/maven2`). Ele não acompanha o ZIP e é dispensável com acesso normal. Comandos:

```sh
./gradlew -I <init-do-espelho> -PhelenaPreview=true --no-configuration-cache :app:testDebugUnitTest                      # base 0.7.5
./gradlew -I <init-do-espelho> -PhelenaPreview=true --no-configuration-cache --continue \
  :app:clean :app:testDebugUnitTest :app:assembleDebug :app:lintDebug                                                  # final 0.7.6
node tools/test-tab-downloads.js
node tools/test-media-turns.js
zipalign -c 4 app/build/outputs/apk/debug/app-debug.apk
apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
```

Em uma máquina normal, use os mesmos alvos sem `-I`.

## Resultados

| Etapa | Resultado |
|---|---|
| Suíte da base 0.7.5, antes das mudanças | BUILD SUCCESSFUL · 27 classes, 216 testes, 0 falhas, 3 ignorados (`realDossierWhenSupplied`, `privateDossierWhenProvided`, `deviceOutputReplayWhenSupplied`: exigem LACREME_DOSSIER, LACREME_V2 e LACREME_REPLAY_REPORT, não fornecidos) |
| Rodada intermediária com os testes novos | 3 falhas nas expectativas dos próprios testes: o timestamp renovado por `mergeReview`, `maxLength` fora do formato e o ZIP do backup comprimido. Testes corrigidos, sem mudança de comportamento. |
| Build limpa final | BUILD SUCCESSFUL em 2 min 6 s · **29 classes, 243 testes, 0 falhas, 0 erros, 3 ignorados** (os mesmos opcionais) |
| Testes novos | `Skills076Test` (17) e `Regression074Test` (10) |
| Lint | **0 erros**. 18 avisos e 1 informação: GradleDependency 7 (versões mais novas disponíveis, que a rodada offline da 0.7.5 não via), ApplySharedPref 6, UsableSpace 2, SetJavaScriptEnabled 1, DataExtractionRules 1, ObsoleteSdkInt 1, AutoboxingStateCreation 1 (info). Nenhum aviso nos arquivos novos de Skills. |
| Node | `test-tab-downloads.js`: PNG, ZIP, APK e MP4 com início, bloqueio de toque duplo, bytes e nova tentativa · `test-media-turns.js`: 6 simulações aprovadas |

Todos os provedores dos testes são simulados (`ToolWorld`, `ApiFailure`, tarefas montadas em memória). Nenhuma API real foi chamada e nenhum crédito foi consumido.

## APK gerado · somente teste

A keystore oficial (`LACREME_SIGNING_*`) **não** estava disponível. O build gerou a variante de desenvolvimento, que **não atualiza** a instalação oficial.

- `app-debug.apk` · 25.856.496 bytes · SHA-256 `c38bc010ce57ec084b3fde3b2e210ad451fe39e811f7c167f1ea9eb224ee8692`
- Pacote `br.com.helena.mobile.preview.dev`, versionCode 48, versionName 0.7.6, minSdk 26, targetSdk 35.
- Certificado **Android Debug**, SHA-256 `c14e9dc15468828229e19692eb42acf5047da12e91778e9d8be0670491a4a7f1`. O oficial esperado é `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`.
- `zipalign -c 4` e `apksigner verify` passaram. `libhelena_local.so` ARM64 idêntica à da 0.7.5: SHA-256 `e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd`.
- O APK não foi incluído no ZIP de fontes.

Para o pacote oficial, compile com `-PhelenaPreview=true` e as variáveis `LACREME_SIGNING_STORE`, `LACREME_SIGNING_ALIAS`, `LACREME_SIGNING_STORE_PASSWORD` e `LACREME_SIGNING_KEY_PASSWORD` em ambiente seguro. A configuração da base confere o certificado conhecido. O resultado será `br.com.helena.mobile.preview` 47 → 48, atualização sem desinstalar.

## Evidência automatizada × teste físico

Automatizado: formato e validação de SKILL.md, planos de importação, permissões, escopo por projeto (Aurora/Nebulosa × Aurora II/Canela), consentimento, toque duplo, cancelamento, nova tentativa, recriação do processo via armazenamento em arquivo, retorno do zEric 1/1, backup v4 e retrocompatibilidade, e os itens 074-01 a 074-06.

Sem emulador ou aparelho. Ficam para o A14 ([roteiro](CHECKLIST_A14_0.7.6.md)): instalação por atualização, UI em tela estreita e com teclado, seletor de arquivos do Android, morte real do processo, envio manual na aba do zEric, temperatura, 503 e 429 reais e restauração de um backup 0.7.5 verdadeiro.
