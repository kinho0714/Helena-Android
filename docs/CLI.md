# CLI pareada · 0.7.9

Uma linha de comando **opcional** (Termux no próprio celular ou um PC) que lista agentes e ferramentas do projeto, **propõe** iniciar um fluxo e consulta o estado por ID. Ela não executa nada: toda proposta espera **Aprovar** ou **Recusar** no Android, e cada etapa externa do fluxo continua pedindo a sua aprovação. O app funciona inteiro sem a CLI e sem Termux.

## Canal local

- Ligado só por você em **Workspace → Integrações → CLI pareada**. Desliga sozinho após 15 minutos sem pedidos e ao fechar o app.
- Escuta **somente em 127.0.0.1** (porta 47821, ou outra livre). Nenhuma porta na rede Wi-Fi. HTTP sem shell: rotas fixas em JSON.
- Recusa pedidos de navegador (`Origin` ou `Sec-Fetch-Site` presentes) e `Host` diferente de `127.0.0.1`/`localhost` na porta do canal (proteção contra DNS rebinding). Corpo máximo 16 KB, 40 pedidos por minuto por pareamento.

## Pareamento

1. No app, com o projeto aberto, toque em **Gerar código**: 8 caracteres (`ABCD-EFGH`), **uso único**, válido por **5 minutos**, **5 tentativas**. O app guarda só o hash do código, em memória.
2. Na CLI: `node lacreme-cli.js parear`. O código é pedido **sem eco** (ou lido da entrada padrão). Passar o código como argumento é recusado, para não ficar no histórico do shell.
3. A CLI recebe um token `lcp_…` válido por 30 dias **apenas para aquele projeto**. O app guarda só o hash; a CLI guarda o token em `~/.config/lacreme/cli.json` com permissão 600. O token nunca vai para argumentos, variáveis de ambiente ou saída.
4. Revogar no app (lista de pareamentos) invalida o token na hora e recusa as propostas pendentes dele. `lacreme esquecer` apaga o arquivo local.

Pareamentos e propostas ficam em `files/integrations/cli-bridge-v1.json` (sem token) e **não entram no backup**: restaurar nunca reativa um pareamento.

## Comandos

| Comando | O que faz |
|---|---|
| `parear [--nome "rótulo"]` | Pareia com o projeto do código. |
| `ajuda` | Comandos e limites. |
| `agentes` | Executores do projeto: tipo, origem, pronto (verificado), ativo aqui, dados e destino. |
| `ferramentas` | Ferramentas MCP dos servidores ativos neste projeto (com parâmetros ou motivo do bloqueio) e fluxos salvos. |
| `propor fluxo.ID ["nota"]` | Registra uma proposta (202). Repetida enquanto pendente: devolve a mesma. Máximo 5 pendentes. Expira em 30 min. A nota é dado, não instrução; credenciais são recusadas. |
| `status ID` | Estado de uma proposta ou execução **deste projeto** (8+ caracteres): etapas, saídas tipadas (ex.: `palavras=6`), aviso. IDs de outro projeto respondem como inexistentes. |
| `esquecer` | Apaga o token local. |

Opções: `--porta N`, `--config ARQUIVO`, `--json`. Códigos de saída: 0 ok, 1 recusa/não encontrado, 2 uso, 3 autenticação (revogado, expirado, sem pareamento), 4 app sem o canal ligado.

## Termux (no celular)

```bash
pkg install nodejs
cp /sdcard/Download/lacreme-cli.js ~/
node ~/lacreme-cli.js parear
```

Termux e laCreme são apps diferentes, mas o endereço 127.0.0.1 é do aparelho: a CLI alcança o canal sem rede.

## PC (sem root)

Com depuração USB: `adb forward tcp:47821 tcp:47821` e use a **mesma porta** na CLI (o canal confere o `Host`). Depois `node lacreme-cli.js parear`.

## Testes

`Integrations079Test` (código único, validade, tentativas, revogação, expiração, Origin/Host, isolamento por projeto, limites, a CLI Node real pelo `ProcessBuilder`), `Workflows079Test.mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied` (demonstração completa) e `tools/test-mcp-demo.js`. Pendente físico: Termux real no A14 e `adb forward` (CHECKLIST_A14_0.7.9.md).
