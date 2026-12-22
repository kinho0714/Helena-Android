# Validação da integração 0.8.5

Ambiente Linux, JDK 21, Gradle 8.10.2 (distribuição correspondente ao wrapper), Android SDK 35, Build Tools 35.0.0, Node 24.24.0. Dependências via cache e espelho temporário local. Comandos equivalentes na raiz do projeto:

```sh
bash gradlew -PhelenaPreview=true --no-configuration-cache --continue :app:testDebugUnitTest :app:lintDebug
node --test tools/helena-bridge/*.test.js tools/helena-bridge/codex/*.test.js docs/083_C/control.test.js
node tools/test-media-turns.js
node tools/test-tab-downloads.js
node tools/test-mcp-demo.js
NODE_USE_ENV_PROXY=0 node docs/083_C/merged-fixture.js
```

- Testes sem segredos. Primeiro build falhou na visibilidade de três campos de Integration085Test. Após torná-los privados, a regressão de Skills detectou IDs fictícios incompatíveis com requireOfficeId. Troca por UUIDs válidos e verificação da tarefa aberta e das últimas 119 fechadas, sem flexibilizar o leitor. Execução final bem-sucedida. XML de 52 suítes com 475 casos, 472 aprovados, 0 falhas, 0 erros e 3 ignorados por ausência dos dados opcionais privateDossierWhenProvided, realDossierWhenSupplied e deviceOutputReplayWhenSupplied.
- Lint passou com 13 avisos. Seis sobre commit síncrono, um JavaScript em WebView, um allowBackup, um recurso v26, dois espaço de armazenamento e dois acessibilidade no toque. O observador de gesto devolve false para deixar o evento seguir à WebView. Verificar TalkBack, teclado e toque no aparelho.
- Node 42/42, incluindo tarefa 513, R4, retomada e restrição. MCP JSON/SSE e integração B+C com CLI simulado passaram. Seis verificações de transcrição de mídia. A simulação de downloads inicialmente não iniciava por falta de AbortController no contexto VM. Após fornecer AbortController e Blob, passaram PNG, APK, ZIP e MP4 com verificação de bytes, bloqueio de toque duplicado e nova tentativa.
- Integration085Test cobre projeto e perfil, schema ausente, primeiro uso, limite, perfil sem autenticação verificável, restrito ausente, anexo simulado e controle de gesto. A falha de escrita foi induzida substituindo temporariamente o diretório de teste por um arquivo e restaurando o snapshot antigo. O store recriado não recuperou a concessão direta. Codex083Test cobre revogação antes da reserva, revisão, toque repetido e reabertura sem reenvio. Testes usam objetos locais, sem operação paga ou conta de produção.
- Não houve instalação no A14, execução instrumentada, teste real de cobrança, novo pareamento, verificação de renderização ou perda real de processo no Android. Renders de entregas anteriores não comprovam esta versão. Ver ROTEIRO_A14_085.md e PENDENCIAS_085.md.

## Compilação e identidade

Comando equivalente no ambiente confiável após os testes, com LACREME_SIGNING_STORE, LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD externos. Não há chave no pacote. Sem essas variáveis a configuração gera .preview.dev, que não serve de atualização.

```sh
bash gradlew -PhelenaPreview=true --no-configuration-cache :app:assembleDebug
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
zipalign -c 4 app/build/outputs/apk/debug/app-debug.apk
```

BUILD SUCCESSFUL em 2 min 36 s. APK não depurável, br.com.helena.mobile.preview, 57 → 58. Assinatura v2 válida nos dois APKs. SHA-256 do certificado comum e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb. Comparação byte a byte do runtime arm64-v8a e do Genesis com a versão anterior passou. Ponte extraída idêntica ao asset, 16 arquivos conferidos, control.js versao informou 0.8.5. Integridade de ZIP e alinhamento de 4 bytes aprovados. APK SHA-256 c1bbd2e7f5e1853ee0bbfc885f68111b8e3bd8b014c92c8bf316b59d85f1446a.
