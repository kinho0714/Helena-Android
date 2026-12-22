# Relatório de testes · laCreme 0.8.2 · Motor Central de Orquestração

19/12/2026 · localPreview 0.8.2 (54) · base 0.8.1 (53)

## Como foi verificado

Todos os comandos rodaram com `-PhelenaPreview=true` (JDK 21, Gradle 8.10.2, AGP 8.8.2).

| Comando | Resultado |
|---|---|
| `./gradlew -PhelenaPreview=true :app:testDebugUnitTest` | 39 classes · **368 testes · 0 falhas · 0 erros · 3 ignorados** (base 0.8.1: 349 testes, os mesmos 3 ignorados) |
| `./gradlew -PhelenaPreview=true :app:assembleDebug` | OK (APK de depuração, assinatura de depuração) |
| `./gradlew -PhelenaPreview=true :app:lintDebug` | **0 erros, 18 avisos** (base 0.8.1: 0 erros, 19 avisos). Nenhum aviso vem do código novo |
| Renderização Robolectric do cartão do plano | `docs/renders_0.8.2/082_plano_cartao*.png` (fonte normal e fonte grande) |

A verificação final (testes, build, lint) foi repetida depois da última alteração de código.
O ZIP também foi extraído numa pasta limpa e compilado de novo.

## Três camadas

1. **Teste automatizado com motor real.** `Orchestration082Test` usa o `WorkflowEngine` real, com persistência em pasta temporária, os planejadores e o Skills Engine reais.
   Só a porta de efeitos é simulada: o provedor de cada funcionário é uma função de teste que conta cada chamada externa.
   Também cobre a reabertura do processo, recriando o motor sobre o mesmo arquivo `runs-v1.json`.
2. **Simulação.** Os provedores (redator e revisor) existem só nos testes. O app não tem nenhum provedor simulado.
3. **Aparelho real.** Nada desta versão foi executado num Galaxy A14. Veja `CHECKLIST_A14_0.8.2.md` (≤ 5 min) e `PENDENCIAS_0.8.2.md`.

## Os 19 testes de orquestração (`Orchestration082Test`)

| Teste | O que prova |
|---|---|
| `example1RunsOfflineEndToEndAndUsesBothRealResults` | Exemplo 1 sem chave e sem modelo. Resumo, pendências e plano curto ficam no aparelho, com **0 chamadas externas** (contador da porta = 0). O plano curto separa Registrado de Sugestão, cita fontes e lista dados ausentes |
| `example1IsNotHardcodedAndIsolatesProjects` | O mesmo pedido em Aurora/Nebulosa e em Aurora II/Canela usa só os dados de cada espaço, sem vazar nomes ou pendências do outro |
| `example1OffersActivationInsideTheFlow` | Com skills desativadas no projeto, a prévia mostra "Ativar e aprovar", e um toque ativa e executa |
| `example1ParaphrasesAndOrdinaryConversation` | Paráfrases viram plano. Conversa comum, perguntas e cumprimentos não viram plano |
| `example2ChainsWriterAndReviewerWithoutCopyPaste` | Exemplo 2: redator → revisor. O revisor recebe exatamente o texto do redator, sem copiar e colar, e o resultado volta uma vez na conversa de origem |
| `changingTheFirstReplyChangesTheSecondInput` | Outra resposta do redator muda a entrada do revisor (dependência real, não texto fixo) |
| `missingReviewerOrAssistedTabIsSaidBeforeStarting` | Sem revisor, a Helena pergunta antes de criar o plano. Com o revisor só em aba assistida, a prévia diz isso antes de aprovar |
| `explicitExecutorThatCannotServeOffersAlternativesWithoutSwitching` | Um funcionário pedido pelo nome que tem custo não é trocado em silêncio: a Helena diz por quê ("Não troquei") e oferece quem pode atender. Dois revisores possíveis viram seleção |
| `refusalAndDoubleTapNeverRunTwice` | Cancelar não executa nada. O toque duplo em Aprovar gera uma execução e um envio |
| `withoutConsentApprovedMemoryStaysOnDevice` | Sem autorização, a memória aprovada não vai para o funcionário: o envio diz "Fontes aprovadas: nenhuma incluída" |
| `reviewerFailureIsRetriedWithoutRedoingTheWriter` | A falha do revisor (503) não refaz o redator. Retomar repete só a revisão |
| `attemptsAreLimitedWithoutProgress` | Limite de 3 tentativas por etapa. Depois disso, a etapa para e pede decisão |
| `closingMidRunNeverResendsAndAsksForACheck` | Fechar no meio e recriar o motor não reenvia. O envio sem retorno vira "conferir" |
| `lateReturnAfterCancelDeliversWhatExistsOnce` | Cancelar no meio avisa que o envio não é desfeito e entrega uma vez o que existe (entrega parcial com "O que faltou"). Um retorno tardio da aba fica registrado, mas não reabre o pedido nem entrega de novo |
| `newConversationDoesNotCancelAndResultReturnsToOrigin` | Uma conversa nova não cancela, e o resultado volta à conversa de origem |
| `followUpCommandsAndSelection` | "O que está rodando?", "O que falta de mim?", "Retome a revisão", "Cancele a tarefa". Com mais de uma execução aberta, a ambiguidade é resolvida por seleção |
| `modelPlanOutputIsValidatedStrictly` | Um plano vindo de modelo passa por validação estrita: no máximo 8 etapas, funcionário existente, sem ciclo |
| `quotedTextAndToolOutputAreNotOrders` | Texto entre aspas (o que alguém escreveu, uma pergunta sobre uma frase) não vira ordem nem etapa de equipe |
| `planIsValidatedAndPersistedAsTemporaryRun` | O plano é um `WorkflowRun` temporário (`plano.p…`), fora da biblioteca de fluxos, persistido antes de qualquer efeito |

`Skills076Test` foi ajustado: as skills embutidas passaram de 3 para 5 (`lacreme.plano_curto` e `lacreme.tarefa_equipe`).

## Zero chamadas externas offline

No exemplo 1, a porta simulada registra qualquer chamada a provedor, API ou aba. O teste exige 0.
Em código, as etapas do exemplo 1 usam o executor `DEVICE`: `deviceSkillResult` e `shortPlanLocally` são funções puras, sem rede.

## O que não foi validado

- Execução num aparelho real, incluindo aba assistida real, provedor de API real, modo térmico real e queda do processo pelo sistema.
- O planejador por modelo (`parseModelPlan`) é validado com texto de entrada, mas o app não chama modelo automaticamente para planejar.
