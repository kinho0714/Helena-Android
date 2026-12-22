# Matriz de canais · 0.8.2

O que cada canal realmente faz numa etapa de pedido orquestrado. A Helena mostra o canal de cada etapa na prévia. Uma conta logada não significa que a Helena acessa um agente externo.

| Canal | Recebe texto | Consulta dados | Produz arquivo | Executa ação | Sai do aparelho | Automático | Uso na 0.8.2 |
|---|---|---|---|---|---|---|---|
| Aparelho (sem modelo) | — | Lê o espaço ativo diretamente | Não | Não | Não | Sim | Resumo, pendências e plano curto (exemplo 1) |
| Modelo local (Helena Local) | Sim | Só o texto que a Helena inclui | Não | Não | Não | Sim, um por vez (inferência serializada) | Funcionário LOCAL da Equipe |
| API autorizada (Gemini, OpenRouter…) | Sim | Só o texto que a Helena inclui | Não | Não | Sim | Sim, só integração gratuita autorizada | Funcionário API (redator e revisor no exemplo 2) |
| Aba assistida (ChatGPT, Gemini web…) | Sim, você envia | Só o texto que você envia | Não nesta rota | Não | Sim | **Não**: você envia e cola a resposta na tarefa | Funcionário WEB; a pausa MANUAL é mantida |
| Fluxo de mídia (Imagem → Vídeo) | — | — | Sim (existente) | Na aba, com você | Sim | Parcial (como antes) | Preservado; fora do pedido orquestrado de texto |
| MCP | Argumentos aprovados | Só a ferramenta descoberta e autorizada | Conforme a ferramenta | Sim, com aprovação exata | Sim | Nunca sem a aprovação da chamada | Etapas de fluxo existentes (0.7.9) |
| CLI pareada | — | Consulta estado e propõe fluxos | Não | Não | — | Aprovação no app | Preservada |

## Regras
- **Nada pago roda sozinho.** Uma integração marcada como possivelmente paga é recusada para o funcionário do plano, com a lista de alternativas.
- **Sem cookies, sem shell arbitrário.** Nenhuma etapa lê cookies das abas nem executa comandos.
- **Sem troca silenciosa.** O executor pedido não é trocado sem você escolher.
- **Os erros são distinguidos:**
  - 429: limite, com o horário de espera;
  - 503: serviço indisponível;
  - sem rede;
  - pausa térmica;
  - pausa por memória.
