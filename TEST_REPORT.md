# Relatório de verificação

## Resultado da build oficial de referência

Na 0.7.1.10, o build original executou `assembleDebug`, `testDebugUnitTest` e `lintDebug` com `-PhelenaPreview=true`. Foram 131 testes JVM aprovados (incluindo o replay privado), 0 falhas, 0 ignorados, e 0 erros/9 avisos no lint. O APK oficial tinha pacote `br.com.helena.mobile.preview`, versão 0.7.1.10, VersionCode 41 e certificação definitiva validada na entrega original.

## Validação deste snapshot público

- Manifesto, recursos LC, Gradle Wrapper, fontes, testes e JNI ARM64 presentes. O código principal e os arquivos de build do app permanecem idênticos à base.
- Teste JavaScript repetido para PNG, ZIP, APK e MP4. Início, deduplicação, bytes e repetição aprovados na simulação.
- Árvore de publicação auditada. O relato privado de replay ficou fora do pacote. O teste opcional desse replay usa `Assume.assumeNotNull` e será ignorado sem uma entrada autorizada. Fixtures mantidas com nomes de exemplo.
- Os workflows foram preparados para checagem do índice, build, testes e lint em runner. O build Gradle e o GitHub Actions deste snapshot público não foram executados nesta entrega. O ambiente de empacotamento não tem Android SDK.
- Não houve novo teste no Galaxy A14. Veja [KNOWN_ISSUES.md](KNOWN_ISSUES.md) e [roteiro físico](docs/PHYSICAL_TESTS.md) antes de considerar a estabilização concluída.
