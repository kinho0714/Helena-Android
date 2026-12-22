# Codex por perfil · arquitetura 0.8.4.1

## Ideia
Cada **perfil de execução** (uma conta Codex no Termux) tem **um serviço local**, configurado uma única vez, que atende **todos os projetos**. Um projeto pode autorizar um ou mais perfis, e um perfil pode servir vários projetos. Nada é global nem fixo no perfil `default`.

## Termux (`tools/helena-bridge`)
| Peça | Onde | Função |
|---|---|---|
| Chave mestra do perfil | `~/.helena-083/.perfis/<perfil>/chave` (0600) | Nunca é impressa; dela derivam a porta, os tokens e as provas |
| Serviço | `service.js`, rota `/p/<projeto>/mcp` | Autentica antes de criar qualquer contexto; até 64 projetos |
| Token por projeto | HMAC(mestra, "helena-projeto-v1\|perfil\|projeto") | O token de A não abre B |
| Porta | 20000 + HMAC(mestra, "helena-porta-v1\|perfil\|k") mod 40000, k = 0..3, com fallback aleatório | Não fica no código; o app recalcula e confere |
| Prova de identidade | `/ola` com desafio HMAC sobre perfil, projeto, nonce e instância | Porta aberta ou identidade alegada não bastam |
| Pareamento | Código único (50 bits, 5 minutos, 3 tentativas); `/parear/1` e `/parear/2` com provas mútuas; a mestra viaja em AES-256-GCM | Feito uma vez por perfil |
| Isolamento | Store, fila, recibos e destino em `~/.helena-083/<projeto>/<perfil>` | Histórico, tarefas e resultados não se cruzam |
| Paralelismo | `HELENA_CODEX_PARALELO` (1–4, padrão 1) | Configurável por serviço |
| Compatibilidade | `control.js start <projeto> <perfil>` | Modo 0.8.4 por par mantido |

## App
- **Cofre:** a mestra fica no Keystore (`codex-perfil:<perfil>`); o token derivado é gravado por servidor MCP. Nada vai para prompts, logs, argumentos, URLs ou armazenamento público.
- **Estado:** `CodexState.links` guarda perfil → endereço e instância; `authorized` guarda projeto → perfis. O canal tem `via="perfil"`. O estado "verificado" não sobrevive a reabrir o app (AUD-COD-03).
- **Execução:** cada envio leva perfil, projeto, instância e ID. Respostas antigas, de outra instância ou de outro destino são recusadas; o canal nunca troca de perfil sozinho.
- **Revogação:** pode ser por projeto ou pela conta inteira. Indisponibilidade, login e limite de uso são tratados por perfil, e o limite pausa só aquele perfil.
- **Tela:** um resumo com uma única próxima ação (Conectar Codex, Usar neste projeto, Reconectar). Detalhes técnicos ficam em "Avançado".

## Limites conhecidos
- O Android pode encerrar o Termux. Nesse caso, `perfil start` é manual: não há serviço Android garantido.
- O pareamento físico e a verificação da conta real ainda dependem de teste no aparelho.
