# Personal OS · 0.8.0

O Personal OS é uma camada de continuidade sobre o que a laCreme já tinha. Não cria executor, não duplica resultados e não executa nada sozinho. Ele lê os registros existentes (projetos, conversas, tarefas do escritório, execuções de fluxos e de skills, propostas da CLI e sugestões de fluxo) e aponta para o registro real **pelo mesmo ID** usado em Hoje, Escritório, chat, Terminal e Workspace.

## Onde fica

| Acesso | Caminho exato |
|---|---|
| Hoje | Barra inferior → **Hoje** (entre Helena e Abas). Também em ☰ (menu lateral) → **Hoje** e em Helena → botão de ajustes (Opções da Helena) → **Hoje** |
| Atalho no chat vazio | Helena (conversa sem mensagens) → cartão “N item(ns) precisam de você” ou “Onde parei?” |
| Perguntas | Digite no chat: “Onde parei?”, “O que precisa de mim?”, “Qual é o próximo passo?” (com ou sem “em Aurora”) |
| Chat geral e Abas | Continuam diretos na barra inferior; em Hoje também por **Chat da Helena** e **Abas** |

O ponto vermelho-pêssego sobre **Hoje** na barra indica que algo do espaço ativo espera você.

## Tela Hoje

1. **Escopo**: o projeto ativo (padrão) ou **Geral · todos**. No geral, cada item mostra a origem (pílula com o nome do projeto ou “Geral”) e o conteúdo nunca é misturado. As conversas listadas no geral são só as do contexto geral. A escolha fica salva.
2. **Destino da próxima mensagem**: espaço, conversa e executor (modo da Helena, com o modelo local quando ativo). Se a Helena estiver respondendo, o cartão avisa que trocar de espaço está bloqueado.
3. **Precisa de você** primeiro, nesta ordem: conferência de envio incerto, aprovação, envio manual, proposta da CLI, falha, interrupção, sugestão de fluxo.
4. **Em andamento** (o que anda sozinho), **Resultados recentes** (7 dias), **Conversas recentes**, **Próxima ação** registrada no resumo do projeto.
5. **Perguntar à Helena (local)**: as três perguntas, respondidas sem provedor.
6. Vazio: diz como começar (pedido à Helena, *Resumir projeto* em Workspace → Skills, modelo em Workspace → Fluxos).

### O que cada item abre (ponto de retomada)

| Item | Abre |
|---|---|
| Fluxo | Projeto do fluxo → Workspace → Fluxos → a execução (aprovação, conferência, retomada) |
| Tarefa | Painel de Tarefas com a tarefa selecionada (envio manual, registrar retorno) |
| Skill | Projeto da execução → Workspace → diálogo da execução |
| Proposta da CLI | Projeto → Workspace → Integrações (Aprovar/Recusar) |
| Sugestão de fluxo | Projeto → Workspace → Fluxos → prévia (só a prévia; nada inicia) |
| Conversa | Projeto e conversa de origem no chat |

Um fluxo que espera uma tarefa do escritório aparece **uma vez**, como fluxo, herdando o que a tarefa pede (plano a aprovar, envio manual, conferência, falha). A tarefa e as execuções de skill criadas pelo fluxo não aparecem de novo.

### Troca de espaço explícita

Abrir um item de outro projeto troca o espaço, com o motivo exibido quando não é possível (Helena respondendo, importação em curso). Antes, a troca era ignorada em silêncio. Os IDs de projeto, conversa, execução e tarefa ficam nos registros e no último destino salvo (`helena_os/last-ref`); a rotação não recria a Activity (`configChanges`) e, após recriar o processo, o projeto e a conversa ativos são restaurados pelas preferências existentes.

Se o registro sumiu (apagado, cancelado, restaurado sem ele, projeto removido), aparece **Registro não encontrado** com a explicação e três destinos: Ver Hoje, Abrir o projeto (se ainda existir) e Conversa atual. Nada é criado no lugar.

## Perguntas de continuidade

Reconhecidas antes da memória e dos provedores (`personalQuestion`). A resposta é gravada como resposta local da Helena, com o rótulo **Ferramenta · Personal OS · registros locais** e fontes clicáveis.

- **Onde parei?**: “Registrado em X” (última conversa, itens com estado e horário, próxima ação registrada) e, separado, “Sugestão (regra da laCreme, não é registro)”.
- **O que precisa de mim?**: lista do que espera você, com origem no geral. Nada é aprovado ou enviado pela resposta.
- **Qual é o próximo passo?**: a pendência mais urgente, a próxima ação registrada, o que está em andamento e uma sugestão por regra (conferir envio incerto antes de repetir, resolver o que está parado, seguir a próxima ação).

Regras:
- Usa só os registros do espaço resolvido. “Aurora” não pega “Aurora II” (nome exato vence; prefixo só quando único).
- No geral, com atividade em mais de um espaço, pede para escolher. Os botões de espaço abrem o projeto e respondem de novo à mesma pergunta, só com os registros dele.
- Espaço inexistente: “Não encontrei… Nada foi inventado”, com os espaços disponíveis.
- Sem registros: diz que não há e como começar. Nunca inventa progresso.
- Não precisa de API, rede nem modelo local.

## Agendamento

Os horários diários dos fluxos continuam como **sugestão** (nunca início). Agora:
- A ocorrência mais recente perdida com o app fechado (por exemplo, ontem às 08:30 e o app aberto hoje às 07:00) gera **uma** sugestão com o atraso real (“verificado 22 h 30 min depois”).
- A ocorrência nova substitui a antiga ainda não aberta (sem acumular) e a antiga fica marcada como tratada.
- Ocorrências e decisões ficam em `workflows/events.json`; reabrir não duplica.
- O laço de verificação só roda com o app visível. Ao voltar ao app (recentes, tela bloqueada, recriação), a laCreme reconcilia retornos e horários uma vez.
- Sem WorkManager, sem notificação nova, sem execução, abertura de aba, envio ou modelo em segundo plano. A sugestão mostra o horário previsto, o atraso e a restrição.

## Arquivos

| Arquivo | Papel |
|---|---|
| `PersonalOs.kt` | Núcleo puro: itens, prioridade, escopo, perguntas, respostas e IDs (`OsRef`) |
| `PersonalOsRunner.kt` | Junta os registros fora da thread principal, com atraso de 300 ms, e verifica se o destino existe |
| `TodayScreen.kt` | Tela Hoje no estilo atual |
| `HelenaChat.kt` | `switchSpace`, `personalThreads`, `personalProjects`, horário por conversa (`updated`) |
| `HelenaTools.kt` | `ChatSource.ref` e `chatSourceValid` (fontes de registro e de memória) |
| `WorkflowEngine.kt` / `WorkflowRunner.kt` | Ocorrência perdida, laço só em primeiro plano, `resume()` |
| `MainActivity.kt` | Destino Hoje, abertura por ID, perguntas no chat, ciclo de vida |

## Limites

- A reformulação visual é outra rodada (ver MAPA_VISUAL_0.8.0.md).
- Hoje lista até 8 itens por grupo, 5 resultados e 3 conversas.
- Conversas antigas sem horário aparecem como “sem horário registrado” até a próxima mensagem.
- Sugestões por regra são fixas e ditas como regra, nunca atribuídas a um modelo.
