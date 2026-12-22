# Terminal · 0.7.9

O Terminal é uma linha de comandos internos em português, ligada ao projeto aberto no Workspace (**Trabalhar em um projeto → Terminal**). Ele não é um shell. Cada comando é uma operação tipada da laCreme, com uma lista fechada, e nenhum texto digitado chega a shell Android, `Runtime.exec`, `ProcessBuilder`, scripts, WebView ou interpretadores. Um teste automatizado (`terminalSourcesNeverReachShellProcessesOrWebView`) verifica isso nos arquivos do Terminal.

## Acesso e escopo

- O Terminal abre no projeto ativo do Workspace. Sem projeto, mostra a lista de espaços para escolher. O cabeçalho mostra o projeto, o executor e o estado da autorização.
- No primeiro acesso a cada projeto, o cartão de escopo explica o que pode ser lido e pede **Autorizar nesta sessão** ou **Agora não**. Nada é lido antes disso.
- Escopo de leitura (somente neste aparelho e somente deste projeto): resumo e próxima ação, arquivos vinculados, memória aprovada do espaço, skills ativas, tarefas e resultados.
- A autorização vale por projeto e por sessão do app. Ela pode ser revogada no menu ⋮. Depois de reiniciar o app, é preciso autorizar de novo. Autorizações nunca são restauradas de backup.
- Trocar de projeto não herda a autorização, o texto digitado, a saída nem o histórico. Cada espaço tem os seus.
- Se o projeto for removido, leituras e execuções são bloqueadas com "O projeto não existe mais. Escolha outro espaço; nada foi lido."

## Gramática

```
comando [argumento] [campo="valor"] ...
```

