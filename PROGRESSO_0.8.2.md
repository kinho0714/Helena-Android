# PROGRESSO 0.8.2 · Motor Central de Orquestração

Arquivo de retomada. Atualizado ao fim de cada bloco (arquivos, decisões, verificações, próximo passo).

## Base
- Kit `laCreme_0.8.2_Kit_Claude.zip` extraído; `HelenaAndroid/` idêntico à entrega 0.8.1 (diff sem diferenças).
- Base documentada: 349 testes, 3 ignorados; versão localPreview 0.8.1 (53).

## Bloco 1 · Investigação (concluído)
Pontos conferidos no fonte antes de alterar:
- `DelegationPlan.draftDelegation`: instruções só de texto viram **uma** etapa; dependência real só imagem→vídeo.
  `prepareDelegationDispatch` exige etapa sem dependência. Não há como encadear redator→revisor ali.
- `HelenaChat`/`MainActivity` (submit): rotas de ferramenta e API encerram a rodada no primeiro resultado. Mantido:
  a continuidade não vem do chat, vem do motor (abaixo), sem reenviar histórico.
- `HelenaOrchestrator`: fila do escritório (tarefas, aprovação, MANUAL para aba, RETRY por limite, UNCERTAIN após
  queda). Executa API/LOCAL de verdade com registro de uso. A pausa MANUAL da aba assistida é preservada.
- `WorkflowEngine`: já tem execução persistida (`files/workflows/runs-v1.json`), mutex único, ID reservado antes
  de cada efeito, reconciliação após queda, aprovação por etapa externa, entrega única na conversa de origem,
  limite de 8 etapas, referências só para trás (sem ciclo), falha tipada (503/429/rede/térmica).
- `SkillRunner`: prévia + confirmação + execução real (aparelho, Helena Local, API autorizada, aba assistida via
  escritório). Ativação por projeto.

## Decisão · fonte de verdade
**O registro de execução do WorkflowEngine (`WorkflowRun`) é a fonte de verdade de cada orquestração.**
- Um pedido no chat vira um `WorkflowRun` com `origin = HELENA` e uma definição **temporária** (snapshot, id
  `plano.<8>`), nunca gravada na biblioteca de fluxos. Guarda pedido, projeto, conversa de origem, etapas,
  dependências (referências de saída), executor de cada etapa e o que a aprovação do plano cobre.
- Cada etapa continua sendo uma execução de skill (`SkillRun`, Skills Engine). Etapas de funcionário viram uma
  tarefa da fila do escritório (`DelegationTask`, a mesma do Escritório) ligada à execução pelo ID. Sem segunda
  fila, sem segundo escritório.
- Resultado: entregue uma vez na conversa de origem (`officeId = workflow:<id>`), como os fluxos.

## Plano de implementação
1. `Orchestration.kt` (puro): intenção (conversa/consulta/execução/acompanhamento), resolução de funcionários por
   nome, capacidades por canal, planejador determinístico, validação, prévia compacta, comandos de acompanhamento.
2. Skills: `lacreme.plano_curto` (aparelho, síntese estruturada) e `lacreme.tarefa_equipe` (executor `TEAM`).
3. Motor: proposta de plano, aprovação do plano (cobre etapas declaradas), limite de tentativas, avisos de
   intervenção na conversa de origem, entrega parcial ao cancelar.
4. Ponte Android (SkillRunner/WorkflowRunner/HelenaOrchestrator) e cartão no chat (Aprovar/Ajustar/Cancelar).
5. Testes (exemplos 1 e 2 ponta a ponta com provedores simulados), docs, versão 0.8.2 (54), build, lint, ZIP.

