# Ferramentas · laCreme 0.7.9

| Arquivo | Uso |
|---|---|
| `lacreme-cli.js` | CLI pareada (Node 18+, sem dependências). Guia: docs/CLI.md. |
| `mcp-demo-server.js` | Servidor MCP de demonstração (Streamable HTTP, só 127.0.0.1). |
| `test-mcp-demo.js` | Teste de protocolo do servidor Node (JSON e SSE) e da CLI sem app. |
| `test-tab-downloads.js`, `test-media-turns.js` | Testes herdados de downloads das abas e turnos de mídia. |
| `build-local-runtime.sh`, `jvm-harness/`, `export-066-projects.py` | Ferramentas herdadas. |

## Demonstração obrigatória (no A14)

Dados fictícios: Aurora (Nebulosa) e Aurora II (Canela).

1. **Integrações → Servidor de demonstração** (ou, no Termux: `node mcp-demo-server.js` e **Adicionar servidor** com `http://127.0.0.1:47900/mcp`).
2. **Testar** → "Verificado"; ligue **Ativo em Aurora**. Toque **Prévia** em `contar_palavras` → **Criar fluxo** e salve.
3. **CLI pareada** ligada → **Gerar código**. No Termux: `node lacreme-cli.js parear` (digite o código), `node lacreme-cli.js propor fluxo.ID "demo"`.
4. No app, **Aprovar** a proposta. O resumo local (com Nebulosa) roda; a etapa MCP para em aprovação. Apague o texto e deixe só `A paleta Nebulosa guia a Aurora` → **Aprovar chamada**. Resultado: `palavras: 6`.
5. `node lacreme-cli.js status <ID>` mostra `palavras=6`.
6. Troque para **Aurora II**, gere outro código e pareie com `--config ~/aurora2.json`. `status <ID da Aurora>` → "Nenhuma proposta ou execução…".
7. Repita em Aurora e toque **Recusar** na etapa: o contador "chamadas tools/call recebidas" não muda (zero chamadas novas).

## Testes automáticos

```bash
node tools/test-mcp-demo.js
```

A versão automatizada da demonstração (motor real, cliente MCP real, canal local real e esta CLI real) é `Workflows079Test.mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied`, rodada por `:app:testDebugUnitTest`. Ela prova o protocolo e a lógica; **não** substitui a passagem no aparelho.

O servidor de demonstração usa HTTP só porque fica em 127.0.0.1. A validação TLS de produção não muda: endereços externos exigem HTTPS com as autoridades do sistema.
