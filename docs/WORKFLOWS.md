# Fluxos inteligentes · 0.7.9

Um fluxo é uma sequência linear (1 a 8 etapas) de skills que já existem, salva dentro de um projeto do Workspace. Ele não ganha permissões próprias: cada etapa passa pelo Skills Engine (prévia, alcance aprovado no projeto, consentimento da conversa) e etapas que saem do aparelho esperam a sua aprovação. Saídas de etapas são dados: nunca viram comandos, nunca concedem permissões e nunca ativam skills.

## Onde fica

- **Workspace → (projeto) → Fluxos** (botão no cabeçalho ou linha "N fluxos" no Resumo). Tela própria em roxo escuro; voltar por gesto, botão ou navegação de 3 botões.
- **Chat**: menu **+ → Executar fluxo** e sugestão da Helena ("ver prévia do fluxo …") quando o texto pede algo que um fluxo salvo faz. A sugestão só abre a prévia.
- **Terminal**: `fluxos`, `fluxo iniciar ID`, `fluxo status ID`, `fluxo retomar ID`, `fluxo cancelar ID` (docs/TERMINAL.md).
- **Resultados** e **Tarefas** do projeto listam as execuções de fluxo junto das tarefas e das execuções de skills.

## Modelos da laCreme

Os dois modelos usam o mesmo mecanismo dos fluxos criados por você. **Usar modelo** abre o editor com uma cópia; você pode mudar nome e ordem antes de salvar.

| Modelo | Etapas | Resultado |
|---|---|---|
| Preparar atualização do projeto | 1. `lacreme.resumir_projeto` no aparelho → 2. `lacreme.revisar_pendencias` no aparelho → 3. `lacreme.briefing_zeric` pela aba vinculada (envio manual) | Resposta do zEric, com acesso às etapas anteriores |
| Revisão offline do projeto | 1. resumo no aparelho → 2. pendências no aparelho | Saída consolidada. Nada sai do celular |

No modelo principal, o briefing recebe como **dados**: o resumo (sem a memória), a identificação das fontes aprovadas, as tarefas registradas e as sugestões (em seções separadas). O pedido é texto editável.

## Editor

- Nome (até 60 caracteres), etapas (adicionar, mover para cima/baixo, remover), executor por etapa (só os permitidos pela skill), entradas de texto e mapeamento de entradas de dados para "Saída da etapa N · campo".
- Cada etapa mostra as saídas que produz e onde elas são usadas ("resumo → etapa 3 (resumo)").
- Resultado final: consolidado de todas as etapas ou o da última etapa com acesso às anteriores.
- Gatilho opcional: **Sugerir quando uma tarefa deste projeto for concluída**.
- Duplicar, desativar/reativar e remover (remoção recusada enquanto houver execução em aberto). Cada gravação aumenta a **revisão**; execuções já iniciadas usam a cópia estável da revisão com que começaram.

### Validação

Bloqueia salvar ou iniciar, com explicação em português:

- fluxo de outro projeto; nome vazio, repetido ou com credencial; zero ou mais de 8 etapas; etapa duplicada;
- skill removida; executor não permitido; entrada desconhecida; texto acima do limite, com credencial ou citando outro projeto;
- referência à própria etapa (circular), a uma etapa futura ou removida, a uma saída que a etapa de origem não produz;
- saída mapeada para entrada de texto (só entradas `(dados)` recebem saídas);
- entrada obrigatória vazia.

Avisos (não bloqueiam): versão da skill mudou (o editor atualiza ao salvar), saída com memória indo para etapa externa (só sai com consentimento da conversa), etapa externa que pedirá aprovação. Falta de ativação de skill aparece com o botão **Ativar**, que abre o mesmo diálogo de alcance da aba Skills: a ativação é sempre escolha explícita sua.

## Execução

Estados da execução: Em andamento, Aguardando aprovação, Aguardando resposta, Pausado, Erro, Conferência necessária, Cancelado, Concluído. Cada etapa mostra o seu: Na fila, Preparando, Aguardando aprovação, Em execução, Aguardando resposta, Concluída, Falhou, Refazer (entrada mudou), Conferir envio, Cancelada, Interrompida.

