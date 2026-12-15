# Compilar a 0.7.1.10

A raiz deste repositório é a raiz Gradle original `HelenaAndroid`, com um módulo `:app`.

| Item | Configuração |
|---|---|
| JDK e bytecode | JDK 21. Java e Kotlin JVM target 17. |
| Gradle / Android Gradle Plugin / Kotlin | 8.10.2 / 8.8.2 / 2.0.21. Plugin Compose 2.0.21. |
| Android SDK | compileSdk 35, targetSdk 35, minSdk 26. Build Tools 35.0.0 para as verificações. |
| Dependências | [DEPENDENCIES_AND_LICENSES.md](DEPENDENCIES_AND_LICENSES.md) e `app/build.gradle.kts`. |
| Motor nativo | ARM64 com NDK r27d (13750724), Android API 26 e biblioteca já incluída. Para recompilar, CMake ≥ 3.22, Ninja e fontes upstream correspondentes. |

Instale o SDK e exporte `JAVA_HOME` e `ANDROID_HOME`. Use Google Maven, Maven Central, Gradle Plugin Portal e o servidor de distribuições do Gradle ou seus equivalentes autorizados. Em terminal Bash:

```bash
sdkmanager "platforms;android-35" "build-tools;35.0.0"
python3 tools/verify-public-tree.py
bash ./gradlew -PhelenaPreview=true --console=plain --no-daemon --no-configuration-cache \
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
node tools/test-tab-downloads.js
"$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging app/build/outputs/apk/debug/app-debug.apk
```

Use `./gradlew.bat` no Windows. A versão de teste sai em `app/build/outputs/apk/debug/app-debug.apk` e instala como `br.com.helena.mobile.preview.dev`. `assembleRelease` não equivale à distribuição atual. A biblioteca nativa preservada em `src/localPreview` é usada pelo alvo preview de debug.

## Assinatura externa

O build oficial roda o mesmo `assembleDebug -PhelenaPreview=true`, em ambiente privado do mantenedor. Injete as variáveis do cofre do ambiente com os campos abaixo:

| Variável | Valor esperado |
|---|---|
| `LACREME_SIGNING_STORE` | Caminho absoluto para o keystore, fora do checkout. |
| `LACREME_SIGNING_STORE_PASSWORD` | Segredo do armazenamento vindo do cofre. |
| `LACREME_SIGNING_ALIAS` | Alias do titular vindo da configuração do cofre. |
| `LACREME_SIGNING_KEY_PASSWORD` | Segredo da chave vindo do cofre. |

O Gradle valida o certificado esperado, usa o pacote oficial e desativa a depuração quando configurado para assinatura definitiva. A suíte pública e o CI partem sem essas variáveis. Para retomar builds instaláveis sobre a versão oficial, preserve ID, certificado e códigos de versão crescentes. O teste opcional de replay aceita `LACREME_REPLAY_REPORT` com um relatório autorizado fora da árvore Git. O replay não roda quando a variável está ausente.