## Bloco 2 · Núcleo e ponte (concluído, compila)
Arquivos:
- `Orchestration.kt` (novo, puro): `orchestrationFollowUp`, `classifyOrchestration`, `knownCase`, `withoutQuotes`,
  `OrqChannel` (matriz de capacidades), `memberTextIssue`, `resolveOrqMember` (nome > nome contido > papel por
  especialidade; ambiguidade = seleção), `parseTeamChain`, `teamInstruction`, `planOrchestration`,
  `projectPlanDefinition`, `validateOrchestration`, `orchestrationPreview`, `orchestrationWaiting/Progress/StatusText`,
  `pickOrchestration`, `orchestrationNotice`, `composeOrchestrationResult`, `parseModelPlan`.
- `Skills.kt`: executor `TEAM`; skills `lacreme.plano_curto` (aparelho) e `lacreme.tarefa_equipe` (equipe);
  `shortPlanLocally`, `teamTaskText`.
- `Workflows.kt`: `WorkflowStep.employeeId` e `label`; validação de funcionário; saída de TEAM não é memória.
- `WorkflowEngine.kt`: origem `HELENA`; `WorkflowRun.request/planPending/preapproved`; `propose`, `approvePlan`,
  `adjustPlan`; etapa externa coberta pela aprovação do plano ainda passa pelo Skills Engine; limite de 3 tentativas;
  tarefa FAILED vira etapa FAILED (retomar refaz só ela); entrega parcial ao cancelar; resultado consolidado.
- `SkillRunner.kt`: `teamContext` (mesma regra `routesFor`, recusa pago), execução TEAM = tarefa na fila do escritório
  aprovada pelo plano e iniciada; `activateNow`.
- `HelenaOrchestrator.kt`/`DelegationPlan.kt`: `orchestratedTask` (uma etapa de texto) + marca `OrchestratedTaskEvent`;
  `HelenaChat.deliverOfficeResults` não duplica resultado de etapa orquestrada.
- `WorkflowRunner.kt`: porta com equipe; `plan`, `propose`, `preview`, `approvePlan`, `adjustPlan`, `cancelPlan`,
  `status`, `followUp`, seleção (`choice`), avisos de intervenção na conversa de origem.
- `OrchestrationUi.kt`: cartão do plano (Aprovar/Ajustar/Cancelar) + `orchestrateFromChat` (entrada do chat).
- `MainActivity.kt`: chama `orchestrateFromChat` antes do caminho existente; `HelenaChatScreen.kt`: cartão.

## Bloco 3 · Testes, UI e documentação (concluído)
- `Orchestration082Test` com 19 testes, usando o motor real e uma porta simulada. Exemplos 1 e 2 ponta a ponta, paráfrases, conversa comum, falta de executor, recusa, toque duplo, falha do revisor, fechar no meio, retorno tardio, isolamento entre Aurora/Nebulosa e Aurora II/Canela, resposta 1 mudando a entrada 2, e zero chamadas offline.
- Correção real no motor: uma nova tentativa zera `taskId` e não lê mais a tarefa antiga que falhou.
- Cartão do plano: conteúdo sem estado (`OrchestrationPlanContent`). Os botões ficam em `FlowRow` e as ativações ficam fora da rolagem; a fonte grande foi conferida em renderização.
- Skills internas (`tarefa_equipe`) ficam fora dos seletores manuais (`SkillDefinition.manual`).
- Documentação: `ORQUESTRACAO.md`, `CANAIS_0.8.2.md`, `TEST_REPORT_0.8.2.md`, `PENDENCIAS_0.8.2.md`, `CHECKLIST_A14_0.8.2.md`, CHANGELOG, README e `ARQUIVOS_MODIFICADOS_0.8.2.txt`.
- Verificação: 368 testes, 0 falhas, 3 ignorados; `assembleDebug` OK; lint com 0 erros e 18 avisos.

## Bloco 4 · Entrega
- Verificação final depois da última edição. Depois, `laCreme_0.8.2_COMPLETO.zip`, extração limpa, compilação e SHA-256.

## Próximo passo
Se for interrompido: rodar a verificação final de novo, gerar o ZIP (sem `local.properties`, `.git`, `build` nem script de espelho) e conferir se o asset Genesis está presente.