- Etapas locais rodam em sequência. Cada uma é preparada e confirmada pelo SkillRunner existente, com um ID reservado e gravado **antes** do efeito.
- Etapa externa: o fluxo para e mostra **projeto, destino, executor, autorizações da skill, trechos incluídos (com caixa para retirar) e o texto exato** que será compartilhado. O pedido pode ser editado. **Aprovar** confere que o texto preparado é idêntico ao da prévia (hash); se os dados mudaram, nada é enviado e a prévia é refeita. **Recusar** cancela sem enviar nada.
- Briefing do zEric: aprovar cria a tarefa assistida do escritório. Você abre a aba, envia manualmente e registra a resposta na tarefa. O fluxo fica em **Aguardando resposta**; você pode sair, trocar de projeto ou fechar o app.
- Ao registrar a resposta (uma vez), a tarefa fica 1/1, o fluxo 3/3 e o resultado final é entregue uma única vez na conversa de origem (ID estável `workflow:<id>`). Se a conversa não existe mais, o resultado fica em Workspace → Resultados e a tela avisa.
- **Pausar entre etapas**, **Continuar**, **Repetir etapa N** (só a que falhou), **Conferir saída** de cada etapa, **Alterar** um texto de entrada desta execução e **Cancelar fluxo** (com confirmação e explicação do que já saiu do aparelho).
- Alterar uma entrada de etapa concluída marca ela e as dependentes como "Refazer" e pausa; ao continuar, elas são refeitas e a etapa externa pede nova revisão. Etapas já enviadas não mudam.
- Ao continuar, a laCreme confere de novo: projeto, skill, **versão congelada** e alcance aprovado. Revogação ou versão nova bloqueiam com explicação e nada é executado.

## Falhas, espera e recursos

- 503, 429, sem rede, pausa térmica e pausa por memória aparecem com o nome da causa. O horário de nova tentativa indicado pelo provedor é respeitado (Continuar fica indisponível até lá). Nenhum outro provedor é usado automaticamente.
- O consentimento de envio é o da conversa de origem. Sem ele, trechos com memória ficam travados fora do texto enviado.

## Recuperação

- Ao reabrir o app, execuções que estavam andando viram **Pausado** (nada é retomado nem reenviado sozinho) e cada etapa é reconciliada pelo ID com o registro de skills e com as tarefas do escritório.
- Etapa local interrompida: Continuar repete só ela.
- Briefing interrompido antes de criar a tarefa: "é seguro repetir". Tarefa criada mas não registrada: reencontrada pelo texto e o fluxo volta a "Aguardando resposta". Duas tarefas possíveis, tarefa apagada ou envio por API incerto: **Conferência necessária**, onde você escolhe a tarefa certa ou declara "Nada foi enviado".
- Retorno tardio depois do cancelamento fica registrado na tarefa e em Skills, com aviso no fluxo; o fluxo cancelado não volta.
- Toque duplo, entrega repetida de eventos e telas desatualizadas não duplicam efeitos: cada ação leva a **versão** da execução vista na tela.

## Gatilho por evento

Conclusão de uma tarefa no mesmo projeto cria só uma **sugestão pendente** em Fluxos ("Ver prévia" ou "Descartar"). Deduplicada por evento e fluxo. Tarefas criadas por qualquer fluxo não disparam fluxos (sem autodisparo ou cadeias). Na primeira leitura do app, tarefas já concluídas entram como linha de base; tarefas concluídas antes de você ligar o gatilho também não geram sugestão. Após restaurar backup, os gatilhos ficam desligados até você reativar. Nada começa sem confirmação.

## Dados, limites e backup

- Arquivos em `files/workflows/`: `definitions-v1.json` (formato `lacreme-workflows` v1), `runs-v1.json` e `events-v1.json`, gravados de forma atômica a cada transição.
- Limites: 40 fluxos, 8 etapas, 60 execuções concluídas guardadas (as abertas nunca são descartadas), 6.000 caracteres por saída, 12.000 no resultado final, 3.000 por dado passado entre etapas, registro de 30 linhas por execução. Textos com aparência de credencial são omitidos.
- **Backup versão 5** (`workflows/definitions.json`) só quando há fluxos; sem fluxos o arquivo continua versão 4. A laCreme lê as versões 1 a 5. Ao restaurar: projetos remapeados pelo vínculo, fluxos de projetos ausentes ignorados, fluxo local mais novo mantido, **gatilhos desligados**, nenhuma execução criada ou retomada. Execuções, sugestões e autorizações não entram no backup.

