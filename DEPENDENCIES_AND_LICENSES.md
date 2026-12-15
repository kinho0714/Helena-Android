# Dependências, origem e licenças

`app/build.gradle.kts`, `settings.gradle.kts` e o Wrapper são a fonte das versões. As bibliotecas Java/Kotlin são resolvidas via Gradle; licenças e NOTICE devem ser conferidos nas versões resolvidas antes de distribuir o aplicativo.

| Componente | Versão | Origem e termos |
|---|---|---|
| Gradle Wrapper | 8.10.2 | [Gradle](https://gradle.org/releases/), Apache 2.0. O JAR do Wrapper está versionado. |
| AGP | 8.8.2 | Google Maven. Plugin e ferramentas de build Android. O SDK segue termos próprios do Android. |
| Kotlin e plugin Compose | 2.0.21 | Artefatos do Kotlin; Apache 2.0. |
| AndroidX Compose, WebKit, Browser, Media3, Activity, Lifecycle | BOM 2024.12.01; 1.12.1; 1.8.0; 1.5.1; 1.10.0; 2.8.7 | Google Maven, Apache 2.0. |
| CommonMark e extensão GFM | 0.24.0 | Maven Central, BSD de duas cláusulas. |
| Gson | 2.11.0 | Maven Central, Apache 2.0. |
| JUnit e org.json | 4.13.2 e 20240303 | Dependências JVM de teste. JUnit 4 usa EPL 1.0. Confira a licença e os avisos no artefato org.json da versão declarada. |
| llama.cpp | Revisão b12088 indicada no script de build | [llama.cpp](https://github.com/ggml-org/llama.cpp). MIT. Aviso preservado em `app/src/main/assets/llama.cpp-LICENSE.txt`. |

Confira a árvore completa das dependências com `./gradlew -PhelenaPreview=true :app:dependencies`. O snapshot recebido não contém licença geral do aplicativo. Os avisos de terceiros permanecem preservados; a licença do projeto deve ser definida pelo titular.

## Motor local ARM64 e recuperação

`app/src/localPreview/jniLibs/arm64-v8a/libhelena_local.so` é o binário original da 0.7.1.10. Está em Git normal, com **4.918.616 bytes** e SHA-256 `e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd`. Uma clonagem comum recupera o binário. ABI arm64-v8a, NDK r27d (13750724), nível Android 26. O script original usa STL estática, CMake ≥ 3.22 e Ninja. O JNI e o `CMakeLists.txt` estão em `app/src/main/cpp`.

Para reconstruir o motor, obtenha a árvore upstream correspondente a b12088, confirme e registre seu SHA completo, configure `LLVM` via NDK usando `ANDROID_NDK_HOME`, defina `LLAMA_CPP_SOURCE` e execute `tools/build-local-runtime.sh`. O snapshot não contém o checkout upstream ou o SHA exato da compilação histórica. Esta base é recuperável pelo binário verificado. A equivalência byte a byte de uma recompilação nativa futura depende do ambiente e da proveniência.

Se o binário crescer, reveja armazenamento antes de adicionar a nova versão. O [GitHub alerta acima de 50 MiB e bloqueia arquivos acima de 100 MiB no Git normal](https://docs.github.com/en/repositories/working-with-files/managing-large-files/about-large-files-on-github). Para um futuro binário que ultrapasse o limite, use Git LFS com quota e `.gitattributes`, ative LFS no checkout do CI e faça a checagem SHA-256 após `git lfs pull`. O binário atual cabe abaixo do primeiro limite e dispensa LFS. Pesos GGUF têm distribuição e termos próprios e são obtidos pelo catálogo do aplicativo.
