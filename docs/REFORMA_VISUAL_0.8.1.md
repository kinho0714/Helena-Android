# Reforma visual · laCreme 0.8.1

18/12/2026 · Android 53 (variante localPreview) · base 0.8.0 (52)

Esta rodada mexe só em apresentação e nas três interações pedidas. Não mudam assinatura, IDs, perfis, armazenamento, consentimentos, limites de uso, seleção de IA, mecanismos de execução nem migrações. Os testes funcionais e físicos acumulados (0.7.x e 0.8.0) continuam **PENDENTES**. Nenhum teste físico foi marcado como aprovado.

## Identidade "Ameixa & Creme"

- **Noite de ameixa** em camadas (`Night` 0F0C13 → `Panel` 18141E → `Raised` 211B29 → `Selected` 2C2437), **lavanda** C6A4F2 como cor principal e **creme** F1D3A8 como terceira cor. O creme fica para sugestões, custos e avisos.
- Títulos serifados e corpo sem serifa. Contraste do texto principal sobre o fundo acima de 12:1; texto de apoio (`Muted` BDB1CC) acima de 9:1.
- Sem desfoque contínuo. As animações são curtas (até 900 ms, só na entrada do grafo) e respeitam a configuração do Android para remover animações (`ANIMATOR_DURATION_SCALE = 0`).

### Componentes compartilhados

Os componentes ficam em `LaCremeComponents.kt`:

| Componente | Função |
|---|---|
| `LaCremePageTitle` | título da página |
| `LaCremeGroupHeader` / `LaCremeGroup` / `LaCremeRow` / `LaCremeDivider` | lista agrupada no padrão do Android |
| `LaCremePrimaryAction` | ação principal |
| `LaCremeEmpty` | estado vazio com próxima ação |
| `LaCremeProgress` | progresso. Fica indeterminado quando falta a fração, para não inventar zero |
| `LaCremeSegments` | seletor de seções |
| `LaCremeSearchField` | busca |
| `LaCremeDetail` | rótulo e valor. Um valor desconhecido aparece como "Não informado" |
| `LaCremeNotice` | aviso que quebra linha sem cobrir a ação |
| `plural()` | substitui "projeto(s)" por "1 projeto" ou "3 projetos" |

## Pedido 1 · Grafo global vivo

**Arquivos:**
- `BrainAtlasLayout.kt` (layout)
- `BrainAtlas.kt` (tela)
- `BrainScreen.kt` (integração)
- `BrainAtlas081Test.kt` (teste)

### O que acontece ao abrir

- A aba Grafo abre em **Tudo**, já enquadrando todo o conteúdo carregado pela tela, sem escolher nó.
- "Abrir no grafo" numa nota abre em **Foco** (o nó e vizinhos até dois saltos, sem o limite antigo de 12). O chip **Tudo** volta ao geral.
- Os filtros (categorias e sugestões) ficam guardados na tela. Cada modo tem a sua câmera (`AtlasMemory.cameras`), então alternar não perde o zoom.

### Como os dados são agrupados

- **Núcleos.**
  - Cada projeto com relações vira um núcleo com o título real do projeto (ex.: Cyberfield).
  - Cada nó vai para o projeto mais próximo pelas relações confirmadas (busca em largura a partir de vários projetos).
  - Componentes sem projeto viram núcleos com o título do nó mais conectado.
  - O raio cresce com o conteúdo.
- **Sem conexões.** Os nós sem relação ficam numa região própria, de contorno tracejado.
- **Grupo e item são distintos.** O rótulo do núcleo mostra "N itens"; o item não tem contagem. A legenda explica.

### Zoom e rótulos

- **Na vista geral:** discos dos núcleos, títulos legíveis em pílulas e ligações agregadas entre núcleos (espessura pela quantidade de relações).
- **Ampliando:** primeiro aparecem os **subtemas** (setores por categoria, com contagem); depois, as relações individuais e os títulos dos itens.
- Todos os rótulos passam por prevenção de sobreposição, com prioridade para os maiores.

### Interação

- **Toque num nó:**
  - destaca a vizinhança e esmaece o resto;
  - abre um painel com título completo, categoria, núcleo, número de relações e origem (documento ou origem do nó);
  - o painel tem **Abrir conteúdo** e **Focar aqui**.
- **Toque num núcleo distante** aproxima a câmera.
- **Gestos e botões:**
  - pinça e arraste;
  - toque duplo ou o botão de centralizar mostram tudo;
  - tela cheia (Voltar sai dela).
- **Busca:** a lupa busca por título e foca o resultado com animação.
- **Lista acessível:** o botão de lista mostra os itens agrupados por núcleo, com alvos de 48 dp. O Canvas também tem uma descrição para o TalkBack.

### Animação

- Uma **entrada curta**: os nós saem do centro do núcleo e as ligações aparecem. A posição é estável, porque o layout é determinístico.
- Quando surge conhecimento novo, **só o que mudou anima**. Os nós que já existiam no mesmo núcleo ficam parados.

### Sugestões

