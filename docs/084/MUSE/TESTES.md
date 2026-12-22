# TESTES — Muse 0.8.4

Cota semanal gratuita: **2% antes** (19/12/2026 21:15:42 -03) e **3% depois**
(19/12/2026 21:24:54 -03), marcador inteiro exibido pelo Muse.

## Ambiente

Este ambiente não tinha JDK, Android SDK nem Kotlin pré-instalados. Foram
baixados Temurin JRE 21.0.13.1 e Kotlin compiler 2.0.21 apenas para
verificação local. Não há SDK 35, portanto o comando completo do contrato
não pôde ser executado aqui:

```bash
bash gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
# sem JAVA_HOME: "JAVA_HOME is not set and no 'java' command could be found"
# com JAVA_HOME do JRE baixado: download do Gradle interrompido (broken pipe)
# e, de qualquer forma, sem Android SDK 35 neste ambiente
```

Nenhum resultado antigo foi usado como teste novo. Nenhum APK foi gerado ou
distribuído. Nada foi validado fisicamente em aparelho.

## Testes novos executados (Kotlin real, fora do Gradle)

Compilação com kotlinc 2.0.21 de `Workspace.kt`, `BrowserNavigation.kt` e
`InternalTabs084Test.kt`, com stubs mínimos de Android (Context/Uri) e de
tipos de outras frentes apenas para o harness local (stubs não fazem parte da
entrega), usando org.json e JUnit reais:

```text
JUnit version 4.13.2
..........
Time: 0.068
OK (10 tests)
```

Cobertura dos 10 testes: hosts exatos de Gemini, Copilot, Muse, Grok,
Mistral Le Chat, Qwen Chat e OpenRouter (www/subdomínio recusados);
capacidades nativas somente nos quatro provedores históricos; "Outro site"
autorizando só o host exato da aba; identidade federada externa salvo host
personalizado escolhido; matriz de URL inválida (http, javascript:, data:,
file:, credenciais, porta alternativa, localhost, .local/.internal, IPs
privados/reservados, IPv6, rótulo único, underscore, hífen nas bordas,
punycode/unicode, barra invertida, espaço); normalização sem fragmento/porta
padrão; persistência/migração preservando IDs e perfil de aba personalizada
muse.ai e de aba Gemini existente; aba personalizada legada insegura
preservada sem autorização interna; perfis separados entre duas contas;
ausência de perfis bloqueando navegação interna de todas as abas.

## Verificação sintática dos demais arquivos alterados

`AccountBrowser.kt`, `MainActivity.kt` e `OfficeRuntime.kt` foram passados ao
kotlinc sem o classpath Android/Compose: como esperado, milhares de erros de
referência não resolvida, e nenhum erro de sintaxe. Isso não substitui a
compilação Gradle, que continua pendente no ambiente de integração.

## Limitações

- Suíte completa do projeto, assembleDebug e lintDebug: não executados aqui
  por falta de Android SDK 35 (e download do Gradle interrompido).
- Login, retorno, download e upload de cada serviço: não validados
  fisicamente; ver PENDENCIAS.md por serviço.
- Isolamento real de cookies/perfis e comportamento do WebView no A14:
  dependem de teste em aparelho; aqui só a lógica de origem/perfil foi testada.
