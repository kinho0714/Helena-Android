# Verificação da laCreme 0.7.5 · 16/12/2026

## Origem e reprodução

Base laCreme_0.7.4_source_completo.zip. APK de referência 0.7.4 oficial com SHA-256 55901097438706dc289ea902afab8545a7bf88ada3538767bcf763bcac952180. O ZIP de entrada não traz .git. Não houve reset, commit ou publicação. Gradle 8.10.2, Zulu JDK 21.0.7, alvo JVM 17, AGP 8.8.2, Kotlin 2.0.21, SDK 35 e build-tools 35.0.0. Runtime nativo ARM64 pré-compilado, sem rebuild do C++.

O ambiente usou um espelho temporário local para dependências de Google Maven e Maven Central e um cache Gradle. A build final usou o binário Gradle 8.10.2 e as opções -I ../init.gradle --offline --no-daemon --max-workers=6 --no-configuration-cache --console=plain --continue. O script de espelho não é necessário com acesso aos repositórios originais. Em uma máquina com acesso normal, configure ANDROID_HOME e JAVA_HOME, entre em HelenaAndroid e execute o equivalente com o Wrapper.

```sh
./gradlew -PhelenaPreview=true :app:clean :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node tools/test-tab-downloads.js
node tools/test-media-turns.js
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
zipalign -c 4 app/build/outputs/apk/debug/app-debug.apk
```

Para o pacote oficial, o processo deve receber LACREME_SIGNING_STORE (caminho absoluto), LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD em ambiente seguro. A configuração da base usa o build type debug com helenaPreview=true, desliga a depuração e exige o certificado conhecido quando a chave externa está presente. Sem o material de assinatura, gera .preview.dev, incompatível com a atualização oficial. Nenhuma senha ou chave foi incorporada ao ZIP. Para repetir testes privados, forneça separadamente LACREME_DOSSIER, LACREME_V2 e LACREME_REPLAY_REPORT como caminhos locais autorizados.

## Resultados

- Primeira rodada de desenvolvimento durante as mudanças teve quatro falhas de Genesis com hashes desatualizados e um UUID inválido na massa de teste. Outra rodada intermediária compilou testes contra classes ainda sem httpStatus. Foi feita uma nova execução limpa após consolidar os arquivos, com fixture UUID e os hashes de distribuição atualizados.
- JUnit encontrou 216 testes em 27 classes, zero falhas, erros ou ignorados. Inclui 9 testes em Workspace75Test. Os arquivos opcionais de teste foram fornecidos somente em tempo de execução.
- A análise local do dossiê v2 verificou a presença de uma proposta citando a linha da versão e a deduplicação do documento. Não equivale a aprovar todas as propostas ou verificar a resposta de um modelo. Casos sintéticos cobriram dois projetos parecidos, nome anterior, referência, projeto inexistente, fonte específica e versão vizinha.
- Simulações JVM de 503 na primeira e quinta partes de oito, cancelamento, 429, retomada por índice, permissões, prontidão, fragmentação de ferramenta, repetição, restauração por serialização de estado e tarefa Web com resultado. Sem chamadas pagas nem teste ao vivo de provedores.
- Node verificou início, bloqueio de toque repetido, bytes e nova tentativa de PNG, ZIP, APK e MP4. Seis simulações de transcrição de mídia passaram. Não medem uma transferência real no Android.
- Sem emulador Android ou aparelho físico. Instalação limpa, atualização real, UI estreita, sobrevivência a encerramento do processo, OTP, sessões, temperatura, aceite do zEric e downloads reais continuam no checklist.

## Build limpa e assinatura

Gradle concluiu com BUILD SUCCESSFUL em 1 min 55 s. A primeira tentativa de iniciar o daemon Kotlin foi repetida e há aviso sobre quadraticBezierTo. Lint executado com zero erros e 11 avisos, sendo seis ApplySharedPref, dois UsableSpace, um DataExtractionRules, um ObsoleteSdkInt e um SetJavaScriptEnabled.

- APK final de 19.395.245 bytes. SHA-256 ac43f3cf4563fd1d53cb88d9b4159bb7e333e322d83a8498659c70a27734e32a.
- Verificação v2 válida em ambos os APKs, certificado SHA-256 e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb.
- Pacote br.com.helena.mobile.preview, 46 → 47, 0.7.4 → 0.7.5. Sem sinalizador application-debuggable. Compatibilidade de atualização por metadados e assinatura, sem confirmação de instalação física.
- zipalign -c 4 e unzip -tq passaram. libhelena_local.so ARM64 idêntica em ambos os APKs, SHA-256 e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd.
