# Harness JVM da laCreme

Usado na 0.7.3 para executar a regressão JVM sem Android SDK nem acesso ao Maven. **Não substitui** `./gradlew :app:testDebugUnitTest`, que continua sendo a verificação oficial.

- `stubs/`: stubs de compilação de Android, `androidx.lifecycle`, WebView e CommonMark. Métodos sem implementação lançam exceção. Testes que chamam o parser CommonMark aparecem como falha "Stub! CommonMark indisponível".
- `orgjson/`: implementação de `org.json` compatível com a API da JSON-java 20240303, só para testes.
- `extra_main.txt`: arquivos com Android compilados contra os stubs.
- `tests_runnable.txt`: classes que compilam no harness. Ficam de fora `BrowserNavigationTest` e `QuotaReadingTest`.

```sh
cd HelenaAndroid/tools/jvm-harness
EXCLUDE="DelegationRuntime OfficeRuntime" ./run_jvm_tests.sh ../.. /tmp/lacreme-jvm $(cat tests_runnable.txt)
```

Requisitos: JDK 17 ou superior e os jars indicados em `HARNESS_GRADLE_LIB` e `HARNESS_GSON`. O resumo final separa as falhas em CommonMark, Android e REAL. Só REAL indica defeito de lógica.