- Propostas de relação ainda não aprovadas aparecem como linha **pontilhada creme** com a legenda "Sugestão N".
- Elas aproximam levemente os nós dentro do núcleo.
- A legenda leva à Revisão. "Ocultar sugestões" fica na legenda e nos filtros.
- Nada é gravado. As sugestões não entram nos vizinhos destacados nem nos fatos.

### Desempenho no A14

- O layout roda em `Dispatchers.Default`, com cache LRU de 6 entradas por dados e escopo.
- Sem simulação contínua e sem força quadrática:
  - o relaxamento usa só as arestas (6 passos);
  - a separação usa uma grade espacial;
  - o empacotamento é em espiral.
- A tela usa um único Canvas (nenhum composable por nó), com culling fora da tela e no máximo 140 títulos por quadro.
- Nada anima depois da entrada.

### Demonstrações

- Os renders `docs/renders_0.8.1/grafo_*` usam grafos fictícios em memória (`demoBrainGraph`) com 0, 1, 85 e 1.000 nós. Nada é gravado na instalação.
- O teste `BrainAtlas081Test` verifica:
  - os núcleos não se sobrepõem;
  - a região "Sem conexões" existe;
  - o layout é determinístico;
  - 1.000 nós ficam abaixo de 3 s na JVM do teste;
  - o foco não tem o limite de 12;
  - sugestões nunca viram fatos;
  - os itens escondidos pelo filtro são contados.

### Limites

- Não há tags no modelo de dados (`BrainNode` não tem campo de tags). O agrupamento usa projeto, relações aprovadas e categoria.
- O grafo mostra o mesmo conjunto que o Segundo Cérebro já carrega (`store.load()`). Não há acesso novo.
- O destaque da vizinhança considera só relações confirmadas.

## Pedido 2 · Helena na barra sempre abre conversa nova

**Arquivos:** `HelenaChat.kt` (`startFreshChat`, `freshConversation`, `keepFreshDraft`, registro na primeira mensagem dentro de `save`), `MainActivity.kt` (toque na barra e "Nova conversa" do histórico) e `LaCremeShell.kt` (texto acessível "Abrir nova conversa").

### Toque na barra

- O toque em Helena na barra é tratado à parte de `navigateTo`. Vale também quando Helena já está selecionada.
- O composer abre vazio **no espaço ativo**. Não herda mensagens, rascunho ou o consentimento temporário de memória para API (`space-consent` é lido por conversa).

### Quando a conversa ganha registro

- A conversa nova **não cria registro**. Ela entra no histórico só na primeira mensagem real.
- Se a pessoa sai com texto digitado, o rascunho é conteúdo real: a conversa ganha registro com o título do rascunho.
- Toques repetidos não acumulam conversas vazias. Ao criar outra nova, o rascunho órfão anterior (que nunca teve conteúdo) é limpo.

### Geração em andamento

- Com a Helena respondendo, nada muda: a resposta fica na conversa de origem.
- Aparece uma mensagem curta explicando o motivo.

### Restauração e aberturas por ID

- Nada roda em `onResume`. A restauração (ícone, recentes, desbloqueio, recriação do processo) usa o estado salvo.
- A conversa nova sem registro também é restaurada (chave `threads:<espaço>:fresh`).
- Histórico, resultados, notificações e "Continuar" de Hoje seguem abrindo a conversa pelo ID, como na 0.8.0. A conversa apagada continua explicada pelo diálogo "Registro não encontrado".

**Limite.** Anexos de mídia pendentes pertencem ao fluxo de imagem/vídeo (`ImageVideoJob`), não à conversa. Eles continuam no controle de mídia, que só aparece quando existe tarefa.

## Pedido 3 · Histórico por gesto

**Arquivo:** `HistoryDrawer.kt` (`DrawerGesture`, `Modifier.historySwipe`, `ConversationDrawer`, `HistoryContent`), aplicado à área de mensagens e ao estado vazio em `HelenaChatScreen.kt`.

### Abrir

- Arrastar da esquerda para a direita na conversa (vazia ou com mensagens) abre a **mesma** gaveta do ☰, seguindo o dedo.
- Ao soltar, a decisão leva em conta:
  - a distância (mais de 38% da largura da gaveta);
  - a velocidade (mais de 900 px/s abre; menos de −400 px/s cancela).

### Fechar

- Arrastar a gaveta de volta (fecha abaixo de 60%).
- Tocar fora.
- Voltar.

### Convivência com outros gestos

- O gesto fica no passe *Main* do pai: rolagem vertical, seleção de texto, carrosséis e campos que consomem o movimento vencem.
- Ele só assume depois do *touch slop*, com movimento horizontal pelo menos 1,4 vez maior que o vertical.
- Ele desiste:
  - em toque longo (seleção);
  - com dois dedos;
  - quando um filho consumiu o movimento.
- O composer e a barra superior ficam fora da área do gesto.
- Ele fica desligado com Mais, Configurações, Atividade ou Laboratório abertos.
- A borda de Voltar do Android continua com o sistema, porque o sistema recebe o toque antes do app. Na navegação de três botões, o gesto pode começar em qualquer ponto da conversa.

### Conteúdo da gaveta

