# laCreme 0.7.1.9 — Compilação e verificação

## Resultado

| Verificação | Resultado |
|---|---|
| Variante | assembleDebug com helenaPreview=true, assinado com a chave definitiva e depuração desativada |
| Identidade | br.com.helena.mobile.preview, VersionName 0.7.1.9, VersionCode 40 |
| Assinatura | APK Signature Scheme v2 válido e certificado igual ao APK oficial de referência |
| Alinhamento | zipalign -c -P 16 4 aprovado |
| Marca e serviços | Ícone com fundo, primeiro plano e camada monocromática. TransferWorkService e ComputeWorkService presentes no manifesto. |
| Motor | libhelena_local.so ARM64 idêntico ao do APK oficial de referência |
| Testes JVM | 127 aprovados, zero falhas e zero ignorados. Inclui testes de métricas, compatibilidade v1 e replay do relatório MiniCPM. |
| Android Lint | 0 erros e 9 avisos |
| Simulação JS | PNG, ZIP, APK e MP4 aprovados, com validação dos bytes, proteção contra repetição e nova tentativa. |

**Certificado SHA-256**  
e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb

**APK SHA-256**  
4507c1e62474922ef234ef0a9525935e32cb1f103b5b6ea8a255ddf93a70fa5b

## Compilação

~~~sh
./gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node tools/test-tab-downloads.js
~~~

Na bancada foi usado o Gradle 8.10.2 da mesma distribuição do wrapper, JDK 21, SDK 35 e Build Tools 35.0.0. A variável LACREME_REPLAY_REPORT apontou para o relatório arquivado em referencia/laCreme-laboratorio.json. A primeira tentativa parou antes de compilar o Kotlin porque o Java do ambiente só tinha runtime, sem JAVA_COMPILER. A execução foi refeita com o JDK 21 Azul Zulu completo, mantendo as versões do projeto. O conjunto final de tarefas concluiu em 1m 49s. O SDK emitiu avisos ao consultar o catálogo remoto, com as plataformas locais disponíveis. O compilador sinalizou a depreciação de quadraticBezierTo no desenho do grafo.

## Integração

- Leitura de relatórios v1 no laboratório. O campo histórico correct continua representando o resultado operacional, e o campo error informa a falha quando executionFailed ainda não existia. Os campos atuais continuam tendo prioridade. O caso legado foi adicionado à regressão JVM.
- Central de Atividades e Escritório. Imports do Compose religam remember, getValue e animateFloat aos componentes e às animações entregues no ZIP.
- Chat da Helena. A referência antiga DelegationChatCard aponta agora para o cartão redesenhado DelegationTaskCard. No chat, o cartão exibe os resultados e alertas de etapa que já estavam disponíveis na versão oficial anterior.

Arquivos de app alterados em relação ao ZIP do Claude:

- app/src/main/java/br/com/helena/ActivityCenter.kt
- app/src/main/java/br/com/helena/HelenaChatScreen.kt
- app/src/main/java/br/com/helena/LocalLabMetrics.kt
- app/src/main/java/br/com/helena/OfficePanel.kt
- app/src/test/java/br/com/helena/LocalLabMetricsTest.kt

A reformulação visual do ZIP consolidado foi a base da compilação. Verificações de continuidade feitas contra a 0.7.1.3 oficial:

~~~
Workspace.kt igual à base 0.7.1.3
AccountBrowser.kt igual à base 0.7.1.3
BrowserNavigation.kt igual à base 0.7.1.3
ConnectionVault.kt igual à base 0.7.1.3
Office.kt igual à base 0.7.1.3
OfficeRuntime.kt igual à base 0.7.1.3
ProjectStore.kt igual à base 0.7.1.3
BrainGraph.kt igual à base 0.7.1.3
BrainStore.kt igual à base 0.7.1.3
BrainPersistence.kt igual à base 0.7.1.3
BrainArchive.kt igual à base 0.7.1.3
BackgroundTasks.kt igual à base 0.7.1.3
HelenaOrchestrator.kt igual à base 0.7.1.3
DelegationStore.kt igual à base 0.7.1.3
LocalModels.kt igual à base 0.7.1.3
LabExecution.kt igual à base 0.7.1.3
TabDownloads.kt igual à base 0.7.1.3
PortableBackup.kt igual à base 0.7.1.3
HelenaAndroid/app/src/main/AndroidManifest.xml igual à base
HelenaAndroid/app/src/main/res/drawable/lacreme_mark.xml igual à base
HelenaAndroid/app/src/main/res/drawable/lacreme_launcher_foreground.xml igual à base
HelenaAndroid/app/src/main/res/drawable/lacreme_launcher_monochrome.xml igual à base
HelenaAndroid/app/src/main/res/mipmap-anydpi-v26/ic_lacreme.xml igual à base
~~~

A instalação por cima e o comportamento visual e funcional no Galaxy A14 aguardam os testes físicos do checklist. O resultado automatizado não cobre o dispositivo, contas reais ou chamadas externas.
