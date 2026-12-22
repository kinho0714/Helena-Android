# Mapa visual · 0.8.0 (insumo para a rodada de reformulação)

Esta versão não reformula o visual. O mapa lista telas, componentes e estados existentes, para a rodada dedicada. Tudo usa o tema atual (`LaCremeTheme.kt`: Night, Panel, Lavender, Periwinkle; destaques ActivityPeach, ActivityMint, ActivityAmber) e os componentes compartilhados de `LaCremeComponents.kt` e `LaCremeShell.kt`.

## Navegação

| Elemento | Arquivo | Estados |
|---|---|---|
| Barra inferior: Helena · **Hoje** · Abas · Mais | `LaCremeShell.kt` (`LaCremeNavBar`) | selecionado, desabilitado (Abas durante verificação), ponto pêssego em Hoje (algo espera você no espaço ativo), ponto lavanda em Mais (atividade em execução); oculta com teclado aberto ou navegador expandido |
| Menu lateral (☰) | `LaCremeShell.kt` (`ConversationDrawer`) | Helena, **Hoje**, Abas, Mais; conversas do espaço com busca; nova conversa |
| Mais | `LaCremeShell.kt` (`MoreHub`), `LaCremeHubs.kt` | cartões habilitados/desabilitados conforme ocupação; engrenagem → Configurações |
| Configurações | `SettingsHub` | grupos; "Sobre" mostra a versão |
| Topo | `LaCremeTopBar` | título, subtítulo tocável (troca de executor), ações redondas |

## Telas

| Tela | Arquivo | Estados a desenhar |
|---|---|---|
| **Hoje** (nova) | `TodayScreen.kt` | carregando (barra de progresso); vazio com orientação; projeto; geral com pílula de origem; aviso (troca recusada, registro ausente); fonte grande (render 04). Seções: escopo (2 chips), cartão de destino, Precisa de você, Em andamento, Resultados recentes, Conversas, Próxima ação, Perguntar à Helena, atalhos Chat/Abas |
| Item de Hoje (novo) | `TodayScreen.kt` (`TodayRow`) | pílula do tipo (cor da seção), pílula de origem (só no geral), título, estado · tempo relativo, detalhe (etapa, tarefa, executor, nota da CLI), seta; alvo ≥ 56 dp; descrição única para TalkBack |
| Registro não encontrado (novo) | `MainActivity.kt` (`osMissing`) | diálogo: Ver Hoje / Abrir o projeto (se existir) / Conversa atual |
| Chat da Helena | `HelenaChatScreen.kt` | vazio com cartões (agora com "N item(ns) precisam de você" ou "Onde parei?"); resposta com rótulo "Ferramenta · Personal OS · registros locais"; seções "Registrado em X" e "Sugestão (regra da laCreme, não é registro)"; chips de fonte (memória ou registro) e de escolha de espaço ("Responder com este espaço") |
| Workspace | `ProjectDesk.kt` | chips Resumo…Skills; botões Fluxos, Integrações, Terminal; diálogo de execução de skill aberto por Hoje |
| Fluxos | `WorkflowsScreen.kt` | lista, editor, prévia (também por sugestão), execução (aprovação, resposta, conferência, pausa, falha, concluído) |
| Integrações | `IntegrationsScreen.kt` | executores, servidores MCP, demonstração, CLI (código, propostas) |
| Terminal | `TerminalScreen.kt` | escopo, autorização, saída, histórico |
| Tarefas | `DelegationPanel.kt` | lista, detalhe, envio manual, escolha de funcionário |
| Atividades | `ActivityCenter.kt` | linhas por tipo, retomada |
| Abas | `WebTabs` (`MainActivity.kt`) e `AccountBrowser.kt` | perfis, downloads, navegador expandido |
| Segundo Cérebro / Revisão | `BrainScreen.kt`, `BrainReviewScreen.kt` | grafo, documentos, propostas |
| Modelos locais / Laboratório / Genesis | `LocalModelsScreen.kt`, `LocalLabScreen.kt`, `GenesisScreen.kt` | download, benchmark, módulos |

## Componentes compartilhados

`LaCremePill` (estado com fundo 14%), `LaCremeSectionLabel` (traço + caixa-alta), `LaCremeShortcut` (atalho tonal ≥ 48 dp), `LaCremeEmptyState`, `LaCremeRoundButton`, `LaCremeTopBar`, `LaCremeNavBar`, `HubItem`/`SettingsEntry`, `AssistChip`/`FilterChip` do Material 3.

## Cores por significado em Hoje

| Grupo | Cor |
|---|---|
| Precisa de você | ActivityPeach |
| Em andamento | Periwinkle |
| Resultados | ActivityMint |
| Conversas / perguntas | Lavender |
| Próxima ação | ActivityAmber |

## Pontos para a rodada visual

- Hoje é uma lista simples: candidatos a hierarquia mais forte no cartão de destino e no primeiro item urgente.
- As perguntas viram chips em linhas que quebram; avaliar ações rápidas fixas.
- Estados textuais vêm dos registros (`WorkflowRunState.title`, `DelegationState.title`, `SkillRunState.title`, `ProposalState.title`); manter os textos ao trocar o visual para não divergir entre telas.
- Conferir contraste das pílulas sobre `surfaceContainer` com fonte grande e TalkBack no A14.
- Renders de referência: `docs/renders_0.8.0/` (360 dp).
