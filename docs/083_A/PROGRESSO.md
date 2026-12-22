# PROGRESSO 0.8.3 · Frente A (Claude) · Android e chat da Helena

Arquivo de retomada. Atualizado a cada marco.

## Base
- Kit `laCreme_0.8.3_A_Claude_Android.zip`. `HelenaAndroid/` confere 377/377 com `BASE_SHA256.txt` (base 0.8.2 integrado, localPreview 54).
- Limites: A altera só `app/` (exceto assets), manifesto, configuração Android e `docs/083_A/`. Não tocar em `tools/`, `app/src/main/assets/`, `docs/083_B`, `docs/083_C`, `docs/frente_B`, `docs/frente_C`.

## Marco 1 · Auditoria (concluído)
- `Mcp.kt`: cliente Streamable HTTP com uma sessão por `McpClient`. `connect()` re-inicializa, o que cria uma sessão nova. Por isso a verificação do Codex usa a sessão existente e só abre uma nova quando ainda não há sessão.
- `Integrations.kt`: `checkTool` exige servidor ativo no projeto, verificado e com contrato igual. A ponte (`serverName == helena-bridge`) aceita um projeto só. `bridgeCheck` exige `tarefa`, `situacao=concluido`, `pronto=true` e resultado.
- `WorkflowEngine`: a etapa TOOL tem prévia exata com hash (`toolApproval`/`approveTool`), ID reservado antes do envio, CHECK em envio incerto e reconciliação depois de queda sem reenvio. As execuções aparecem no Hoje (`PersonalOs`).
- `IntegrationsScreen`: já exporta `helena-bridge.zip` (asset) e tem o fluxo manual de cadastro e token.
- `tools/helena-bridge` (C): `server.js` e `jobs.js` atuais, ainda sem `control.js` e sem `estado_codex` (entregas B e C pendentes).

## Decisão · fonte de verdade
Cada pedido ao Codex é um `WorkflowRun` da Helena (origem HELENA, plano temporário `plano.p…`) com uma etapa MCP `iniciar` no servidor do canal (projeto + perfil).
- As consultas (`consultar`) usam a mesma sessão MCP, com espera progressiva limitada, e só para a tarefa aprovada, até o prazo exibido.
- Sem fila nova: o Hoje, o acompanhamento no chat e o cancelamento usam o mesmo registro.

## Marco 2 · Núcleo puro (em andamento)
- `CodexBridge.kt` contém:
  - controle `control.js` (argv fixo) e leitura estrita da linha JSON;
  - correlação do retorno do Termux e prontidão do Termux;
  - fluxo manual, `estado_codex`, perfis, canais e verificação do par;
  - roteamento do chat e espera progressiva.
- Concluído.

## Marco 3 · Ponte Android, motor, chat e UI (concluído, compila)
- `TermuxControl.kt`:
  - RUN_COMMAND com `node` mais `control.js` e `start|status|stop` em argv fixo;
  - PendingIntent explícito, mutável só para o Termux preencher, uso único, com nonce no endereço;
  - receptor `TermuxResultReceiver` não exportado e caixa privada para o retorno com o app recriado;
  - erros de permissão e de segundo plano (Android 12+/15) viram orientação.
- `CodexRunner.kt`: conectar, verificar (`status` + `tools/list` + `estado_codex` na sessão existente), parar, revogar, pareamento manual pelo cofre, endereço manual, perfis, escolha por projeto, seleção no chat, pedido, aprovação, consultas com espera progressiva, cancelamento e revalidação ao voltar ao app.
- `WorkflowEngine`:
  - `BridgeFollow` no `WorkflowRun`;
  - `iniciar` aceito passa para REPLY; LIMIT vira PAUSED com espera;
  - novos `previewTool`, `followBridge`, `bridgeLost` e `extendFollow`;
  - o prazo começa na aprovação.
- `CodexPlan.kt`: plano com etapa `iniciar` e etapas de revisão da Equipe que recebem `resultado` como texto.
- `IntegrationsRunner`: novos `upsertBridgeServer`, `pairBridge`, `bridgeSession`, `probeBridge`, `markBridge`, `callBridge` (só `cancelar` e `estado_codex`), `closeBridge` e `revokeBridge`.
- UI:
  - `CodexUi.kt`: Central em Integrações, chip no chat, cartão do pedido e `codexFromChat`;
  - ligações em `IntegrationsScreen`, `HelenaChatScreen`, `MainActivity` e `HelenaChat`.
- Manifesto: permissão `com.termux.permission.RUN_COMMAND`, `<queries><package com.termux>` e o receptor não exportado.
- Versão localPreview 0.8.3 (55). O outro ramo não mudou.

## Marco 4 · Testes e build
- `Codex083Test` (22 testes, JVM, sem Android real):
  - ponte falsa pelo contrato, controlador falso e Android sem Termux;
  - retorno forjado, repetido ou atrasado;
  - reabertura sem reenvio, cancelamento, toque duplo (idempotência), troca de projeto;
  - limite com espera, JSON inválido e respostas forjadas, prazo das consultas, revisão autorizada.
- `CodexHttp083Test` (1 teste): `McpClient` real por HTTP em 127.0.0.1 contra servidor falso do contrato.
  - Bearer e sessão única para iniciar e consultar.
  - Outra sessão não lê a tarefa. Segredo errado é REFUSED.
- Correções nascidas dos testes:
  - `concluido` + `pronto` com texto vazio já não conta como sucesso (`bridgeFinalText`);
  - `previewTool` só para pedido aberto;
  - destino sem `enum` no esquema é aceito; `enum` divergente ou destino desconhecido é recusado.
- Suíte completa: 410 testes, 0 falhas, 3 ignorados (os mesmos da base).
- `assembleDebug` OK. `lintDebug`: 0 erros, 18 avisos (iguais aos da base 0.8.2).

## Marco 5 · Entrega
- `laCreme_0.8.3_FRENTE_A.zip` com `HelenaAndroid/` e `ENTREGA/` (contrato e base originais, ARQUIVOS, INTEGRACAO, TESTES, patch).
- Pendências documentadas em `ENTREGA/INTEGRACAO.md`: `control.js` (C), `estado_codex` e adaptador Codex (B), novo `helena-bridge.zip` (integração).
