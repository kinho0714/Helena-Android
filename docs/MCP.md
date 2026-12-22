# Cliente MCP · 0.7.9

A laCreme chama ferramentas de servidores MCP (Model Context Protocol) como **etapa de fluxo**, sempre com a sua aprovação dos argumentos exatos. Não há chamada automática, nem pelo chat, nem pelo Terminal, nem pela CLI.

## Compatibilidade

| Item | Suporte |
|---|---|
| Revisão do protocolo | `2025-11-25` (pedida no `initialize`). Aceita resposta `2025-06-18` ou `2025-03-26`. Outra versão: conexão recusada com explicação. |
| Transporte | **Streamable HTTP**: `POST` com `Accept: application/json, text/event-stream`. Resposta JSON ou SSE (`text/event-stream`, eventos de várias linhas, comentários, `id`, notificações intercaladas). |
| Sessão | `MCP-Session-Id` do `initialize` reenviado em todo pedido. `MCP-Protocol-Version` em todo pedido após o `initialize`. Sessão encerrada pelo servidor (404): `tools/list` reinicializa uma vez; `tools/call` **nunca** é reenviado. `DELETE` ao desligar. |
| Ciclo de vida | `initialize` → `notifications/initialized` → `tools/list` (paginação por `nextCursor`, até 10 páginas e 200 ferramentas) → `tools/call`. |
| Pedidos do servidor | `ping` respondido. Demais (sampling, elicitation, roots) recusados com `-32601`: a laCreme declara capacidades de cliente vazias. |
| Cancelamento | Tempo esgotado ou cancelamento depois do envio: `notifications/cancelled` com o `requestId` e a etapa vai para **Conferência**. |
| Não implementado | stdio, `GET` para stream do servidor, retomada por `Last-Event-ID`, tarefas (`tasks`), autorização OAuth (use token estático), recursos e prompts. |

Especificação consultada: modelcontextprotocol.io, revisões 2025-11-25 e 2025-06-18 (lifecycle, transports, tools, cancellation, ping).

## Segurança do destino

- Somente `https://`. `http://` apenas para `127.0.0.1`/`localhost` (servidor de demonstração). Isso vale no código (`mcpEndpointIssue`) e na configuração de rede do Android (`network_security_config.xml`): o resto do app continua só com HTTPS e com as autoridades do sistema. Certificados instalados pelo usuário não são aceitos.
- Endereço com usuário/senha, credencial na query ou fragmento é recusado. O destino mostrado é o endereço sem query.
- **Redirecionamentos são recusados** (o token nunca segue para outro host).
- Token opcional, cifrado no Android Keystore (AES-GCM, alias `helena.integrations.v1`), enviado só como `Authorization: Bearer` ao endereço cadastrado. Não aparece na tela, em logs, no Terminal, no backup ou no ZIP. Revogar apaga o token e desativa o servidor em todos os projetos.
- Limites: corpo de resposta 512 KB, conexão 10 s, leitura 30 s, uma chamada por vez por servidor.

## Esquemas suportados

Entradas `type: object` com propriedades `string`, `number`, `integer` e `boolean` (com `enum` de texto, `minimum`/`maximum`, `minLength`/`maxLength`, `format`, `examples`, `title`, `description`, `default`; na raiz `required` e `additionalProperties`). Strings limitadas a 3.000 caracteres (ou menos, se o servidor declarar). Qualquer outra forma (listas, objetos aninhados, `oneOf`, `$ref`, `patternProperties`…) **bloqueia a ferramenta** com o motivo na tela ("bloqueada: …"). Nada é truncado: argumento acima do limite impede a aprovação.

Cada ferramenta tem um **contrato** (hash do nome + esquema de entrada + esquema de saída). Se o servidor mudar o contrato, a etapa fica bloqueada até você revisar o fluxo.

## Aprovação de cada chamada

A etapa MCP mostra projeto, servidor, **destino**, ferramenta, contrato, anotações declaradas (só leitura, destrutiva — "declaração do servidor, não garantia"), os campos editáveis com contador e o **JSON exato** que sai. O hash aprovado cobre projeto, servidor, destino, ferramenta, contrato e argumentos. Mudou qualquer um (inclusive ativação no projeto): a aprovação é recusada ("mudaram").

## Resultado

- `isError: true` → etapa **falhou** ("erro da ferramenta, não conta como sucesso").
- Resposta sem `content` e sem `structuredContent`, JSON malformado ou cortado → **Conferência** (pode ter executado).
- Saídas da etapa: `resultado` (texto, até 6.000 caracteres, sem caracteres de controle e sem blocos de código) e os campos primitivos de `structuredContent` (ex.: `palavras`, `caracteres`), referenciáveis pelas etapas seguintes. Campos com aparência de credencial são omitidos. A saída é **dado**: nunca vira comando, permissão ou ativação.

## Falhas distinguidas

`REFUSED` (401/403), `EXPIRED` (sessão 404), `LIMIT` (429, respeita `Retry-After`), `UNAVAILABLE` (503), `NETWORK`, `TIMEOUT`, `PROTOCOL`, `TOOL`, `REDIRECT`, `TOO_LARGE`, `UNSUPPORTED`, `CANCELLED`, `BUSY`, `HTTP`. Falha **antes** do envio: a etapa pode ser repetida. Falha **depois** do envio (tempo esgotado, resposta cortada, app encerrado no meio): **Conferência** — você confere no servidor e escolhe "Conferi: pode repetir"; a laCreme nunca reenvia sozinha.

## Servidor de demonstração

- No app: **Integrações → Servidor de demonstração** (roda dentro da laCreme, em 127.0.0.1, porta escolhida pelo sistema, só enquanto ligado). Ferramentas: `contar_palavras` (suportada) e `organizar_lista` (lista: bloqueada de propósito, para mostrar o motivo).
- Fora do app: `tools/mcp-demo-server.js` (Node 18+, mesma contagem) — veja tools/README.md.

## Arquivos

`Mcp.kt` (cliente, esquemas, SSE, falhas), `LoopbackHttp.kt` (servidor local e demonstração), `Integrations.kt` (registro, verificação, hash de aprovação, sugestão), `IntegrationsRunner.kt` (Android: cofre, testes, canal), `WorkflowEngine.kt` (etapa `mcp`). Testes: `Mcp079Test`, `Workflows079Test`, `Integrations079Test`.