- Um comando por vez. Encadeamento é recusado: `;` `|` `&` `>` `<` `` ` `` `$` `\` e quebras de linha fora das aspas.
- Texto livre vai entre aspas. São aceitas as aspas retas e as curvas do teclado do Android (`"…"`, `“…”`, `„…”`, `«…»`).
- Campos: `nome="valor"`, com nome em minúsculas (`a-z`, `0-9`, `_`, até 32 caracteres).
- Os nomes dos comandos aceitam maiúsculas e acentos alternativos (`memória`, `histórico`). Erros de digitação próximos recebem sugestão ("Você quis dizer …?").
- Caminhos e endereços (`/sdcard/…`, `~`, `../`, `C:`, `file:`, `content:`, `http:`) são recusados. Os arquivos são escolhidos pelo nome, dentro da lista do projeto.
- Os IDs de execução aceitam os 8 primeiros caracteres mostrados na tela ou o ID completo, sempre dentro do projeto atual.
- Entradas com aparência de senha, token ou chave são recusadas e não entram no histórico nem na saída.

## Comandos

| Comando | Uso | Faz | Exemplo |
|---|---|---|---|
| `ajuda` | `ajuda [comando]` (aliases `?`, `help`) | Lista de comandos, limites e permissões. Com um nome, mostra detalhes. | `ajuda executar` |
| `projeto` | `projeto` | Resumo, próxima ação e números do espaço. | `projeto` |
| `arquivos` | `arquivos ["filtro"]` | Somente arquivos vinculados a este projeto. Toque para abrir. | `arquivos "briefing"` |
| `memoria` | `memoria "termo"` | Busca na memória **aprovada** deste projeto, com a origem. | `memoria "Nebulosa"` |
| `skills` | `skills` | Skills da biblioteca: ID, versão, estado neste projeto, executores e entradas. | `skills` |
| `executar` | `executar ID ["texto"] [campo="valor"] [executor=…]` | Prepara uma skill ativa. Sempre abre a prévia antes. | `executar lacreme.briefing_zeric "Apresente a Aurora"` |
| `tarefas` | `tarefas` | Tarefas do escritório e execuções em aberto deste projeto. | `tarefas` |
| `resultados` | `resultados` | Entregas registradas nas tarefas e nas skills deste projeto. | `resultados` |
| `status` | `status ID` | Estado de uma execução deste projeto. | `status 1a2b3c4d` |
| `cancelar` | `cancelar ID` | Pede o cancelamento, com confirmação. | `cancelar 1a2b3c4d` |
| `limpar` | `limpar` | Limpa só a saída visual. Tarefas, memória, resultados e histórico ficam. | `limpar` |
| `historico` | `historico` (alias `histórico`) | Comandos recentes deste projeto. Tocar preenche, não executa. | `historico` |
| `fluxos` | `fluxos` | 0.7.8 · Fluxos salvos neste projeto (ID, etapas, revisão, bloqueios), execuções em aberto e recentes. | `fluxos` |
| `fluxo` | `fluxo iniciar ID` · `fluxo status ID` · `fluxo retomar ID` · `fluxo cancelar ID` | 0.7.8 · Inicia um fluxo salvo (com prévia), mostra o estado por etapa, retoma do ponto em que parou ou cancela com confirmação. | `fluxo iniciar fluxo.preparar_atualizacao` |
| `agentes` | `agentes` | 0.7.9 · Executores do projeto (local, API autorizada, aba assistida, MCP): origem, disponibilidade **verificada**, se está ativo aqui, dados que saem e destino. | `agentes` |
| `ferramentas` | `ferramentas` | 0.7.9 · Ferramentas MCP dos servidores ativos neste projeto, com destino, parâmetros e o motivo de bloqueio de esquemas não suportados. | `ferramentas` |
| `sugerir` | `sugerir "pedido"` | 0.7.9 · Helena indica quem executaria o pedido e explica a regra (palavras-chave, nunca atribuída ao modelo). Não executa nada. | `sugerir "contar palavras do resumo"` |

Skills nativas: `lacreme.resumir_projeto`, `lacreme.revisar_pendencias` e `lacreme.briefing_zeric`.

### executar

- O texto entre aspas vai para a primeira entrada da skill (por exemplo, `pedido` no briefing do zEric). As demais entradas usam `nome="valor"`.
- `executor=` aceita somente os executores permitidos pela skill. É a mesma lista do diálogo da aba Skills.
- A prévia mostra projeto, executor, destino, entradas, dados compartilhados, avisos e o texto que sairá do aparelho. **Confirmar e executar** ou **Descartar**.
- Ao confirmar, a laCreme verifica de novo o projeto, a autorização, a versão e a ativação da skill, o consentimento da conversa de origem para API e se os dados lidos mudaram. Se algo mudou, a prévia é descartada e nada é executado ("A prévia ficou desatualizada…").
- Toque duplo ou Enter repetido não duplicam a execução: comandos iguais em menos de 1 s são ignorados, e a confirmação de uma mesma prévia só vale uma vez.
- A execução é a mesma em todo o app: o ID aparece igual no Terminal, em Skills, Tarefas e Resultados.
- O briefing do zEric continua assistido: a tarefa vai para o escritório, você copia, abre a aba, envia manualmente e cola a resposta. O Terminal não envia nada sozinho e não troca de provedor.

### fluxo (0.7.8)

- `fluxo iniciar ID` aceita só fluxos **salvos neste projeto** (IDs `fluxo.…`). Modelos (`modelo.…`) precisam ser salvos antes em **Workspace → Fluxos → Usar modelo**. Fluxos de outro projeto não são encontrados.
- O início sempre abre um cartão de prévia: etapas, executores e quais etapas saem do aparelho. **Iniciar fluxo** só inicia; a prévia **não autoriza envio**. Cada etapa externa para e pede aprovação na tela do fluxo, com o texto exato.
- Antes de iniciar, o Terminal confere de novo projeto, autorização da sessão, existência, ativação e revisão do fluxo. Uma execução em aberto por fluxo e projeto: um segundo `iniciar` aponta a execução existente.
- `fluxo status ID` e `fluxo retomar ID` aceitam os 8 primeiros caracteres da execução, sempre no projeto atual. Retomar confere de novo versão e alcance das skills e respeita a espera indicada pelo provedor (429/503).
- `fluxo cancelar ID` pede confirmação e explica o que já saiu do aparelho. Um envio manual feito na aba não é desfeito.
- O Terminal acompanha a execução iniciada por ele e escreve na saída do projeto de origem quando ela muda de estado. O resultado completo fica em Workspace → Fluxos e na conversa de origem.
- Mesma autorização por sessão dos demais comandos: sem **Autorizar nesta sessão**, nada é listado.

### agentes, ferramentas e sugerir (0.7.9)

- São somente leitura e exigem a mesma **Autorizar nesta sessão**. O Terminal **nunca chama** ferramenta MCP: chamadas só existem como etapa de fluxo, com aprovação dos argumentos exatos na tela do fluxo.
- "Pronto" significa verificado por teste (Integrações → Testar). Um servidor configurado e não testado aparece como "não verificado".
- `ferramentas` lista apenas servidores ativos **neste** projeto. Em Aurora II, um servidor ativado só em Aurora não aparece.
- `sugerir` usa a mesma regra da central de Integrações: pedido privado/offline → aparelho; nome de ferramenta ativa citado → MCP; escrita/análise → API pronta, senão aba; padrão → aparelho. A saída sempre diz que é regra da laCreme e que você pode trocar.

### cancelar

- Pede confirmação (**Confirmar cancelamento** ou **Manter**).
- Cancelar localmente não desfaz um envio manual já feito na aba vinculada. A tarefa do escritório continua registrada.

## Estados e retorno assíncrono

- Mudanças de estado (concluída, falhou, cancelada, interrompida, aguardando) aparecem só no projeto de origem, mesmo que você tenha trocado de espaço.
- Pausas são nomeadas com o tipo e o horário de retomada: térmica, memória, provedor indisponível (503) ou limite de uso (429).
- Se o processo for encerrado, a execução volta com o estado real. Se estava em andamento no aparelho, aparece como **interrompida**. Nada é reenviado automaticamente. Para tentar de novo, use a aba Skills.

## Limites

| Item | Limite |
|---|---|
| Entrada | 400 caracteres |
| Termo da memória | 120 caracteres |
| Itens por lista | 20 (o restante é indicado) |
| Saída por comando | 6.000 caracteres |
| Linhas na tela | 160 (as mais antigas saem) |
| Histórico | 40 comandos por projeto |

O histórico fica em `files/terminal/history-v1.json`, só no aparelho, sem credenciais. **Apagar histórico** (menu ⋮) remove o histórico do projeto atual e é separado de `limpar`. O histórico não entra no backup.

## Mensagens de erro

Nenhum erro cria tarefa, prévia ou chamada de API.

| Situação | Mensagem |
|---|---|
| Vazio | Digite um comando. Toque em ajuda para ver a lista. |
| Muito longo | Entrada excessiva: N caracteres. O limite é 400. Resuma o texto entre aspas. |
| Quebra de linha ou encadeamento | Um comando por vez. … |
| Caracteres de controle | A entrada tem caracteres de controle. Digite o comando de novo. |
| Credencial | Remova senhas, códigos ou chaves. O Terminal não aceita credenciais e não guarda esta entrada. |
| Aspas | Aspas incompletas: … |
| Comando desconhecido | Comando desconhecido: “x”. Você quis dizer “y”? Digite ajuda para ver a lista. |
| Argumento a mais | “projeto” não recebe argumentos. Use apenas: projeto. |
| Falta o ID | Informe o ID da execução. Ex.: status 1a2b3c4d. Os IDs aparecem em tarefas e resultados. |
| ID de outro projeto ou inexistente | Nenhuma execução com ID … neste projeto. Veja os IDs em tarefas ou resultados. |
| ID ambíguo | Mais de uma execução começa com …. Use mais caracteres: … |
| Caminho | Use o ID da skill, não um caminho. Digite skills. |
| Sem autorização | Autorize o Terminal em Aurora para ler os dados deste projeto. Nada foi lido. |
| Autorização negada | Autorização negada para Aurora. Toque em Autorizar … Nada foi lido. |
| Projeto removido | O projeto não existe mais. Escolha outro espaço; nada foi lido. |
| Skill inexistente | Skill “x” não existe na biblioteca. Digite skills para ver os IDs. |
| Skill inativa | “Resumir projeto” não está ativa em Aurora. Ative em Workspace → Skills e revise o alcance. |
| Prévia em aberto | Há uma prévia ou um pedido em aberto. Confirme ou descarte antes de executar outra skill. |
| Executor não permitido | “Preparar briefing para zEric” aceita: aparelho. |
| Entrada desconhecida | Entrada desconhecida: x. Esta skill aceita: … |
| Entrada obrigatória | “Preparar briefing para zEric” pede pedido: … Ex.: executar lacreme.briefing_zeric "texto". |

## Interface

- Tela escura em roxo, com cabeçalho (voltar, título, projeto, menu), indicadores de autorização e executor, saída selecionável, prévia em cartão e campo de entrada em pílula.
- Exemplos tocáveis aparecem com o campo vazio e só **preenchem** a entrada. As ações nas linhas de saída (abrir arquivo, abrir tarefa, `status ID`) também só preenchem ou abrem a tela correspondente do projeto.
- **Anterior** e **Seguinte** recuperam comandos do histórico sem executar. **Copiar saída** copia o texto visível. As ações ficam acima do teclado e respeitam navegação por gestos e por 3 botões.
- Resultados de skills aparecem com o cabeçalho de estado e o corpo em Markdown, como no chat.
- Alvos de toque de 48 dp, região de leitura dinâmica (TalkBack anuncia novas linhas), contraste AA no fundo escuro.

## Arquitetura

| Camada | Arquivo | Papel |
|---|---|---|
| Análise | `Terminal.kt` (`tokenizeTerminal`, `parseTerminalCommand`) | Tokens e comandos tipados, sem acesso a dados. |
| Escopo e autorização | `Terminal.kt` (`TerminalSession`, `TerminalWorld`) | Espaço por projeto, autorização, leituras validadas pelo ID do projeto. |
| Execução | `TerminalController.kt` + `SkillRunner` | Efeitos (preparar, confirmar, cancelar, descartar) passam pelo SkillRunner existente. |
| Interface | `TerminalScreen.kt` | Compose sem estado de domínio (`TerminalContent` + `TerminalActions`). |
| Persistência | `TerminalHistoryStore` | Histórico por projeto, gravação atômica. |

Fluxos encadeados ficam para a 0.7.8. CLI, agentes e MCP ficam para a 0.7.9.
