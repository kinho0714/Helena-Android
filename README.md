# laCreme Android

laCreme reúne a Helena, abas de serviços de IA, funcionários, projetos, Memória e ferramentas locais de IA em um aplicativo Android. Este repositório contém o projeto Gradle completo da **0.7.1.10**, versão 41 na variante `helenaPreview`. O namespace é `br.com.helena`. O pacote oficial é `br.com.helena.mobile.preview`. O APK de teste é instalado separadamente sob `br.com.helena.mobile.preview.dev`.

## Começar

Abra esta pasta no Android Studio ou use JDK 21, Android SDK 35 e o Gradle Wrapper:

```bash
bash ./gradlew -PhelenaPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

O APK de desenvolvimento sai em `app/build/outputs/apk/debug/app-debug.apk`. O laboratório local requer um aparelho ARM64 e um modelo compatível baixado pelo app.

- [Build e assinatura externa](README_BUILD.md)
- [Arquitetura](ARCHITECTURE.md) e [design](DESIGN.md)
- [Changelog](CHANGELOG.md), [roadmap](ROADMAP.md) e [problemas conhecidos](KNOWN_ISSUES.md)
- [Testes](TEST_REPORT.md) e [roteiro físico](docs/PHYSICAL_TESTS.md)
- [Contribuição e integração Git](CONTRIBUTING.md), [segurança](SECURITY.md), [dependências e licenças](DEPENDENCIES_AND_LICENSES.md)

O GitHub Actions valida arquivos e gera o APK de teste com a assinatura de desenvolvimento do Android.
