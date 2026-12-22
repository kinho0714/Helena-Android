# MANIFESTO — Muse 0.8.4 (navegação interna, abas e provedores)

Base: HelenaAndroid/ integrada 0.8.3 (55), kit `laCreme_084_Kit_3_frentes_1.zip`.
Versão do aplicativo não alterada. Nenhum arquivo excluído.

## Arquivos alterados (caminhos originais)

- `HelenaAndroid/app/src/main/java/br/com/helena/Workspace.kt`
  - `Provider`: Gemini e Copilot habilitados internamente; novos atalhos Muse,
    Grok, Mistral Le Chat, Qwen Chat e OpenRouter, somente nos hosts exatos de
    entrada indicados na missão. Atalhos atuais preservados.
  - `Provider.nativeCapabilities`: somente ChatGPT, Claude, Perplexity e
    DeepSeek (os quatro internos históricos) mantêm recursos nativos.
  - `AccountTab.allowedHosts`: origem autorizada por aba; em "Outro site", só o
    host exato escolhido naquela aba. `usesInternalBrowser` passa a usar isso.
- `HelenaAndroid/app/src/main/java/br/com/helena/BrowserNavigation.kt`
  - `browserRoute(tab, ...)`: rota validada pela origem da aba em carregamento,
    links, redirecionamentos e restauração; host da aba tem precedência sobre
    hosts de identidade federada.
  - `customTabAddress`/`customTabHost`/`isSafeCustomHost`: validação de "Outro
    site" (HTTPS público, sem credenciais, porta alternativa, localhost, rede
    local/privada/reservada, IPv6 literal, IDN/homógrafo, sufixos internos).
- `HelenaAndroid/app/src/main/java/br/com/helena/AccountBrowser.kt`
  - Todas as decisões de origem usam `tab.allowedHosts`.
  - Scripts de sessão/cota, ponte de download blob/data e script de instalação
    de downloads restritos a `nativeCapabilities`; provedores novos e sites
    personalizados não recebem interfaces nativas, automação nem leitura de
    página/conversa. Download HTTPS direto e upload pelo seletor preservados.
  - Voltar, captura e restauração de histórico só aceitam páginas da origem da
    aba. `navigate`/`reload` recusam destino fora da origem.
  - Login/abertura externa de aba personalizada usa o endereço da própria aba.
- `HelenaAndroid/app/src/main/java/br/com/helena/MainActivity.kt`
  - Somente abas, criação e decisão de abertura: painel de endereço não interno
    preserva a aba e oferece navegador externo voluntário; lista de contas
    mostra host visível; diálogo de nova aba corrige o aviso (sem "abre pelo
    navegador" antes da URL), valida o endereço, mostra o host autorizado e
    usa campos em largura total com teclado de URL (360 dp).
- `HelenaAndroid/app/src/main/java/br/com/helena/OfficeRuntime.kt`
  - Compatibilidade mínima do enum: `embeddedHosts` → `allowedHosts` na
    decisão de sessão sem perfis. Nenhuma outra alteração.
- `HelenaAndroid/app/src/test/java/br/com/helena/BrowserNavigationTest.kt`
  - Uma asserção atualizada: Gemini agora abre internamente.

## Arquivos novos

- `HelenaAndroid/app/src/test/java/br/com/helena/InternalTabs084Test.kt`
  - Testes separados da frente: matriz de hosts, URL inválida, redirecionamento
    externo, identidade federada, ausência de perfis, isolamento de perfis,
    persistência/migração de abas existentes (inclusive Muse personalizada) e
    bloqueio de capacidades nativas em provedores novos/personalizados.
- `MANIFESTO.md`, `TESTES.md`, `PENDENCIAS.md` (raiz do ZIP de entrega).

## Exclusões

Nenhuma.
