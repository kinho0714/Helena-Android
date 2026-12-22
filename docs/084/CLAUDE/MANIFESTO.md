# CLAUDE_084 · Manifesto

Frente Claude da 0.8.4: reforma visual das seis telas pendentes sobre a versão integrada 0.8.3.

- **Versão:** continua 0.8.3 (versionCode 55).
- **Sem alterações em:** Gradle, manifesto, applicationId, assinatura, formato dos dados, ponte, credenciais, `tools/` e `app/src/main/assets/`.
- **Arquivos que não toquei:** MainActivity.kt, Workspace.kt, navegador, modelos, motores, persistência e a lógica das integrações.
- **Exclusões:** nenhuma.

## Arquivos

| Arquivo | Situação | Tela |
|---|---|---|
| `HelenaAndroid/app/src/main/java/br/com/helena/Visual084Components.kt` | novo | componentes compartilhados |
| `HelenaAndroid/app/src/main/java/br/com/helena/ProjectDesk.kt` | alterado | Workspace |
| `HelenaAndroid/app/src/main/java/br/com/helena/SkillsScreen.kt` | alterado | Skills |
| `HelenaAndroid/app/src/main/java/br/com/helena/TerminalScreen.kt` | alterado | Terminal |
| `HelenaAndroid/app/src/main/java/br/com/helena/IntegrationsScreen.kt` | alterado | Integrações |
| `HelenaAndroid/app/src/main/java/br/com/helena/CodexUi.kt` | alterado (só `CodexCentral`) | Integrações |
| `HelenaAndroid/app/src/main/java/br/com/helena/OfficePanel.kt` | alterado | Equipe |
| `HelenaAndroid/app/src/main/java/br/com/helena/DelegationPanel.kt` | alterado | Tarefas |
| `HelenaAndroid/app/src/test/java/br/com/helena/Visual084Test.kt` | novo | testes |

## Caminho real do Workspace

O CLAUDE.md indicava `ProjectWorkspace` e `WorkspaceDock` em LaCremeScreens.kt. Tracei o caminho real antes de editar:

- `WorkspaceSection.PROJECTS` renderiza `ProjectDesk(...)`, em ProjectDesk.kt.
- `ProjectWorkspace` e `WorkspaceDock` não são chamados em lugar nenhum (código morto).

Por isso, a reforma do Workspace foi feita em `ProjectDesk`, com a assinatura preservada. LaCremeScreens.kt não foi tocado. A remoção do código morto está proposta em PENDENCIAS.md.

## Funções tocadas

### Visual084Components.kt (novo)

**Componentes visuais:**
- `V84TopBar`, `V84Menu` / `V84MenuItem`, `V84Status`, `V84Section`.
- `V84Details`: bloco recolhível; o estado sobrevive a rotação.
- `V84Message`, `V84StepRow`, `V84TaskRow`.

**Funções puras, todas testadas:**
- `codexSetupSteps` e `codexStateSentence`.
- `taskBucket`, `groupTasks`, `taskAgents`, `taskLine`, `taskResult`.
- `teamRank`, `teamSummary`, `permissionSummary`.
- `skillMatches`, `recentDocuments`, `workspaceNextAction`.

### ProjectDesk.kt (Workspace)

- **Cabeçalho:** `DeskHeader` mostra o projeto ativo. Tem troca de projeto e um menu único com Novo projeto, Importar .md, Editar visão geral e Backup.
- **Subseções:** usam `V84TopBar` com Voltar. Um `BackHandler` devolve à visão geral.
- **Visão geral (`overviewItems`), nesta ordem:**
  1. Retomada (`ResumeCard`): conversa e próxima ação real, com definir ou editar.
  2. "Aguardando você": tarefas, fluxos e skills pendentes, e propostas da CLI.
  3. "Arquivos recentes".
  4. "Neste projeto".
  5. "Ferramentas": Integrações, com o estado do Codex, e Terminal.
