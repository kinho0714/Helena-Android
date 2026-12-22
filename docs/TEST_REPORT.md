# laCreme 0.7.2 · Relatório de verificação

15 de dezembro de 2026. Base 0.7.1.12. Build com JDK 21, Gradle 8.10.2, AGP 8.8.2, Kotlin 2.0.21 e SDK 35. O Gradle usa a variante debug com helenaPreview=true, assinatura permanente e depuração desativada. O ambiente recebeu as variáveis de assinatura externas já previstas em app/build.gradle.kts. Nenhum segredo é distribuído no fonte.

## Reprodução

Configurar Android SDK, JDK e assinatura conforme docs/SIGNING.md. Os testes opcionais usam LACREME_DOSSIER e LACREME_REPLAY_REPORT com arquivos privados externos. A primeira resolução de dependências falhou. Após completar o cache com o repositório Maven, a rodada final usou Gradle offline. O proxy e o init script temporários deste ambiente não são necessários em uma máquina com Google Maven e Maven Central acessíveis.

```sh
./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
node tools/test-tab-downloads.js
node tools/test-media-turns.js
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

## Evidências

Abaixo, a sequência inclui o APK anterior, o APK novo, o hash do runtime após cada APK e os resultados dos testes. O ZIP interno de Genesis e a biblioteca ARM64 são idênticos byte a byte entre os dois APKs. O alinhamento de quatro bytes do novo APK foi verificado.

```
Verified using v2 scheme (APK Signature Scheme v2): true
Signer #1 certificate SHA-256 digest: e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb
package: name='br.com.helena.mobile.preview' versionCode='43' versionName='0.7.1.12' platformBuildVersionName='15' platformBuildVersionCode='35' compileSdkVersion='35' compileSdkVersionCodename='15'
No errors detected in compressed data of input/laCreme_0.7.1.12.apk.
e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd  -
Verified using v2 scheme (APK Signature Scheme v2): true
Signer #1 certificate SHA-256 digest: e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb
package: name='br.com.helena.mobile.preview' versionCode='44' versionName='0.7.2' platformBuildVersionName='15' platformBuildVersionCode='35' compileSdkVersion='35' compileSdkVersionCodename='15'
No errors detected in compressed data of out/laCreme_0.7.2.apk.
e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd  -
eaa16afff290aced7554c63f294a077b53f0efb8d69ebc4a1c4dbb479b43bb76  out/laCreme_0.7.2.apk
sprite.png start, duplicate suppression, bytes, and retry verified
projeto.zip start, duplicate suppression, bytes, and retry verified
build.apk start, duplicate suppression, bytes, and retry verified
anuncio.mp4 start, duplicate suppression, bytes, and retry verified
6 simulated transcript checks passed
{'tests': 167, 'skipped': 0, 'errors': 0, 'failures': 0}
Dossier categories={KNOWLEDGE=17, EMPLOYEE=1, TASK=14, GOAL=5, STATE=8, RESULT=2, CONCEPT=4, REFERENCE=1, PROJECT=2}
Dossier sections=9, unique=42
Dossier approval count=42
Counter({'ApplySharedPref': 4, 'UsableSpace': 2, 'SetJavaScriptEnabled': 1, 'DataExtractionRules': 1, 'ObsoleteSdkInt': 1, 'AutoboxingStateCreation': 1})
```

O teste com o dossiê leu os bytes originais e conferiu citações, sem importar para dados reais. Os dois percursos (extração básica e guiada) contam propostas separadamente. Diversidade de categorias não mede precisão sem revisão humana. A aprovação no teste ocorreu em um grafo descartável. O replay de relatório anterior não executa inferência. Os testes Node usam páginas e respostas simuladas.

Passaram os 167 testes JVM, incluindo 13 novos. Lint com 0 erros, 9 avisos e uma observação informativa de desempenho. Os avisos de lint abrangem preferências, configuração de WebView, manifesto, recurso e espaço disponível. A compilação também sinalizou a API gráfica quadraticBezierTo obsoleta. Não foi feita troca arbitrária de armazenamento síncrono, política de backup ou runtime para silenciar avisos.

## Limites

Não houve dispositivo Android, teste de instalação real, chamada de API, execução ARM64, geração remota nem benchmark físico. O relatório disponível do MiniCPM não identifica a causa do timeout da LFM3. São necessários os diagnósticos do aparelho durante a falha. O teste de atualização, a preservação efetiva das sessões, o teclado, as notificações e os fluxos entre provedores ficaram para o checklist físico.
