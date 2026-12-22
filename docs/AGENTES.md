# Agentes e integrações · 0.7.9

**Workspace → (projeto) → Integrações** reúne quem pode executar trabalho neste projeto. Não é um cadastro novo: os executores do escritório (Office) e seus provedores continuam onde estavam; a central só os mostra lado a lado com os servidores MCP e a CLI.

## Quatro tipos

| Tipo | O que é | O que sai do aparelho |
|---|---|---|
| **Local** | Skills e modelos no aparelho. | Nada. |
| **API autorizada** | Funcionário com chave de API (Gemini etc.). | Texto aprovado por você em cada envio. |
| **Aba assistida** | Funcionário ligado a uma aba (zEric/ChatGPT). | Briefing aprovado que **você** cola na aba. Cookies das abas nunca são exportados. |
| **Ferramenta externa (MCP)** | Servidor MCP que você cadastrou. | Só os argumentos exatos aprovados em cada chamada, para o destino mostrado. |

Cada cartão mostra origem, capacidades, disponibilidade, última verificação, dados autorizados e destino.

## Configurado não é pronto

Um servidor novo nasce **não verificado e inativo em todos os projetos**. Só vira "Verificado" depois de **Testar** (`initialize` + `tools/list` reais). Falhou: "Falhou" com o motivo. Ao reabrir o app, o servidor de demonstração volta a não verificado.

## Ações

- **Testar**: verifica de novo e atualiza ferramentas e contratos.
- **Ativo em <projeto>**: interruptor por projeto. Desativar aqui não afeta outros projetos.
- **Revogar**: apaga o token do cofre, desativa em todos os projetos e volta a "não verificado". O registro fica para você testar de novo.
- **Remover**: apaga o servidor. Resultados e execuções já registrados **permanecem**.
- **Prévia** de cada ferramenta: descrição, parâmetros, contrato, destino e motivo de bloqueio.
- **Criar fluxo** (na prévia da ferramenta) ou **Montar fluxo** (na sugestão da Helena): cria "Resumo no aparelho → ferramenta" para você revisar no editor.

## Helena sugere quem executa

Digite o pedido no cartão. A regra é por **palavras-chave da laCreme, não decisão do modelo**, e a tela diz isso:

1. Pedido privado/offline/confidencial → aparelho.
2. Cita o nome de uma ferramenta MCP verificada e ativa neste projeto → essa ferramenta.
3. Escrita/análise/tradução → API autorizada pronta; sem ela, aba assistida pronta.
4. Senão → aparelho.

Os chips permitem trocar o executor antes de montar o fluxo. A sugestão nunca executa. O mesmo vale no Terminal: `sugerir "pedido"`.

## Aguardando você

O topo da central lista o que depende de você: propostas da CLI (Aprovar/Recusar) e execuções de fluxo em aprovação, conferência ou espera. Aprovar uma proposta só **inicia** o fluxo; cada etapa externa pede aprovação própria.

## Privacidade

Nada é ativado por padrão. Integrações, tokens e pareamentos não entram no backup (backup automático do Android segue desligado), não aparecem em logs nem no Terminal. Restaurar um backup v5 ou anterior não reativa servidor, projeto ou pareamento.

Veja também docs/MCP.md, docs/CLI.md, docs/WORKFLOWS.md e docs/TERMINAL.md.
