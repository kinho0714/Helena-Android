# PENDÊNCIAS — Muse 0.8.4

## Validação física necessária no A14 (por serviço)

Para Gemini, Copilot, Muse, Grok, Mistral Le Chat, Qwen Chat, OpenRouter e
uma aba "Outro site" (ex.: muse.ai personalizada), validar fisicamente:
carregar a página inicial, fazer login, retornar à aba, baixar um arquivo por
link HTTPS direto e enviar um arquivo pelo seletor. Nada disso foi executado
em aparelho nesta frente; a implementação autoriza somente o host exato de
entrada de cada serviço, sem presumir redirecionamentos.

Dúvidas documentadas antes de autorizar qualquer redirecionamento:
- Gemini: login tende a passar por accounts.google.com, que continua como
  identidade federada externa (recuperação existente). Confirmar no aparelho
  se a sessão interna se completa sem esse desvio ou se ele é inevitável.
- Copilot: login tende a passar por login.microsoftonline.com/login.live.com,
  também tratados como identidade federada externa.
- Muse, Grok, Mistral Le Chat, Qwen Chat: hosts de autenticação e eventuais
  subdomínios (www, auth, api) não foram autorizados; se o fluxo sair do host
  exato, a aba mostrará o painel de destino externo em vez de seguir sozinha.
- OpenRouter: não foi confirmado qual é a página de painel/chat aplicável;
  a aba abre em https://openrouter.ai sem presumir caminho interno.
- Download blob/data em provedores novos/personalizados está bloqueado por
  desenho (exigiria ponte nativa/script na página). Se algum serviço só
  oferecer esse tipo de download, decidir conscientemente se ele entra para o
  grupo com capacidades nativas.

## Fora do escopo, para revisão posterior

- `PortableBackup.kt`: `portableOrigin` aceita porta alternativa e host
  privado/local ao importar aba personalizada. A aba importada assim não abre
  internamente (allowedHosts vazio) e é preservada, mas a validação de
  importação deveria usar `customTabAddress`. Não alterado por estar fora do
  escopo reservado.
- `TabSession.kt`: `sessionProbeScript` usa `provider.embeddedHosts`; hoje só é
  chamado para provedores com `nativeCapabilities`, mas convém trocar para
  `tab.allowedHosts` quando esse arquivo for tocado pela frente dona.
- Diálogo de cotas: para provedores novos/personalizados, `inspectQuota`
  retorna null e a mensagem exibida é genérica ("página indisponível").
  Ideal: texto próprio indicando que a leitura de cota não se aplica.
- DNS rebinding: a validação recusa hosts locais/privados pelo nome e por IP
  literal, mas um domínio público que resolva para IP privado não é detectado
  pelo WebView. Mitigação exigiria resolução controlada fora do escopo.
- IDN/punycode é recusado em "Outro site" por risco de homógrafo; se houver
  necessidade legítima de domínio internacionalizado, revisar com exibição
  reforçada do host.
- Literais IPv6 públicos são recusados em "Outro site"; revisar se algum caso
  real precisar.
