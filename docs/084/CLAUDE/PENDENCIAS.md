# CLAUDE_084 · Pendências

## 1. Código morto no Workspace (outra frente ou integrador)

`ProjectWorkspace` e `WorkspaceDock`, em LaCremeScreens.kt, não são chamados. O Workspace real é `ProjectDesk`, que foi reformado nesta entrega.

**Proposta:** remover as duas funções e os componentes exclusivos delas numa integração futura. Não removi para não mexer em arquivo compartilhado sem necessidade.

## 2. Segundo Cérebro a 360 dp (proposta separada, fora do escopo; o grafo não foi editado)

Renderizei a tela em Robolectric a 360 dp, com fonte 100% e 130% (capturas 20 e 21). Encontrei três cortes, todos em BrainScreen.kt.

**a) Abas de seção (linha ~363, `LaCremeSegments` com 5 páginas).**
- A 360 dp, "Organização" aparece cortada.
- A 130%, aparece só "Or…", e Histórico fica fora da tela sem indicação de que existe.
- **Proposta:** usar rótulos curtos (Biblioteca, Grafo, Revisão, Organizar, Histórico) e um degradê ou seta na borda indicando rolagem. Outra opção é levar Histórico para o menu do cabeçalho, ao lado da Lixeira.

**b) Linha de ações da Biblioteca (linhas 401–409).**
- O seletor "Todas as categorias", Importar e Novo dividem uma linha.
- A 360 dp, "Novo" quebra em duas linhas.
- A 130%, "Novo" sai da tela e a linha vira uma área rolável estreita.
- **Proposta:**
  ```
  Row { FilterChip(Modifier.weight(1f, fill = false)) ; Spacer ; IconButton(Importar, Icons.Outlined.FileUpload) ; FilledTonalButton("Novo", maxLines = 1) }
  ```
  Ou então mover Importar para o menu do topo, como fiz no Workspace.

**c) Título (linha 312).**
- A 130%, "Segundo Cérebro" vira "Segundo", porque `maxLines = 1` não tem reticências e os dois ícones disputam o espaço.
- **Proposta:** `overflow = TextOverflow.Ellipsis` e `style = titleLarge` quando `LocalDensity.current.fontScale > 1.15f`.

## 3. Limitações conhecidas

- **Workspace:** a "Próxima ação" vem dos dados reais do projeto, pela visão geral e pelas tarefas. Não há sugestão inventada; sem dados, a tela oferece "Definir".
- **Integrações:** os estados do Codex VERIFIED, PAIRING e BLOCKED na tela completa foram cobertos só pela função pura `codexSetupSteps`, sem captura.
- **Validação física:** não houve teste em aparelho. Teclado real, gesto Voltar do sistema e barras do sistema dependem de aparelho ou emulador.