- Sem os quatro destinos, que ficam só na barra.
- Botão **Nova conversa** no topo.
- **Espaço** ativo, com Trocar.
- Busca.
- Conversas agrupadas por data: Hoje, Ontem, Últimos 7 dias, Últimos 30 dias, Mais antigas.
- Conversas com o mesmo nome mostram a data da última atualização.
- **Outros espaços**, com a contagem de conversas.
- "Renomear, arquivar ou excluir conversas", que abre o gerenciador já existente.

## Mapa de destinos · antes → depois

| Antes (0.8.0) | Depois (0.8.1) | Prova de alcance |
|---|---|---|
| Gaveta: Helena, Hoje, Abas, Mais | Só na barra inferior | A barra fica sempre visível fora do teclado e do navegador expandido |
| Gaveta: engrenagem Configurações | Mais → Preferências → Configurações | Linha fixa no fim de Mais |
| Mais: grade de 12 cartões | Listas: Trabalho, Conhecimento, Inteligência, Preferências | Os mesmos callbacks de `LaCremeTargets` |
| Mais: Abas | Barra inferior → Abas | Já existia |
| Mais: Revisão da memória | Segundo Cérebro → Revisão (e Hoje, quando algo espera) | `openMemoryReview` inalterado |
| Mais: Escritório | Mais → Trabalho → **Equipe** | Mesmo painel (`OfficePanel`) |
| Mais: Tarefas / Atividades | Trabalho → Tarefas da equipe / Atividade | Os dois continuam |
| Configurações: Segundo Cérebro, Revisão, Funcionários, Tarefas, Laboratório | Ficam em Mais | Configurações guarda só preferências: Inteligência, Modelos locais, Genesis, Atividade e notificações, Backup, Sobre |
| Segundo Cérebro: Visão geral (cartão grande) | Biblioteca (busca, Importar, Novo, Recentes) + Organização (números, órfãos, duplicatas, Sugerir relações) | Seções Biblioteca · Grafo · Revisão · Organização · Histórico |
| Grafo: "Escolher nó", 12 vizinhos, "Mais conexões" | Grafo global (Tudo) + Foco + busca + lista | Ver pedido 1 |
| Revisão vazia com filtros e lotes | "Tudo revisado"; Divergências e Versões só quando existem; lotes só com mais de um | Versões alcançáveis pelo botão do vazio |
| Hoje: cartão "A próxima mensagem vai para" | Linha compacta "Espaço · Conversa / executor" com Trocar | Toque abre a conversa |
| Hoje: atalhos Chat da Helena / Abas no rodapé | Removidos (barra inferior) | — |
| Abas: faixa horizontal de abas | Conta + domínio da aba atual, contador que abre o seletor, Nova aba | O seletor lista todas, com conta e domínio |
| Backup: diálogo | Página própria: Criar cópia / Restaurar, escopo expansível, aviso de privacidade, prévia antes de mesclar | Mesmos callbacks |
| Atividades: Selecionar/Limpar/Concluídas/Canceladas na tela, "Excluir registro" em cada cartão | Menu ⋮ (Selecionar registros, Limpar concluídas/canceladas/tudo) | A exclusão individual fica no modo de seleção |
| Inteligência: lista longa | Quem responde (Configurar/Indisponível), Custos, No aparelho | Os mesmos interruptores e o consentimento pago |
| Genesis: "Carregar Genesis 1.0" e "Importar" soltos | Importar módulos / Restaurar Genesis 1.0 em lista; módulos em lista com estado humano | Mesmo ZIP incluído |

## Cobertura por tela

| Tela | Situação | Render |
|---|---|---|
| Barra inferior | tom lavanda no destino, texto acessível da Helena | — |
| Helena (chat) | autoria discreta, duração em Detalhes, seletor "Próxima resposta: … ▾", gesto | não renderizada (precisa de `AccountBrowser` real) |
| Histórico (gaveta) | refeita | `depois_06_historico` / `antes_04_gaveta` |
| Hoje | refeita | `depois_03_hoje`, `depois_04_hoje_vazio` / `antes_03_hoje` |
| Abas | cabeçalho e seletor | não renderizada (WebView) |
| Mais | refeita | `depois_01_mais`, `depois_05_mais_fonte_150` / `antes_01_mais` |
| Configurações | refeita | `depois_02_configuracoes` / `antes_02_configuracoes` |
| Segundo Cérebro | seções, Biblioteca, Organização, estados de carga | — |
| Grafo | novo | `grafo_01` … `grafo_08` |
| Revisão | vazio "Tudo revisado" | `depois_07_revisao_vazia` |
| Inteligência | três blocos | — |
| Modelos locais | título e texto | — |
| Laboratório | textos | — |
| Genesis | listas | — |
| Backup | página própria | — |
| Atividade | título único, menu de limpeza | — |
| Fluxos | linha do tempo vertical, etapa atual expandida | — |
| Equipe, Integrações, Skills, Terminal | nome "Equipe", plurais, tema novo | — |
| Workspace, Tarefas, Downloads, diálogos | tema novo (cores, superfícies, formas) | — |

O que não pôde ser renderizado no Robolectric fica listado em `docs/PENDENCIAS_0.8.1.md`.