- **Removidos:** a fileira de FilterChips e o painel de contadores.
- **Preservados:** todos os diálogos, a retomada de foco e as sobreposições de Terminal, Fluxos e Integrações.

### SkillsScreen.kt

- **`skillItems`:**
  - Busca, que ignora acento e maiúsculas.
  - "Ativas em <projeto>", com Executar.
  - "Biblioteca", com Ativar ou Revisar.
  - "Histórico de execuções".
- **Novos:** `SkillDetailDialog` e `skillRunColor`.
- **Execução separada da edição:** o detalhe explica o que a skill faz, o alcance, o executor e as últimas execuções. Ações de edição (Editar, Duplicar, Exportar, Desativar, Remover) ficam numa área própria, "Gerenciar", e Remover pede confirmação.
- **Restilizado:** `SkillRunLine`.

### TerminalScreen.kt

- O estado passa a ser uma única linha: acesso, pendências e N em execução.
- Ao abrir o teclado, a saída rola até a última linha.
- **`TerminalScopeCard`:** os botões Autorizar e Agora não vêm antes do texto de alcance, que rola dentro de uma altura máxima. Assim o botão nunca é cortado.

### IntegrationsScreen.kt

- `V84TopBar` com menu: Adicionar servidor MCP e Iniciar/Parar servidor de demonstração.
- "Aguardando você" só aparece quando há algo.
- "Codex via Termux":
  - Removido o botão duplicado "Exportar ponte MCP".
  - A exportação fica só no passo 1 do Codex.
- Executores: linhas agrupadas, com o destino sempre visível e os detalhes ao tocar.
- Servidores MCP:
  - Sempre visíveis: destino, chave e Testar.
  - Em "Detalhes": ferramentas, token e remover.
- "Planejar" fica num bloco recolhível.

### CodexUi.kt (só a apresentação de `CodexCentral`)

- **Cabeçalho:** serviço, estado e descrição. Aparecem também o perfil (com Gerenciar), a conta, a disponibilidade e o destino, sempre visível.
- **Cinco passos distintos:**
  1. Exportar ou atualizar a ponte.
  2. Permitir.
  3. Conectar.
  4. Parear.
  5. Verificar.
- **Avisos:** de pronto (com uso no chat e aprovação), de cota ou do Termux.
- **"Parar, revogar e fluxo manual" (recolhível):** parar a ponte, revogar o pareamento, endereço manual e passos manuais.
- **Mantidos:** a lista de pedidos ao Codex no projeto, as mesmas chamadas ao runner, e os cards do chat (`CodexRunCard`, `CodexChatChip`, `codexFromChat`).

### OfficePanel.kt (Equipe)

- As assinaturas de `OfficePanel` e `WorkspaceOverlay` não mudaram.
- **`TeamPanel`:**
  - Resumo em uma linha (`teamSummary`) e vagas.
  - Linha de atenção.
  - Pessoas ordenadas pelo que precisa de você, em `OfficeTeamRow`: avatar, função, disponibilidade e permissões.
- **Removidos:** `OfficeIndicators`, `OfficeIndicator` e `OfficeTeamCard`, que formavam o painel de contadores.
- **Outros ajustes:**
  - `OfficeSection` usa `V84Section`.
  - Os interruptores explicam o efeito.
  - O histórico mostra 5 eventos e o restante fica sob demanda.

### DelegationPanel.kt (Tarefas)

- **`QueuePanel`:**
  - Ordem: "Aguardam você", "Em andamento", "Concluídas".
  - As canceladas ficam em bloco recolhível.
  - Cada tarefa mostra agente, projeto, bloqueio ou resultado.
- **`TaskDetailPanel`:**
  - Mostra agentes, projeto e o estado atual.
  - Bloqueio e resultado aparecem em destaque.
  - O histórico mostra 4 eventos e o restante fica sob demanda.
- **Mantidos:** aprovar, executar, pausar, retomar, cancelar e excluir.
- **Título do projeto:** lido com `ProjectStore(context).list()`, somente leitura.