## Extensões 0.7.9

Fluxos lineares da 0.7.8 continuam iguais (mesmo formato, mesmas execuções). As extensões são opcionais por etapa e foram validadas em testes separados (`Workflows079Test`).

### Etapa de ferramenta MCP

- **+ Etapa → Ferramenta MCP** lista só ferramentas verificadas e ativas neste projeto. Parâmetros recebem texto fixo ou a saída de uma etapa anterior (mapeamento como nas skills). Saídas tipadas (`resultado` + campos da saída estruturada, ex.: `palavras`) podem ser usadas pelas etapas seguintes.
- O fluxo guarda servidor, ferramenta e **contrato** (hash do esquema). Mudou o contrato, o servidor foi revogado ou desativado no projeto: a validação bloqueia com o motivo.
- Na execução a etapa sempre para em **Aprovação da chamada** com destino e JSON exato. O ID da chamada é gravado **antes** do envio; o resultado é gravado logo depois. Detalhes, falhas e conferência: docs/MCP.md.
- Recusar a chamada cancela o fluxo sem nenhum `tools/call`.

### Condição

Qualquer etapa pode ter **Rodar só se…** sobre uma etapa anterior: o **estado** dela (concluída, pulada, falhou) ou um **campo tipado** da saída, com `=`, `≠`, `>`, `≥`, `<`, `≤` (números), `contém`, `vazio`, `preenchido`. Condição falsa → etapa **Pulada** (com o motivo, conta no progresso). Quem usa a saída de uma etapa pulada recebe a entrada vazia; se ela for obrigatória, a etapa para e explica. Ponha a mesma condição nas etapas seguintes quando quiser pular o trecho inteiro. Condições entram na detecção de ciclos.

### Dois ramos locais com junção

- Marque etapas como **Ramo A** ou **Ramo B** e adicione **+ Etapa → Juntar ramos** depois delas. Modelo pronto: *Revisão em dois ramos* (A: resumo; B: pendências; junção).
- Ramos não se enxergam: uma etapa do ramo B não usa saída do ramo A; use a saída depois da junção. Só etapas locais podem ficar em ramos.
- **Inferência serializada**: os ramos são lógicos — o motor roda uma etapa por vez, então o aparelho nunca processa dois modelos ao mesmo tempo.
- Cada ramo tem seu ponto de retomada: se o ramo A falha, o ramo B termina; **Continuar** refaz só a etapa que falhou e a junção. Pausa térmica, falta de memória ou rede param **os dois** ramos.

### Agendamento por horário

**Gatilho → Agendado (HH:mm)**. No horário, a laCreme cria **uma sugestão** (nunca inicia sozinha), deduplicada por dia e horário. A verificação roda a cada minuto com o app aberto; se o Android atrasou (app fechado, economia de bateria), a sugestão diz "verificado N min depois". Mudar o fluxo depois do horário não gera sugestão retroativa. Restaurar backup desliga o gatilho.

## Arquitetura

- `Workflows.kt`: definição versionada, catálogo de saídas, modelos, editor puro e validação.
- `WorkflowEngine.kt`: motor sem Android, com um único `Mutex`, porta de efeitos (`WorkflowPort`) e reconciliação.
- `WorkflowRunner.kt`: ponte Android no ViewModel da Helena (usa `SkillRunner.prepare/confirmAndStart/cancel/discard`, tarefas do `HelenaOrchestrator` e o chat).
- `WorkflowsScreen.kt`: telas Compose (início, editor, prévia e execução).
- Terminal (`Terminal.kt`, `TerminalController.kt`, `TerminalScreen.kt`) e chat (`HelenaChatScreen.kt`) chamam o mesmo runner. Não há fila paralela nem cópia de execuções: o fluxo referencia execuções de skills e tarefas por ID.
- 0.7.9: `Mcp.kt`, `Integrations.kt`, `IntegrationsRunner.kt` e `AgentBridge.kt` (CLI) alimentam a etapa MCP pela `WorkflowPort` (`tool`, `callTool`, `abortTool`). Propostas da CLI iniciam fluxos pelo mesmo `WorkflowRunner.startNow` (origem CLI).
