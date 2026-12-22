# AUDITORIA TÉCNICA INDEPENDENTE — laCreme Android 0.8.3 (55)

## Cinco riscos prioritários

| Prioridade | ID | Gravidade | Risco e decisão recomendada para a 0.8.4 |
|---|---|---|---|
| 1 | AUD-SEC-01 | Crítica | Filtro de credenciais da Memória é contornável pela expansão de relações e pelo Markdown bruto entregue ao chat API. Bloquear esses caminhos antes de ampliar integrações. |
| 2 | AUD-ORQ-01 | Alta | Cancelar um pedido Codex já enviado pode afirmar que nada saiu do aparelho; há caminhos de cancelamento que sequer solicitam cancelamento remoto. Corrigir semântica e unificar as rotas. |
| 3 | AUD-ORQ-02 | Alta | Uma revisão/tarefa posterior ao Codex pode ser confundida com espera do Codex, especialmente na retomada. Vincular acompanhamento à etapa, não só ao estado do fluxo. |
| 4 | AUD-PER-01 | Alta | O armazenamento de execuções pode gravar mais bytes do que consegue ler, tornando o histórico e as retomadas inacessíveis. Estabelecer invariantes de escrita/leitura e recuperação. |
| 5 | AUD-MCP-01 | Alta | O próprio botão de teste genérico MCP pode destruir a sessão e a resposta Codex em andamento/concluída. A perda de sessão e resposta foi reproduzida na ponte original com executor sintético. |

**Parecer:** não aprovar a 0.8.3 como sistema de orquestração confiável de ponta a ponta. Há implementação funcional e salvaguardas reais na ponte, e os 32 testes Node passaram novamente. Isso não valida login, cota, resposta real, WebView ou retomada no Android. A auditoria encontrou falhas de integração e persistência que não são resolvidas pela repaginação das telas. Recomendo corrigir os cinco riscos acima antes de expandir automação e provedores.

**Data:** 19/12/2026 (Brasil). **Escopo:** ZIP `laCreme_084_Kit_3_frentes(1).zip`, exclusivamente a base `HelenaAndroid/`. Lidos integralmente `LEIA_PRIMEIRO.md`, `CONTRATO.md`, `GPT.md` e `HelenaAndroid/docs/INTEGRADO_083.md`. As outras missões não foram executadas nem incorporadas. Nenhum arquivo do aplicativo alterado, nenhuma conta acessada, nenhuma chamada real a modelos, nenhum APK distribuído. A verificação SHA-256 confirmou os 406 arquivos originais intactos. Este relatório contém sugestões, não implementação.

### Como interpretar a evidência

- **E — executado:** efeito reproduzido com o código original da ponte, asset ou script extraído da fonte, em ambiente isolado. Quando o executor/DOM é sintético, isso é indicado. Não equivale a execução Android.
- **C — constatado no código:** rastreamento estático de um caminho concreto, condição e consequência verificáveis, com procedimento de reprodução proposto. Não foi executado no JVM/Android.
- **H — hipótese:** risco plausível dependente de comportamento externo, volume ou dispositivo; requer medição. Não contabilizo como defeito confirmado.
- **L — lacuna/limitação:** parte não demonstrada, deliberadamente assistida ou ausente. Não suponho que a função opere apenas por ter UI.
- Gravidade **Crítica**: exposição de dado sensível ou violação de fronteira de segurança com potencial impacto externo; **Alta**: perda de resultado/estado, execução em escopo incorreto, erro material no controle de operação externa; **Média**: degradação de função, recuperação, disponibilidade ou experiência com contorno; **Baixa**: problema localizado de menor alcance. Gravidade refere-se ao impacto se a condição de reprodução ocorrer, não à prevalência observada.

Convenção de caminhos: **K/** = `HelenaAndroid/app/src/main/java/br/com/helena/`; **N/** = `HelenaAndroid/tools/helena-bridge/`. Todas as linhas são da base original, não de uma futura integração. O procedimento mínimo de cada item C é para fixture/teste futuro (não é um teste aprovado). Os IDs não dependem da numeração de linhas.

---

## 1. Achados de maior impacto

### AUD-SEC-01 — Credencial na Memória pode entrar no prompt de API

**Crítica · C · Segurança/privacidade.**

**Evidência e caminho completo.** `K/BrainGraph.kt:114–135`, `applyBrainEdit`, permite editar/criar conhecimento sem barrar o marcador de credencial. `K/BrainRelations.kt:138–140`, `recallMemory`, exclui inicialmente nós contendo `containsCredential`; porém :190–198 reintroduz vizinhos da entidade consultada, verificando tipo, origem e corpo vazio, **sem repetir o filtro de credenciais**. `recallBlock` (:216–232) serializa título, corpo, fonte e relação. `K/HelenaChat.kt:995–1014`, `runPending`, após habilitar uso de Memória e consentimento para API, usa tanto `projectExcerpt(projectStore.read(selected), request)` quanto `recallBlock`. `inputFor` (:1145–1180), `answerWithAlternatives` (:1123–1126) e `K/HelenaApi.kt:118–163` levam o contexto ao corpo da requisição. A importação de Markdown de projeto (`K/ProjectStore.kt:49–86`) e a seleção de trechos (`K/ProjectContext.kt:10–51`) não aplicam a mesma proteção. O marcador usado em outros fluxos está em `K/ImageVideoJob.kt:116–120`.

**Reprodução mínima.** Em perfil sintético, criar entidade «Projeto Fictício» com poucos vizinhos, criar outro nó com corpo curto `token: AUDITORIA_FICTICIA_123`, vinculá-lo à entidade e, se necessário, ao espaço. Ativar Memória + autorização de API e perguntar apenas sobre «Projeto Fictício», sem repetir o marcador no chat. Instrumentar um provedor local falso para capturar o prompt. Alternativamente importar Markdown de projeto contendo o marcador no primeiro trecho e perguntar sobre esse projeto. Não usar credenciais reais.

**Esperado:** dado classificado como credencial nunca é recuperado indiretamente para prompt externo; consentimento genérico para usar Memória não equivale a autorizar segredo. **Observado na fonte:** a expansão usa conjunto mais amplo que a busca e o caminho do Markdown passa o texto sem filtro; o marcador pode estar no corpo transmitido se cumprir os critérios e limites de tamanho. Não houve transmissão real nesta auditoria. Com Memória/API desabilitadas, este caminho específico não se aplica.

**Impacto:** compartilhamento involuntário de segredo, especialmente em base técnica contendo chaves, tokens e anotações de servidor. Proteção parcial induz confiança indevida.

**Correção/regressão:** política comum na obtenção de candidatos e vizinhos, mais proteção imediatamente antes de **cada** envio externo (campos de corpo/título/relação/fonte, trechos, argumentos e contexto reutilizado). Não depender apenas de regex; classificar dados sensíveis e apresentar prévia local. Testar marcador em vizinho, fonte, Markdown, fallback e segunda etapa; assert na requisição serializada enquanto conhecimento permitido continua disponível. Não registrar o segredo nos logs.

**Coordenação:** núcleo de Memória/chat/API; se a frente visual tocar a tela Brain ou as permissões, compartilhar contrato de consentimento e avisos, sem editar os arquivos dela em paralelo. Sem depender de ampliação de hosts.

### AUD-ORQ-01 — Cancelamento local pode negar uma chamada remota já enviada

**Alta · C (semântica Node de cancelamento exercitada na suíte E) · Orquestração.**

**Evidência.** `K/WorkflowEngine.kt:1333–1337` coloca ferramenta aceita para acompanhamento em `WorkflowStepState.REPLY`. Em `cancelLocked` (:1556–1578), a lista de chamadas enviadas inclui DONE/RUNNING/CHECK, mas não REPLY; o ramo :1572 emite «Nada saiu do aparelho.» se ela estiver vazia e não houver tarefa assistida. :1562–1565 tenta abortar a chamada pelo ID antigo (`skillRunId`), não necessariamente o job que já recebeu resposta de aceite. `K/WorkflowRunner.kt:203–215`, `cancelOrchestration`, tenta `chat.codex.cancelRemote` e depois cancela localmente; `K/CodexRunner.kt:359–370` só tenta remoto em REPLY, ignora o resultado remoto e remove acompanhamento. Alternativas de UI `K/TerminalController.kt:167–169` e `K/WorkflowsScreen.kt:591` chamam cancelamento do engine diretamente. No Node, `N/jobs.js:75–83` retira fila ou marca execução iniciada incerta (abortar conexão não prova interrupção na nuvem).

**Reprodução mínima.** Aprovar @codex com fixture que confirma aceite (`fila` ou `executando`), parar antes do retorno final; cancelar por Chat e, em casos separados, Fluxos e Terminal. Usar mock que rejeite/atrase `cancelar` e outro que informe cancelamento seguro em fila. Observar texto, chamadas e recibo. **Esperado:** distinguir nunca enviado, fila cancelada com confirmação, interrupção solicitada, e execução remota incerta. Uma única rota de cancelamento em todos os pontos. **Observado:** REPLY fica fora da contabilidade; o texto negativo pode ser falso e caminhos não dialogam com a ponte. Estado CANCELLED local não confirma cancelamento externo.

**Impacto:** custo/cota e atividade externa podem continuar sob falsa impressão de que nada foi enviado; usuário pode reenviar.

**Correção/regressão:** persistir fatos de envio e aceite independentes do estado visual, usar operação de cancelamento coordenada com ID remoto e resultado explícito, proibir promessa de reversão sem prova. Testar cada ponto de UI, perda da rede, aceite já registrado, CHECK, e resposta atrasada após cancelamento (nunca entregar a outro pedido).

**Coordenação:** alta sobreposição potencial com frente visual em Fluxos/Terminal/chat; correção no engine/runner e mesma callback em todas as telas. Não alterar ponte sem coordenação.

### AUD-ORQ-02 — Seguimento Codex pode interferir na etapa de revisão posterior

**Alta · C · Orquestração/retomada.**

**Evidência.** `K/CodexPlan.kt:57–62` prevê etapa seguinte de revisão com saída do Codex. `K/WorkflowEngine.kt:1255–1265`, `applyFollow`, grava DONE da ferramenta e mantém metadados de acompanhamento enquanto avança o fluxo. `K/SkillRunner.kt:302–320` pode delegar revisão assistida, aguardando resultado; `K/WorkflowEngine.kt:916–952` usa REPLY também para Skill. `K/CodexRunner.kt:335–352`, `follow`, reconhece o estado REPLY do run, mas `WorkflowEngine.follow` (:1186–1192) exige etapa TOOL. O problema se agrava em `CodexRunner.revalidate` (:384–396): tenta obter sessão da etapa ativa que agora é Skill, sem servidor; `bridgeLost` (:1286–1292) pode converter REPLY em CHECK sem validar tipo da etapa. `reconcileStep` (:916–939) só reconcilia RUNNING/REPLY. `K/CodexUi.kt:140–150` pode rotular a espera como Codex e `K/HelenaChatScreen.kt:437–439` seleciona cartão por metadados Codex do run.

**Reprodução mínima.** Solicitar Codex + revisor humano/aba. Fixture retorna resposta textual válida, revisão fica aguardando. Abrir segunda etapa, colocar app em segundo plano e retornar, ou usar atualização de acompanhamento. Registrar índice/tipo/estado antes e depois. Enviar retorno do revisor. **Esperado:** nenhuma consulta/validação Codex para a etapa Skill; revisão continua aguardando e seu retorno conclui somente o run original. **Observado:** estado genérico compartilhado e identificação por metadados do run permitem tentativa de follow incorreta e transição indevida para CHECK. Não foi executado no aparelho.

**Impacto:** fluxo que tinha retorno real pode ficar paralisado; confusão de origem do resultado e ação pedida ao usuário.

**Correção/regressão:** acompanhamento associado a índice/ID/tipo de etapa e sessão original; limpar vínculo ativo após terminar Codex, preservar recibo apenas no histórico. `bridgeLost` deve validar etapa e geração do acompanhamento. Testar Codex→Skill manual e API, retorno tardio, retomada durante revisão e cartões correspondentes.

**Coordenação:** visual deve mostrar etapa vigente, não apenas marca do fluxo. Mudança no núcleo mais teste de callback, sem reformular telas da outra frente.

### AUD-PER-01 — Arquivo de execuções pode ultrapassar o limite da própria leitura

**Alta · C + cálculo E (não teste Kotlin) · Persistência e memória.**

**Evidência.** `K/WorkflowEngine.kt:224–236`, `WorkflowStore.runs/saveRuns`: leitura limitada a 6 MiB, escrita serializa todos os abertos e os encerrados mais recentes sem medir bytes. `K/Workflows.kt:13–16`: até 8 etapas, 60 runs retidos e 6.000 caracteres por saída; :118–119 clipe por caracteres, não bytes. `WorkflowEngine.propose` (:520–538) não limita globalmente abertos. Resultados, entradas, JSON, snapshots e eventos ampliam o arquivo.

**Reprodução mínima.** Fixture de 60 runs fechados, 8 etapas cada, saída de 6.000 caracteres `漢` por etapa; salvar e recarregar. Segundo caso: muitas execuções abertas entre threads/projetos, sem encerrar. Probe P6 mostrou **8.640.000 bytes só de saídas UTF-8** (sem JSON) contra 6.291.456 da leitura. O cálculo não executou a serialização Android, mas demonstra que os limites declarados permitem superar o cap. **Esperado:** todo snapshot aceito pode ser lido; gravação inválida recusada com preservação do anterior. **Observado:** não há invariância de tamanho; `runs()` pode lançar na próxima carga, ao contrário de uma recuperação controlada.

**Impacto:** histórico, retomada e estado de aprovação podem ficar inacessíveis após reiniciar, justamente com uso acumulado.

**Correção/regressão:** orçamento em bytes na escrita, manter abertas com limites/admissão explícita, particionar por execução ou armazenar saídas paginadas; atomicidade e recovery sem apagar último snapshot válido. Testar no limite −1, limite e +1, Unicode, 60 fechadas e muitas abertas; matar processo e reler todos os IDs. Não truncar texto aprovado/recibo silenciosamente.

**Coordenação:** núcleo de persistência; contrato proíbe alterar formato nesta missão. Propor migração compatível separada, coordenada pelo integrador; telas apenas revelam erros/limites.

### AUD-MCP-01 — Reinicialização MCP por «Testar» invalida resultado antigo

**Alta · E (P4 na ponte com executor falso) + C (acionamento Android).**

**Evidência.** `K/IntegrationsScreen.kt:237–285`, `ServerCard`, tem botão Testar para servidores registrados. `K/IntegrationsRunner.kt:170–182`, `test`, chama `McpClient.connect` (`K/Mcp.kt:574`), que inicializa nova sessão. `N/server.js:68–76` fecha sessão anterior durante initialize; `N/jobs.js:92–98`, `drop`, cancela/purga respostas e vínculo de sessão. A consulta de tarefa com sessão distinta é recusada (:114–116). P4: inicialização 1 → iniciar (texto sintético) → consultar resposta concluída → initialize 2 → consulta antiga HTTP 404, consulta pelo novo ID de sessão `HELENA:CHECK incerto`. O asset não contém uma recuperação automática de conteúdo após isso. `N/codex/private.js:81–88` mantém recibo mínimo, não resposta; essa escolha protege texto e impede reenvio duplicado, mas não recupera a resposta.

**Reprodução mínima.** Na integração de teste local, manter uma tarefa em acompanhamento e abrir Testar no cartão genérico da mesma ponte. Após a nova sessão, consultar o ID antigo. Repetir com resposta pronta ainda não colhida (como P4). **Esperado:** teste não destrutivo de sessão viva ou aviso + bloqueio enquanto existirem tarefas, com caminho explícito de conferência. **Observado:** sessão substituída e resultado não acessível. A ponte não entrega resultado antigo a outro cliente — isso é uma proteção correta; a falha é o próprio app desencadear a perda sem preservar recuperação.

**Impacto:** resposta que pode ter consumido cota não chega ao usuário; incerteza irresolúvel pela mesma interface.

**Correção/regressão:** reutilizar sessão viva para diagnóstico, bloquear initialize concorrente ou separar conexão de diagnóstico não destrutiva. Preservar retorno no lado Android imediatamente após colheita e apresentar recuperação manual honesta se perdido. Eventual recuperação entre sessões precisa autenticar e vincular tarefa/perfil/projeto, sem abrir leitura irrestrita nem guardar prompts em logs. Testar P4 com duas sessões, teste durante fila/execução, e reboot da ponte; nenhum vazamento cruzado.

**Coordenação:** potencial conflito com Integrações (frente visual) e ponte. Não mudar protocolo nesta auditoria; alinhar primeiro UX do teste, depois revisão formal do contrato.

---

## 2. Codex, MCP, Termux e controle de chamadas

### AUD-COD-02 — Validação de retorno permite placeholder como resposta e rejeita JSON legítimo

**Alta · C.** 
**Evidência:** `K/Mcp.kt:237–266` (`outputs`, `parseMcpToolResult`) converte valores primitivos e insere texto como «[1 conteúdo(s) não textual(is) omitido(s)]» para conteúdo não textual. `K/Integrations.kt:245–249` (`bridgeCheck`) verifica flags convertidas para texto, permitindo `pronto:"true"` além de booleano. `K/CodexBridge.kt:256–262` (`bridgeFinalText`) barra envelopes JSON e status, porém não o placeholder. `K/WorkflowEngine.kt:1255–1265,1339–1348` considera final válido ao obter texto aceito. Inversamente, `N/codex-mode.js:73–79` permite texto final JSON normal, mas o filtro Android pode rejeitá-lo.

**Reprodução:** servidor MCP local sintético pareado com esquema esperado, `consultar` retorna tarefa correta, `situacao:"concluido",pronto:true`, `content:[{"type":"image","data":"eA==","mimeType":"image/png"}]` sem item text. Segundo caso: texto final literal válido `{"resultado":"A"}`; terceiro: pronto como string. **Esperado:** somente texto genuíno de resposta, true booleano e validação de identidade/contrato; aceitar JSON quando solicitado, distinguir envelope do conteúdo. **Observado:** placeholder pode atravessar filtro e concluir sem resposta textual; JSON legítimo pode ficar em CHECK. Isso é uma defesa insuficiente contra servidor malformado/reimplementado, não evidência de que o adaptador Node oficial produza o primeiro caso (ele valida a mensagem final).

**Impacto:** falso sucesso ou falsa incerteza. **Correção/regressão:** validar estrutura tipada antes de conversão genérica, separar conteúdo real de diagnósticos, guardar retorno bruto sem incluir placeholder como final. Testes de imagem-only, isError, tipo errado, status vazio, ID divergente, JSON e Unicode válidos. **Coordenação:** núcleo MCP/Codex, cartão de resultado visual precisa distinguir estados.

### AUD-COD-03 — Perfil verificado e schema podem ser restaurados sem validação fresca

**Média · C.**
**Evidência:** `K/CodexRunner.kt:52–71` carrega canais, `K/IntegrationsRunner.kt:130–135` carrega servidores/READY persistidos; revalidação de Codex (:384–396) focaliza execuções ativas. `CodexRunner.approve` (:305–312) confere `usable`; `K/Mcp.kt:607–616` pode inicializar sessão quando indisponível, porém chamada usa ferramenta/schema em cache. `K/CodexBridge.kt:372–385` valida identidade declarada e contrato básico; estado de autenticação desconhecido não impede o pareamento verificado. O verificador Node volta a checar instalação/auth/config antes de executar, importante defesa.

**Reprodução:** verificar ponte simulada, fechar app, interromper/reiniciar ponte ou trocar contrato no mesmo destino, abrir app e tentar aprovar o pedido anterior. Observar indicador, data do status e chamada. **Esperado:** separar «pareado» de «verificado agora», renovar contrato/autenticação quando sessão mudou, aprovar novamente se mudou destino/schema/texto. **Observado:** UI/estado persistido pode tratar como verificado algo não testado na sessão atual; não se garante chegada de resposta. Não há prova de execução não autorizada com ponte oficial.

**Impacto:** aprovação sobre informação obsoleta, erros de indisponibilidade e de contrato. **Correção/regressão:** TTL/geração de sessão, degradar status no retorno do processo e em 404, validar antes da ação sem efetuar envio. Testar troca de schema, parada/restart, token expirado, cota desconhecida. **Coordenação:** Integrações e status de perfil; não confundir refresh com initialize destrutivo (AUD-MCP-01).

### AUD-COD-04 — Limite de 512 registros é permanente durante a vida da ponte

**Alta · E (P1).**
**Evidência:** `N/jobs.js:9–11,35–45,85–91,114–129`. `sweep` apaga resposta, marca expirado, mas não remove entrada; `drop` também não remove. Acabam ocupando `records.size`; a 513ª nova tarefa é recusada por BUSY. Recibos do modo Codex persistem separadamente. 

**Reprodução executada:** chamar módulo jobs diretamente com executor async falso, 512 IDs distintos, aguardar cada conclusão, retenção de 1 ms em fixture (parâmetro original), aguardar 20 ms e iniciar 513ª. P1: «512 respostas executadas, expiradas; nova tarefa = HELENA:BUSY indisponivel». O tempo real de retenção padrão é 600.000 ms; expirado continua no mapa. **Esperado:** nova tarefa pode entrar quando registros terminados e expirados liberam capacidade, preservada deduplicação segura. **Observado:** cap vitalício por processo, mesmo sem job ativo/fila. Não houve 512 chamadas de IA.

**Impacto:** indisponibilidade acumulada com uso regular, recuperação por restart que pode perder sessões e respostas ativas. **Correção/regressão:** limitar filas e registros **ativos**, separar tombstones/recibos de payload, persistir dedup com retenção/compactação segura; não aceitar novamente um ID incerto só por expirar. Testar 513+ IDs, mesma tarefa com texto igual/diferente, expirados, cancelados e reboot. **Coordenação:** exclusivamente ponte + contrato com Android sobre estados; não ampliar cap cegamente.

### AUD-COD-05 — Timeout de status cobre apenas uma fração do orçamento do adaptador

**Média · E (P2 synthetic) + C.**
**Evidência:** `N/codex-mode.js:43–58` aborta status após 4.500 ms; `N/codex/adapter.js:43,101–116` prevê operações/app-server até 35 s para status; `N/codex/capabilities.js:62–84` há vários subprocessos e validações. O tempo de Ctrl/job de 90 s (`N/control.js:16`, `N/jobs.js:9,51–54`) também é menor do que os budgets de modelo/execução documentados no adaptador (180/240 s), de modo que a camada exterior decide primeiro.

**Reprodução executada:** status adapter falso resolve em 5.000 ms, respeitando AbortSignal; P2 retorna em 4.507 ms `desconhecido/desconhecida`. **Esperado:** orçamento coerente entre camadas, atraso explicitamente registrado como timeout e refresh possível. **Observado:** status saudável porém lento é descartado no limite exterior; não inventa cota, o que é correto. Não há medição de latência no Termux real.

**Impacto:** perfil não informa auth/cota em aparelho lento, execução longa passa a incerta antes da margem configurada no adaptador. **Correção/regressão:** orçamento de ponta a ponta medido, fase de status/capability cache segura com TTL, distinguir timeout/sem recurso/sem login, cancelar subprocesso próprio. Teste antes/depois de 4.500 ms e tarefa longa, sem envio em status. **Coordenação:** card Integrações/cota e contrato timeout.

### AUD-COD-06 — Retomar após limite pode repetir o ID irrecuperável ou perder follow

**Alta · E (P3) + C (UI/retomada).**
**Evidência:** `N/jobs.js:60–67,114–129,136–139`: erro incerto e ID reservado permanecem registrados; `codex-mode.js` gerencia pausa de cota. `K/WorkflowEngine.kt:1245–1250,1350–1353,1435–1476` estados de limite/revisão/retoma; ID vem de `K/CodexPlan.kt:53–55` e snapshot. `K/WorkflowsScreen.kt:677–678,893` oferece retomada/aprovação genérica; `approveTool` por `K/WorkflowRunner.kt:231–241` não é o mesmo caminho `K/CodexRunner.kt:305–312` que registra acompanhamento ativo.

**Reprodução executada:** adapter falso sinaliza LIMIT (429) após possível envio, uncertain=true; após status disponível, reenviar mesmo ID. P3: `HELENA:LIMIT incerto` antes e depois de status disponível; execuções efetivas = 1. **Esperado:** não reenviar uma operação incerta; UI deve explicar que cota nova não torna ID antigo reexecutável e orientar conferência. Se a primeira tentativa foi bloqueada **antes** de reservar/enviar, permitir retoma com acompanhamento completo. **Observado:** dedup no Node corretamente impede duplicar; a transição Android não resolve todos os cenários e pode reaprovar o mesmo ID irrecuperável ou desviar do runner Codex.

**Impacto:** tarefa presa, usuário sem caminho seguro e tentado a criar uma duplicata. **Correção/regressão:** estados distintos preflight bloqueado/limite após envio/incerto; se incerto exigir ação humana para concluir ou criar *novo* ID mediante nova aprovação e alerta. Se certamente não enviado, reusar ID com follow registrado. Testar LIMIT antes/depois de reserve, status atualizado, restart, retry por todos os cartões. **Coordenação:** visual de retoma e contrato de cota; manter a idempotência da ponte.

### AUD-COD-07 — Deduplicação de plano não inclui perfil e trunca intenção

**Média · C.**
**Evidência:** `K/WorkflowEngine.kt:520–538`, `propose`, compara pedidos normalizados e limitados a 1.200 caracteres, projeto/thread; `K/CodexPlan.kt:37` aceita texto até 3.000, perfis tratados à parte em `K/CodexBridge.kt:394–399`. `K/CodexRunner.kt:285–299` comunica preparo após proposta, inclusive quando se reaproveita uma execução.

**Reprodução:** na mesma conversa, pedido Codex ainda aberto para perfil A; mesmo texto para B; repetir com textos de 1.300 caracteres iguais nos primeiros 1.200 e finais distintos. **Esperado:** perfil e texto exato constituem a identidade; reutilização explicitada, sem alterar autorização. **Observado:** a igualdade por texto truncado e escopo não incorpora todos os discriminantes de execução. **Impacto:** segundo pedido válido não criado ou cartão de perfil inesperado; não implica envio para perfil não aprovado. **Correção/regressão:** fingerprint do pedido integral, perfil, destino e modalidade; mensagens específicas de dedup, cancelar/novo pedido explícito. Testes perfil A/B, Unicode, sufixo, dupla confirmação concorrente. **Coordenação:** chat e seleção de perfil; núcleo primeiro.

### AUD-ORQ-03 — Escolha numérica pendente pode agir em projeto anterior

**Alta · C.**
**Evidência:** `K/WorkflowRunner.kt:152–154,282–320` armazena escolha de retoma/cancelamento com IDs e reconhece resposta numérica; `answerChoice` opera os IDs anteriores sem receber o projeto corrente. `K/OrchestrationUi.kt:135–162` processa resposta de escolha antes do follow-up do escopo atual; `K/HelenaChat.kt:585–592` troca projeto sem invalidar escolha.

**Reprodução:** dois pedidos abertos semelhantes no projeto A; emitir cancelamento/retoma ambíguo, obter opções; sem responder, trocar ao B e digitar «1». **Esperado:** opção expira ou exige voltar/confirmar A e o ID original; nenhum efeito em A por mensagem de B. **Observado:** escolha global retida pode consumir mensagem numérica destinada a B e agir no run de A. Não testei dispositivo e não afirmo gasto externo automático, mas há caminho de acionamento indevido no escopo errado.

**Impacto:** cancelamento/retomada de outro projeto, histórico confuso. **Correção/regressão:** vincular opção ao projeto, thread e nonce/versão; invalidar em navegação e não reindexar quando um ID desaparece. Reconfirmar ação do outro escopo. Testar A→B, troca de thread, excluir opção antes de escolher, fundo/retorno. **Coordenação:** callbacks de navegação e chat; alinhar com as duas frentes.

## 3. Segundo Cérebro, grafo, projetos e persistência

### AUD-BRN-01 — Exclusão de documento no espaço não bloqueia o caminho bruto quando há dedup

**Alta · C · Isolamento/consentimento.**
**Evidência:** `K/BrainMarkdown.kt:54–66`, `addBrainDocument`, identifica por hash normalizado; se conteúdo já existe, retorna vínculo com o registro preexistente sem mudar `legacyId`. `K/BrainPersistence.kt:112–135`, `indexBrainProjects`, cria aresta «documento original» mesmo se o documento era global ou pertencia a outro projeto. `K/ProjectScope.kt:23–31` retira nó explicitamente excluído do grafo; `K/HelenaChat.kt:995–1004` só bloqueia leitura do Markdown bruto se houver documento excluído cujo `legacyId == selected.id`. Portanto os dois mecanismos não consultam a mesma identidade.

**Reprodução:** importar Markdown sintético na Memória global, depois importar conteúdo exatamente igual como projeto P; constatar o mesmo nodeId com legacyId original nulo. Excluir o documento das referências do espaço P e habilitar memória/API. Perguntar sobre trecho único. Capturar corpo com servidor fake, não conta real. **Esperado:** ausência do trecho excluído em todos os caminhos; **observado:** consulta scoped respeita exclusão, porém condição no acesso bruto pode ser falsa e chamar `projectExcerpt`. Variante: dois projetos com Markdown igual e legado do primeiro.

**Impacto:** conteúdo explicitamente excluído volta a compor contexto externo; identidade lógica por hash não representa sua vinculação ao ProjectStore. **Correção/regressão:** obter identidade pela aresta «documento original» do projeto e tratar exclusão na fonte central de contexto, não por legacyId singular; fixture global→P, P→Q, backup importado e conteúdo duplicado. **Coordenação:** Workspace/Brain visual podem exibir exclusões, mas correção do contexto é no núcleo.

### AUD-BRN-02 — Escopo de um salto pode apagar status de substituição e origem

**Alta · C · Correção do conhecimento.**
**Evidência:** `K/ProjectScope.kt:23–31`, `BrainGraph.forSpace`, só inclui raiz, vizinhos diretos e links explícitos; filtra relações e documentos a esse conjunto. `K/BrainRelations.kt:21–26`, `knowledgeStatus`, depende de aresta de substituição no grafo recebido; `readableSource` (:30–38) chama de removido documento ausente do *grafo fornecido*. `K/BrainStore.kt:184–186` passa grafo scoped para recall.

**Reprodução:** fixture com nó do projeto P diretamente conectado a decisão A; decisão B global que substitui A, ligada a A mas não à raiz de P; fonte Markdown de A existente globalmente porém não vinculada ao escopo. Consultar A globalmente e no P. **Esperado:** A mantém status substituído e referência distinguindo documento fora do escopo de removido, sem liberar corpo de B ao P. **Observado:** no grafo filtrado, aresta de substituição desaparece; A pode ser FACT e fonte «Documento removido» quando ela apenas não está visível.

**Impacto:** instruções/documentos históricos podem parecer vigentes; rastreabilidade enganosa sem vazamento direto de B. **Correção/regressão:** calcular metadados de validade e existência globalmente, expor só status e referência autorizada ao scoped recall; oferecer vínculo explícito se for preciso conteúdo. Testar exclusões, substituições entre escopos, fonte removida vs fora do escopo e restore. **Coordenação:** legenda/filtros do grafo na frente visual; preservar fronteira de projeto.

### AUD-BRN-03 — Reimportação duplicada não recupera original indisponível e pode reiniciar análise

**Média · C.**
**Evidência:** `K/BrainStore.kt:142–152` decide duplicate pelo contentHash e só grava original quando !duplicate. `readDocument` (:375–380) exige original legível e digest idêntico. `K/BrainScreen.kt:557–568` informa «O original foi preservado» e, para finalidade não ARCHIVE, sempre chama `runner.start(... restart=true)`. `K/BrainAnalysis.kt:143–169` reinicializa ledger/partes/pendências quando restart; autorização de API é exigida, de modo que não se trata de chamada externa sem consentimento.

**Reprodução:** importação sintética; em cópia de dados remover/corromper apenas original (não grafo), reapresentar bytes idênticos; abrir documento. Variante: importar com finalidade análise, pausar após partes, repetir importação. **Esperado:** restaurar original igual com verificação e aviso ou exigir recovery; oferecer retomar/reanalisar explicitamente, manter partes anteriores por padrão. **Observado:** duplicate pula escrita e pode anunciar preservação inexistente, readDocument falha. No segundo caso ledger começa de novo — propostas deduplicadas não impedem custo de analisar partes novamente.

**Impacto:** referência órfã que o usuário não repara por reimportação comum; consumo desnecessário de IA/processamento. **Correção/regressão:** verificar digest e disponibilidade no duplicado, reparar bytes idênticos atomicamente; separar importação, retomada e reanálise com prévia. Teste '`A.md` mesmo hash', original ausente, conteúdo normalizado com bytes diferentes, lixeira/purge, análise interrompida e import guide diferente. **Coordenação:** tela Brain/diálogo visual; núcleo de recuperação em store.

### AUD-PER-02 — Histórico de Skills limita por antiguidade sem preservar abertas

**Alta · C.**
**Evidência:** `K/SkillStore.kt:156–162` carrega tudo, substitui run e ordena por created. `K/Skills.kt:438–442`, `encodeSkillRuns`, takeLast(MaxSkillRuns) de todos os estados. `K/WorkflowEngine.kt:916–943` reconcilia etapa a partir da Skill persistida; sem skill correlacionada, etapa pode ficar em CHECK. Em contraste, WorkflowStore tenta preservar execuções abertas.

**Reprodução:** persistir uma Skill aguardando retorno, depois criar o número máximo de runs mais novos (120), com IDs/escopos válidos, reabrir e procurar a primeira; tentar confirmar ou reconciliar workflow pai. **Esperado:** somente fechadas são elegíveis à limpeza; ao atingir capacidade de abertas, bloquear nova criação com aviso. **Observado:** `takeLast` descarta por idade, não por resolução. **Impacto:** perda de tarefa/estado de aprovação e vínculo do workflow, possível impossibilidade de retoma. Também há limite de leitura de 4 MiB sem orçamento explícito na escrita (:156–162).

**Correção/regressão:** preservar abertas sob cap/admissão, ref integrity com fluxo/tarefa e arquivar fechadas; teste 121 registros com antiga pendente, reabertura e resposta delegada tardia, arquivo acima de 4 MiB. **Coordenação:** núcleos SkillStore/Workflows, Activity/Resultados apenas devem refletir estado.

### AUD-PER-03 — Recuperação silenciosa de estado pode sobrescrever dados após erro de leitura

**Alta · C.**
**Evidência:** `K/CodexBridge.kt:338–345`, `CodexStore.load`, converte erro (JSON inválido, limite de 256 KiB, IO) no estado novo, e `K/CodexRunner.kt:52–71` sempre salva ao carregar. `K/IntegrationsRunner.kt` usa store de integração com defaults em leitura falha (`K/Integrations.kt:85–87`); `K/HelenaChat.kt:1248–1282` converte erro de conversa em Conversation vazia; :1217–1237 a próxima gravação substitui o registro. `K/WorkflowEngine.kt:390` possui recuperação de biblioteca de definições com default. Não significa que tudo compartilhe a mesma estratégia de journal: o grafo usa validação e gravação própria.

**Reprodução:** em cópia de dados, sem token real, salvar estado de perfil/pareamento com ID válido, interromper/truncar JSON; iniciar loader Codex e comparar bytes antes/depois. Injetar erro transitório de leitura de conversa e enviar nova mensagem. **Esperado:** arquivo ruim preservado/quarentena, erro explícito, tentativa de snapshot válido; não salvar defaults em cima sem consentimento. **Observado:** caminho de fallback salta para estado vazio e o `save` do load Codex é incondicional. Para conversa, próxima escrita é o gatilho da perda. **Impacto:** perda de perfis, associação de projeto, nonce de retorno, conversa; fica impossível diferenciar estado novo de falha de leitura.

**Correção/regressão:** resultado tipado Loaded/Missing/Corrupt/IOFailure; não escrever fallback em modo recovery; backup validado, checksums e migração testada. Fixtures de truncamento, excesso de bytes, IO temporário, versão desconhecida; compare preservar bytes e manter associação opaca. **Coordenação:** sem alteração unilateral do formato; integrador coordena compatibilidade com dados reais A14.

### AUD-PER-04 — Entrega de workflow pode ser marcada feita mesmo quando gravação falha

**Alta · C.**
**Evidência:** `K/WorkflowEngine.kt:1004–1025`, `complete/deliver`, primeiro marca DONE/result; captura qualquer Exception (menos cancel) como false; em seguida sempre `delivered=true` e texto de conversa inexistente. `K/WorkflowRunner.kt:57–59` delega a inserção do resultado; `K/HelenaChat.kt:406–426`, `appendOffice`, é a porta de persistência/escopo da conversa.

**Reprodução:** fake WorkflowPort com conversa existente que lança IOException na primeira entrega e aceita segunda; concluir fluxo, recarregar e tentar reconciliar. **Esperado:** entrega pendente, retentativa idempotente pelo officeId; diferenciar thread removida de falha IO. **Observado:** `delivered=true` impede nova tentativa; mensagem atribui erro à remoção da conversa. O resultado ainda está no run (se store funcionou), logo não afirmo perda total. **Impacto:** usuário pode esperar indefinidamente no chat e precisar procurar workspace; diagnóstico incorreto. **Correção/regressão:** resultado tipado Persisted/ThreadMissing/TransientFailure, apenas dois primeiros terminais; teste falha antes/depois de commit, retries sem duplicação, thread removida, resultado atrasado. **Coordenação:** status de Resultados/chat; não duplicar saída em UI.

---

## 4. WebView, downloads, histórico e comunicação assistida

### AUD-WEB-01 — Script de download pode ser chamado sem gesto do usuário

**Alta · E (P5 no script extraído, mock de DOM/rede) + C (publicação nativa).**
**Evidência:** `K/TabDownloadScript.kt:14–41`, `install`, expõe `window.__lcDownloads.queue` e chama `postMessage` sem verificar gesto; :46–65 verifica isTrusted/recentTap **apenas** no listener de click e wrapper de anchor. `K/AccountBrowser.kt:153–159,267–294`, `downloadPage/configureBlobDownloads`, exige WebView visível, frame principal, host permitido/origem e UUID; não comprova gesto nessa mensagem. :192–196 publica em Downloads/laCreme no API 29+. O script permite data: e blob da mesma origem, não leitura arbitrária de disco.

**Reprodução executada:** extrair literalmente install da string Kotlin, substituir interpolação pelos valores reais (`laCremeDownloads`, 134217728), carregar em Node vm com mock da página, `fetch` local/falso e listener que registra chamadas; sem clique, chamar `window.__lcDownloads.queue('data:text/plain,test','synthetic.txt')`. P5 verificou true, 1 fetch e 1 postMessage com zero cliques. Próximo teste Android com página sintética autorizada confirma se arquivo é publicado. **Esperado:** download mediado por gesto verificável ou autorização explícita; **observado:** a parte JS já dispara mensagem sem gesto e o receptor não exige evidência independente. Não publiquei arquivo no Android.

**Impacto:** origem WebView autorizada, inclusive script de terceiro executado nessa origem, pode iniciar downloads não solicitados, ocupar armazenamento ou colocar arquivo enganoso em Downloads. Não implica instalação automática de APK, acesso à credencial, ou leitura de outro perfil. Ampliar embeddedHosts amplia privilégios desse bridge.

**Correção/regressão:** política separada de hosts de navegação, login, downloads e automação; confirmar downloads iniciados sem ação nativa recente, aplicar limite de origem/volume, validar nome/tipo, fila e assinatura da operação no lado nativo; nunca confiar em timestamp gerado pelo JS. Testar script direto, iframe, outra origem, login, background, data/blob/URL, mídia e APK — salvar nunca significa instalar. **Coordenação:** ponto de conflito prioritário com frente abas. Não abrir hosts antes de limitar bridge e testar sessão/gestos.

### AUD-WEB-02 — Download fica bloqueado se o serviço não ficar pronto

**Alta · C · Disponibilidade/retomada.**
**Evidência:** `K/AccountBrowser.kt:162–172` adiciona tab.id a activeDownloads antes de iniciar serviço. A limpeza reside no finally do bloco :212–215 ou quando `BackgroundTasks.start` retorna null (:217–221). `K/BackgroundTasks.kt:96–146`, `start`, devolve Job, mas aguarda `ready.await()` com timeout (:114–127); no timeout (ou cancelamento antes de ready) **não executa block**, grava PAUSED/terminal e termina. `downloadFromView` :235 retorna imediatamente enquanto a tab estiver em activeDownloads.

**Reprodução:** mock do serviço foreground que aceita start, mas nunca sinaliza ready (não uma exceção imediata). Iniciar download com backgroundId/API≥29; esperar timeout e tentar novamente na mesma aba. Variante: cancelar ao preparar serviço. **Esperado:** activeDownloads liberado, estado de aba Pausado/Falha retomável, retry funcional. **Observado:** fica retido porque finally está dentro de bloco que não começou; nova tentativa é suprimida. **Impacto:** aba aparenta transferência e recusa retry até limpeza/restart do processo, embora activity center tenha pausado.

**Correção/regressão:** associar ownership do guard ao Job externo com finalização em todos os caminhos, inclusive antes de entrar no bloco; reconcile notice conforme estado do serviço e tratar cancelamento como distinct. Testar timeout, null job, exceção, sucesso, pausa e tentativas concorrentes; arquivo parcial deve ser limpo. **Coordenação:** frente abas toca diretamente download/estado; Activity Center/painéis visuais precisam mesma verdade.

### AUD-WEB-03 — Blob desconhecido é materializado inteiro antes do limite nativo

**Média · C (alocação) / H (OOM real).**
**Evidência:** `K/TabDownloadScript.kt:22–32`, `queue`, lê headers e faz `response.blob()` inteiro; content-length ausente vira zero, portanto cap não protege esse caso. Retém promise/blob até leitura/expiração. `K/AccountBrowser.kt:297–347`, `readPageDownload`, só depois recebe size e valida 1..MaxWebBlobBytes, extrai pedaços base64. `K/TabDownloads.kt:158` cap 128 MiB. Contenção de payload após materialização não é contenção de pico de RAM.

**Reprodução:** em página controlada, fornecer blob/fetch sem tamanho e com payload acima do cap, registrar heap/pico de renderer antes de callback nativo. Emulação leve com stream interrompido, dispositivo com dados sintéticos graduais, sem forçar OOM no aparelho principal. **Esperado:** abortar stream ao alcançar limite antes de materializar payload inteiro. **Observado:** fluxo JS materializa antes de validação nativa; OOM, GC ou queda de renderer permanecem hipóteses, não medições.

**Impacto:** arquivos grandes (vídeos, ZIP/APK) podem pressionar renderer e processo, agravar alternância de abas. **Correção/regressão:** streaming limitado por bytes (ReadableStream/abort), não acumular mais que o necessário, budget por origem e processo, liberar handles no cancelamento/erro. Testar content-length falso/ausente, acima do cap, revogação instantânea, dois requests, memory trim. **Coordenação:** frente abas/download, medir antes de aumentar limite.

### AUD-HIS-01 — Carga e gravação de conversa inteiras tornam histórico crescente caro

**Média · C (estrutura) / H (ANR).**
**Evidência:** `K/HelenaChat.kt:1217–1237`, `save`, monta todo JSONArray de entries e grava inteiro em SharedPreferences; `loadConversation` :1248–1282 lê e reconstrói conversa; `K/HistoryDrawer.kt:31–35,187–190` busca em conversas por texto. Limitar contexto de API não limita armazenamento/parse da conversa. 
**Reprodução:** fixture com dezenas de threads e milhares de mensagens sintéticas (sem perfil real), digitar pesquisa repetida, alternar thread, salvar mensagem e medir frame/heap. **Esperado:** paginação/caches e trabalho IO fora da UI; consumo proporcional a janela carregada. **Observado:** serialização inteira e buscas em múltiplos registros; custo estrutural cresce com conteúdo, não há demonstrativo de travamento físico. **Impacto:** lentidão, GC, risco de falha de gravação em aparelho modesto. 
**Correção/regressão:** indexar metadados/pesquisa incremental, paginar mensagens, preservar ordem/ID/rascunho com store compatível e migração; teste 100 threads, texto Unicode, pesquisa rápida/cancelada, thread excluída, troca e morte de processo. **Coordenação:** histórico/gesto frente visual; não sacrificar identidade e persistência para reduzir custo.

---

## 5. Caminhos auditados que não devem ser confundidos com operação real

### Matriz de integração

| Capacidade | Caminho rastreado na fonte | Estado que a evidência permite afirmar |
|---|---|---|
| @codex / seleção | Chat → `OrchestrationUi` → `CodexRunner` (solicitação/perfil/projeto) → `CodexPlan` → `WorkflowRunner/Engine` | Rota existe; aprova argumentos exatos do Tool, não execução livre. Dedup e escopo pendente têm problemas acima; nenhuma aprovação real no aparelho. |
| Exportação e controle Termux | Asset `app/src/main/assets/helena-bridge.zip` → exportador/pareamento → CLI `control.js start/status/stop` / intent RUN_COMMAND → retorno associado a nonce → `CodexRunner.load/applyControl` | Asset comparado à fonte e executado em Linux isolado; não atualiza instalação privada do Termux só pelo APK. Permissão RUN_COMMAND, presença de Termux e runtime são pré-condições. Sem comprovação de intent/resposta física. |
| MCP | `IntegrationsRunner` → `McpClient` initialize/list/call (JSON/SSE) → HTTP loopback autenticado → Node server/jobs | Smoke real do asset, demo JSON/SSE e suíte passaram. Sessão anterior destruída por novo initialize (P4); resposta antiga protegida de outra sessão. |
| Codex real | `jobs.iniciar` → `codex-mode` → `codex/adapter` (runtime Termux validado, home perfil privado, capabilities/login, CLI/app-server/JSONL) → consulta → entrega | Mocks e fixture integrada passam; execução verdadeira na nuvem **não testada**. Linux não satisfaz runtime Termux. Status desconhecido não é "sem limite"; aceitar não é concluir. |
| Quota/falhas de rede | Preflight, status, classificação de erro, pausa/recibo, estados CHECK/LIMIT | Testes sintéticos passam nas classificações e P3 mostra dedup. Timeout e recuperação de UI têm falhas. Sem cota ou queda de rede real da conta. |
| Simular | `jobs.js:108–111`: contagem de palavras/caracteres, identificação explícita | Operação local realmente executada na auditoria, **sem IA**; não serve para demonstrar Codex. |
| Equipe/pedidos | `OrchestrationUi.kt:131–185` reconhecimento determinístico; `Orchestration.kt:99,309` casos conhecidos/composição; `WorkflowRunner` expande plano | Capacidade delimitada a gramática/casos e etapas. `parseModelPlan` em `Orchestration.kt:611` tem definição, mas não há chamada em produção (busca de referências). Não contar como planejador autônomo por IA. |
| Skill/API/local/aba | `SkillRunner.kt:148–170,253–320` projeto/contexto e seleção de executor; `WorkflowEngine` aprovação → execução → reconciliação → resultados | APIs/modelo local têm rotas implementadas; não chamadas reais nesta auditoria. Worker WEB_ASSISTED significa preparar briefing, aguardar envio/retorno humano. Não é controle remoto autônomo do site. |
| Terminal | `TerminalController.kt` efeitos para preparar/aprovar/retomar/cancelar local; controle Termux por canal específico | O Terminal de laCreme é interface de comandos/efeitos do escritório, não emulador shell nem acesso genérico de Helena ao ambiente Termux. Não confundir simulador/briefing com comando executado. |
| Segundo Cérebro | `BrainStore` import/hash/journal → análise/ledger → revisão/commit → scoped recall/contexto | Rotas de importação, propostas, lixeira e revisão implementadas. Protege nós vinculados/legado ao remover; o fluxo não aprova todas as propostas automaticamente. Defeitos específicos de scope, dedup, original e segurança acima. |
| Histórico | `HelenaChat.kt:485–592,1217–1282`, freshThreadKey → primeira mensagem real registra thread → save/load por escopo; `HistoryDrawer` | Intenção de não poluir histórico com conversa vazia confirmada, chave de rascunho e threads existem. Persistência no A14 e migração real não provadas. |
| WebView por perfil | `Workspace.kt:9–35` Provider/AccountTab.profile; `AccountBrowser` profiles, lifecycle, file chooser, download, renderer recovery | Código usa perfil por tab.id e depende do suporte do WebView. Cookies/login após segundo plano/morte do processo, chooser e retomada não executados fisicamente. Scripts de download sintéticos não provam publicação por MediaStore. |
| Gemini / Copilot / CUSTOM | `Workspace.kt:9–35` embeddedHosts vazio; usesInternalBrowser exige suporte profiles e hosts | **Uma limitação conhecida**, não três bugs independentes: não usam navegador embutido via essa regra; caminho é navegador externo, não sessão WebView isolada no app. Não prometer login, upload, retorno ou isolamento por perfil nesses sites. |

### Salvaguardas reais encontradas

- O destino da ponte se vincula a identidade de instância/perfil e deve corresponder aos argumentos. O smoke do asset exigiu token e encontrou permissão 0600; o pareamento não é simplesmente uma URL pública.
- Aprovação de ferramenta usa hash do contrato e argumentos exatos; parâmetros limitados, schema e comando com lista de ações, não string de shell livre. A etapa real é diferente de simulação. Validações do adaptador e testes de caminhos/symlinks limitam riscos.
- Recibo persistente de ID/hash/estado evita reenviar após incerteza, sem reter prompt inteiro. Não apagar essas defesas ao corrigir AUD-COD-04/06. Respostas atrasadas não são distribuídas por sessão diferente (P4).
- Segredos de integração são referenciados pelo cofre do Android; o token da ponte privada continua sob responsabilidade do Termux. Revogar no app retira seu acesso local; **não equivale** a rotacionar token no Termux. Uma revogação de segurança exige também procedimento de stop/revogação/renovação do outro lado. Não testar contra conta real.
- A ponte oficial diferencia fila, execução, final, indisponibilidade e incerteza; não apresenta a ferramenta de contagem como chamada de IA. O APK pode conter bridge nova e Termux continuar com ponte antiga: versão do pacote ≠ versão efetivamente em execução.
- Há proteções no download contra nomes/caminhos inválidos, host/origem e frame principal, duplicação concorrente, limites de bytes e exclusão de temporário; os problemas acima estão nas bordas dessas proteções, não na ausência total delas.
- `BrainStore.kt:59–119` protege referências compartilhadas ao mover para lixeira, exige original íntegro ao restaurar, faz commit antes de limpar purgados. `readDocument` compara digest. Isso contribui para consistência, mas não resolve os casos de referência e reimportação listados.
- Final de workflow e vínculo a conversa usam ID estável, reduzindo duplicação. Não afirmar entrega confirmada se port falha (AUD-PER-04).

### Verificações não confirmadas e hipóteses de risco

Estes pontos **não são defeitos reproduzidos** e não devem entrar como novas correções obrigatórias sem medir:

1. **H-MEM-01 — Grafo e layout.** `K/BrainStore.kt:42–45` recarrega journal e indexa projetos, `K/BrainPersistence.kt:108` desserializa snapshot; `K/SkillRunner.kt:148–155` obtém links + grafo scoped, pelo `K/WorkflowRunner.kt:155–163` (também ao montar prévia). `K/BrainAtlasLayout.kt:172–177` faz proposals × busca de arestas e :201–218 empacotamento espiral com teste de todos os já colocados; grade espacial reduz custo típico, mas densidade/skew podem degradar. Layout é separado da UI em parte do caminho; não inferir freeze só por loop. Benchmark 50/250/1000 nós, densidades variadas, proposals, import e preview concurrentes; medir tempo de parse/layout, heap e frames. Considerar cache versionado/índice de arestas/IO apenas se medição justificar.
2. **H-MEM-02 — WebView sob pressão.** `K/AccountBrowser.kt:383–390` trimViews(1) conserva visible/focused/file/login/transfers; várias protegidas podem sobreviver ao cap nominal. `onRenderProcessGone` :815 e :1081 mostra rota de recovery, não prova preservação de sessão. Testar PSS/renderer, trimMemory, rotação, chooser e transfer em segundo plano, restauração de aba e separação de perfis. Sem medição física ou previsão numérica de RAM. Não resolver descartando WebView de ação ativa sem salvar estado.
3. **H-MEM-03 — Crescimento de runs em RAM e IO repetido.** `K/WorkflowEngine.kt:406–408` mantém runs em memória e `saveRuns` (:230–236) poda apenas arquivo. Confirmar se outros caminhos limpam; criar muitos runs e medir antes/depois de restart. Limitações de arquivos provadas por estrutura em AUD-PER-01/02; duração de GC e OOM ainda hipóteses.
4. **H-HIS-01 — Gesto e rascunhos.** `K/HistoryDrawer.kt:60–102` gesto/velocidade em pixels com tratamento de fim; verificar cancelamento do pointer, drawer fechado rápido, densidade/gestos concorrentes. `HelenaChat.kt:503–542,585–592`: selectThread preserva fresh draft, troca de projeto tem lógica distinta; fresh marker pode manter rascunho invisível até retornar. Não afirmar perda de rascunho sem reprodução. Verificar voltar de app e matar processo durante edição, conversa nova vazia, arquivada/excluída e migração do legado.
5. **H-SEC-01 — Ampliação de hosts.** `Workspace.kt:9–35` + `AccountBrowser.kt:153–159,267–294` acoplam host de navegação ao de bridge. Além de AUD-WEB-01, ampliar pode injetar script e bridge em login de provedores que não são os excluídos atuais. Avaliar redirects, autenticação, upload/chooser, regra de origem exata e perfil; nunca resolver o problema abrindo wildcard, desabilitando TLS ou compartilhando cookie. Sem conta/teste web real.
6. **H-MCP-01 — Alteração concorrente de configuração.** Aprovação hash-bound protege argumentos e schema; `K/Mcp.kt:59–63` normaliza destino para display e há cache de esquema. Testar troca/revogação de registro entre prévia e envio, URL com query/destino, sessão nova e retornos antigos. Não encontrei evidência de que a ponte oficial execute perfil/destino divergente; validação Node é defesa adicional. Não declarar exploração.
7. **L-ORQ-01 — Composição genérica e ações externas.** O planejador por modelo está desconectado da execução produtiva (busca de referências); rota determinística não é defeito se a interface explicita o limite. Nenhuma prova de que qualquer pedido livre seja decomposto corretamente, de que site externo foi operado automaticamente, ou de que retorno manual prove origem IA. Não ampliar agente antes de corrigir estados e entradas.

---

## 6. Recomendações para integração das três frentes (sem alterações nesta auditoria)

**P0 (bloqueadores da confiança):** AUD-SEC-01 e AUD-BRN-01: fronteira de dados única, teste capturando requisição com marcador fictício. AUD-ORQ-01/02 e AUD-MCP-01: máquina de estados/envio/cancelamento, relação com etapa, teste durante sessão ativa sem destruição; manter dedup e isolamento de retornos. AUD-PER-01/02/03/04: escrita legível, retenção de abertos, erro recuperável e entrega idempotente. AUD-WEB-01 deve ser resolvido antes de ampliar origens privilegiadas.

**P1:** AUD-COD-02/03/04/05/06/07, AUD-ORQ-03, AUD-BRN-02/03, AUD-WEB-02/03. Priorizar essas regressões sobre adicionar novas ferramentas e automações. AUD-HIS-01: medir antes de migrar storage por performance.

**Responsabilidades sugeridas:** motor/ponte/persistência sob cuidador do núcleo/integrador; visual consome a verdade do estado, não calcula outra por sua conta; abas controla origem, perfis, download e ciclo de vida. IDs cruzam de propósito os pontos de interface, mas o relatório não toma posse de arquivos das outras duas missões. Revisão de contrato antes de alterar ponte, formatos, permissões ou credenciais; não mudar versão/applicationId/assinatura por esta auditoria. Uma correção de função não deve exigir refazer tela inteira.

**Critérios para considerar uma operação real concluída:** pedido do projeto/thread corretos + texto/perfil/destino/contrato aprovados + envio correlacionado + resposta textual final válida (não status/placeholder) + persistência recuperável + entrega correta idempotente. Para cancelamento, confirmar o que foi cancelado, não presumir reversão. Para worker assistido, só considerar comprovado o que usuário entregou ou integração mediu — label não é prova.

## 7. Execução e resultados verificáveis

### Ambiente e preservação

- Linux isolado; runtime OpenJDK 21.0.13.1 sem javac; Node v24.24.0. SDK Android 35, ADB, kotlinc e Gradle local indisponíveis. O Gradle Wrapper está presente no pacote, mas depende da distribuição 8.10.2.
- ZIP íntegro: `unzip -t` sem erro; SHA-256 do ZIP `6ce15731178225abd27d3b99fe48f09ec87dc1b89e2192bf6396d9a0bba4f736`.
- 406 arquivos na base original, 34.971 linhas Kotlin de produção e 43 arquivos Kotlin de teste no diretório app/src/test (410 linhas contendo @Test; contagem textual, não quantidade de testes executados).
- Extraí o input e criei cópia separada para testes; o harness/Gradle só foram tentados nessa cópia. Home temporário para bridge, uso de loopback, Node sem proxy e dados sintéticos. Nenhum segredo real recebido/usado. O processo do smoke foi parado; diretórios privados fictícios removidos. Comparei SHA-256 por arquivo, e os 406 originais continuam byte a byte iguais.
- Fórmula de conferência em workspace (nomes correspondem à organização usada):

```bash
unzip -t upload/laCreme_084_Kit_3_frentes\(1\).zip
# captura inicial, antes de auditoria/testes
(cd audit-input/HelenaAndroid && find . -type f -print0 | sort -z |
  xargs -0 sha256sum > ../../source-before.sha256)
# verificação final
(cd audit-input/HelenaAndroid && sha256sum -c ../../source-before.sha256)
# 406 OK; nenhum arquivo novo, removido ou diferente na origem
```

### Comandos e resultados novos (não do documento histórico)

Comandos relativos à cópia `HelenaAndroid` salvo indicação. Para os scripts Node foi desabilitado proxy de ambiente (`NODE_USE_ENV_PROXY=0`) e usado HOME isolado.

| Comando / procedimento | Resultado observado desta execução | Abrangência/limitação |
|---|---|---|
| `bash gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` | **Bloqueado**, exit 1; download de Gradle 8.10.2 falhou com `java.net.SocketException: Network is unreachable`. | Não compilou Kotlin, não executou teste JVM, build ou lint. |
| Dentro de `tools/jvm-harness`: `EXCLUDE="DelegationRuntime OfficeRuntime" bash run_jvm_tests.sh ../.. /tmp/lacreme-audit-jvm $(cat tests_runnable.txt)` | **Bloqueado**: ausência de javac/compilador Kotlin. | Nenhuma aprovação obtida por harness; exclusões são da tentativa de harness, não testes passados. |
| `NODE_USE_ENV_PROXY=0 node --test tools/helena-bridge/bridge.test.js tools/helena-bridge/codex/adapter.test.js docs/083_C/control.test.js` | **32/32 PASS**, 0 fail, 0 cancelled, 0 skipped, 0 todo; 2628,5 ms | Node da ponte, adaptador e controlador; inclui mocks do ambiente Codex, não comunicação real com conta. |
| `NODE_USE_ENV_PROXY=0 node tools/test-mcp-demo.js` | Exit 0; «mcp-demo-server e lacreme-cli: OK (JSON e SSE)» | Transporte demo local. |
| `NODE_USE_ENV_PROXY=0 node tools/test-media-turns.js` | Exit 0; 6 simulated transcript checks passed. | Transcript simulado, não áudio/site real. |
| `NODE_USE_ENV_PROXY=0 node tools/test-tab-downloads.js` | Exit 0; start, duplicate suppression, bytes e retry em sprite.png, projeto.zip, build.apk, anuncio.mp4. | Quatro casos simulados; não exercita Android MediaStore/FGS, WebView real, consentimento nem autorização de APK. |
| `NODE_USE_ENV_PROXY=0 node docs/083_C/merged-fixture.js` | Exit 0; «B+C OK com Codex falso». | Runtime/execução sintéticos, integração bridge/adaptador. |
| `NODE_USE_ENV_PROXY=0 node docs/083_C/pos-merge.js` | **Falhou**, exit 1; ERR_ASSERTION em :74 esperava `autenticado == 'sim'`. | A fixture tenta reproduzir HOME/PREFIX mas o runtime do adaptador exige prefixo privado Termux e Node dentro dele. Linux não satisfaz; mesma classe de limitação reconhecida no integrado. Não afirmar bug de login real, nem marcar PASS. |
| Extrair asset e executar CLI real `control.js start/status/stop audit-export default` em home descartável; cliente MCP local | **PASS do smoke**, token 0600, instância idêntica em status, cinco tools, simular = 2 palavras/13 caracteres; tentativa iniciar retornou `HELENA:NOT_INSTALLED indisponivel Confira antes de reenviar.`; stop = stopped. | Bridge exportada funcional em controle local; runtime real recusa Linux, nenhuma conta/acesso na nuvem. Status auth=desconhecido/cota=desconhecida/origem=erro. |
| Probes adicionais P1–P4 usando módulos Node originais (abaixo) | **4 comportamentos verificáveis**: BUSY após 512, timeout 4.507 ms, retry mesmo ID não executa, sessão antiga 404 e nova CHECK. | Executores falsos; P3 é proteção idempotente que expõe lacuna de retoma, não falha da deduplicação. |
| Probe P5 extraindo script Kotlin original para VM Node | **Reproduzido**: chamada sem clique → 1 mensagem bridge + 1 fetch. | Mock DOM/rede; parte JS verdadeira, publicação nativa não avaliada. |
| P6 cálculo UTF-8 | 8.640.000 bytes > limite de 6.291.456 bytes | Prova aritmética do limite inconsistente, não execução Java/Kotlin. |

**JVM e ignorados:** não obtive contagem de casos Android/JUnit executados, aprovados ou ignorados nesta rodada pois execução nem iniciou. O repositório contém casos condicionais por `Assume.assumeTrue` (e.g. `Integrations079Test.kt:231,265`, `FunctionalStabilizationTest.kt:84`, `GenesisTest.kt:106`); não atribuí estado sem rodá-los. O número histórico de **407 aprovados e 3 ignorados**, mais 11 avisos de lint, pertence a `docs/INTEGRADO_083.md`, não a esta auditoria. **0 skips na suíte Node nova**, distintos de outros scripts e testes bloqueados. Não somei transcript checks e quatro casos de download aos 32 testes unitários.

### Verificação do asset exportado

- Arquivo correto: `HelenaAndroid/app/src/main/assets/helena-bridge.zip`.
- SHA-256: `60e30cbb9759f14410f310f0106457b97a40caff6f32e4dbf654fe064b8342b1`.
- Extraído em diretório independente, prefixo `helena-bridge/`; comparei entradas com `tools/helena-bridge/` por bytes. **15 de 15 arquivos exportados iguais, nenhuma entrada extra**, excluídos intencionalmente `bridge.test.js`, `codex/adapter.test.js` e `codex/fixture.js` dos 18 arquivos-fonte. Isso confirma correspondência do artefato ao código fornecido, não que o usuário já instalou essa versão no Termux.
- Controle em Linux sem runtime privado foi exercitado justamente para conferir comportamento degradado e recusa segura. Não foi alterado check de runtime para fingir Termux.

### Probes reproduzíveis (scripts descartáveis, sem alterar fonte)

Abaixo, material de reprodução dentro do único relatório, não arquivo adicional entregue. Executar somente em cópia de teste (com Node 24, HOME temporário e sem credenciais reais). Os nomes `test-copy/HelenaAndroid` e `exported-bridge/helena-bridge` correspondem à árvore usada. As asserções são as que foram executadas; saída reproduzível pode variar no tempo exato e nas mensagens de erro adicionais. Nenhum script contém segredo; tokens são gerados no diretório temporário e não impressos.

**P1–P4.** Salvar o bloco em `audit-probes.js` fora da árvore do aplicativo; executar `NODE_USE_ENV_PROXY=0 node audit-probes.js`.

```javascript
'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs'), os=require('node:os'), path=require('node:path');
const sleep=require('node:timers/promises').setTimeout;
const ROOT=path.resolve('test-copy/HelenaAndroid');
const jobs=require(ROOT+'/tools/helena-bridge/jobs');
const bridge=require(ROOT+'/tools/helena-bridge/server');
const mode=require(ROOT+'/tools/helena-bridge/codex-mode');
const {store}=require(ROOT+'/tools/helena-bridge/private');
const connect=require(ROOT+'/docs/083_C/client');
(async()=>{
  let executions=0;
  let j=jobs('audit',async()=>{executions++;return 'OK'},1000,1);
  for(let i=0;i<512;i++){
    let r=await j.call('s','iniciar',{destino:'audit',tarefa:'id'+i,texto:'texto sintetico'});
    assert.equal(r.isError,false);
    await new Promise(setImmediate);
  }
  await sleep(20);j.sweep();
  const old=await j.call('s','consultar',{destino:'audit',tarefa:'id0'});
  const full=await j.call('s','iniciar',{destino:'audit',tarefa:'new',texto:'texto sintetico'});
  assert.match(old.content[0].text,/expirado/);assert.match(full.content[0].text,/BUSY/);assert.equal(executions,512);
  console.log('P1: 512 respostas executadas, expiradas; nova tarefa =',full.content[0].text);
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'audit-probe-'));
  try{
    const s=store('projeto-a','default',home);
    const m=mode(s,()=>({
      status:async({signal})=>{await sleep(5000,undefined,{signal});return{perfil:'default',autenticado:'sim',cota:'disponivel',origem:'app-server'}},
      run:async()=>({text:'texto final sintetico'}),close:async()=>{}
    }));
    const start=Date.now(),st=await m.status();
    assert.equal(st.autenticado,'desconhecido');assert.equal(st.cota,'desconhecida');
    console.log('P2: status simulado de 5000ms interrompido em',Date.now()-start,'ms ->',st.autenticado,st.cota);
    await m.close();
    let n=0;
    const m2=mode(s,()=>({
      status:async()=>({perfil:'default',autenticado:'sim',cota:'disponivel',origem:'app-server'}),
      run:async()=>{n++;throw Object.assign(new Error('synthetic limit'),{code:'LIMIT',uncertain:true});},close:async()=>{}
    }));
    const a=bridge('projeto-a',m2.run,2000,1000,{mode:m2,token:s.token(true)});
    try {
      const c=await connect({url:'http://127.0.0.1:'+await a.listen()+'/mcp',destino:a.target},a.token);
      await c.call('iniciar','quota-test','texto sintetico');
      const result=await c.final('quota-test');
      assert.equal(result.structuredContent.situacao,'incerto');assert.match(result.content[0].text,/HELENA:LIMIT/);
      assert.equal(s.paused(),'?');
      await c.call('estado_codex');assert.equal(s.paused(),null);
      const retry=await c.call('iniciar','quota-test','texto sintetico');assert.equal(retry.isError,true);
      console.log('P3: 429 pos-envio ->',result.structuredContent.situacao,'; depois de status disponivel, mesmo ID ->',retry.content[0].text,'; chamadas efetivas =',n);
    }finally{a.close();await m2.close()}
    const m3=mode(s,()=>({
      status:async()=>({perfil:'default',autenticado:'sim',cota:'disponivel',origem:'app-server'}),
      run:async()=>({text:'resposta sintetica disponivel'}),close:async()=>{}
    }));
    const b=bridge('projeto-a',m3.run,2000,1000,{mode:m3,token:s.token()});
    try{
      const info={url:'http://127.0.0.1:'+await b.listen()+'/mcp',destino:b.target};
      const c=await connect(info,b.token);
      await c.call('iniciar','drop-test','texto sintetico');
      const r=await c.final('drop-test');assert.equal(r.structuredContent.pronto,true);
      const c2=await connect(info,b.token);
      await assert.rejects(c.call('consultar','drop-test'),/404/);
      const changed=await c2.call('consultar','drop-test');assert.equal(changed.isError,true);
      console.log('P4: resposta concluida na antiga sessao; segunda inicializacao => antiga 404; nova',changed.content[0].text);
    }finally{b.close();await m3.close()}
  }finally{fs.rmSync(home,{recursive:true,force:true})}
})().catch(e=>{console.error(e);process.exitCode=1});
```

Saída registrada:
```text
P1: 512 respostas executadas, expiradas; nova tarefa = HELENA:BUSY indisponivel
P2: status simulado de 5000ms interrompido em 4507 ms -> desconhecido desconhecida
P3: 429 pos-envio -> incerto ; depois de status disponivel, mesmo ID -> HELENA:LIMIT incerto Confira antes de reenviar. ; chamadas efetivas = 1
P4: resposta concluida na antiga sessao; segunda inicializacao => antiga 404; nova HELENA:CHECK incerto
```

**P5.** Salvar em `web-probe.cjs`; `node web-probe.cjs`. Probe da funcionalidade JavaScript, sem WebView nativa.

```javascript
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const p='test-copy/HelenaAndroid/app/src/main/java/br/com/helena/TabDownloadScript.kt';
const s=fs.readFileSync(p,'utf8').split('val install = """')[1].split('""".trimIndent()')[0].replaceAll('$Bridge','laCremeDownloads').replaceAll('$MaxWebBlobBytes','134217728');
let taps=0,posts=[],fetched=0;
function Anchor(){}; Anchor.prototype.click=function(){taps++};
const w={laCremeDownloads:{postMessage(p){posts.push(JSON.parse(p));}}};w.top=w;
vm.runInNewContext(s,{window:w,document:{addEventListener(){}},HTMLAnchorElement:Anchor,URL,location:{origin:'https://example.invalid'},crypto:require('node:crypto').webcrypto,performance,fetch:async()=>{fetched++;return {ok:true,headers:{get:()=>null},blob:async()=>new Blob(['test'])}},setTimeout:()=>0});
assert.equal(w.__lcDownloads.queue('data:text/plain,test','synthetic.txt'),true);assert.equal(taps,0);assert.equal(posts.length,1);assert.equal(fetched,1);console.log('P5: script real extraído; nenhum clique; queue() publicou mensagem de download e iniciou fetch em mock.');
```

Saída: `P5: script real extraído; nenhum clique; queue() publicou mensagem de download e iniciou fetch em mock.`

**P6.** Cálculo independente dos limites do WorkflowStore:
```python
print(len(('漢' * 6000 * 8 * 60).encode('utf-8')), 6 * 1024 * 1024)
# 8640000 6291456
```

**Smoke do asset.** Extrair `test-copy/HelenaAndroid/app/src/main/assets/helena-bridge.zip` para `exported-bridge/`; salvar o bloco em `asset-smoke.js` e rodar `NODE_USE_ENV_PROXY=0 node asset-smoke.js`. O teste lê token gerado apenas para autenticar o cliente mock e confere permissão, sem exibi-lo.

```javascript
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),os=require('node:os'),path=require('node:path'),assert=require('node:assert/strict');
const connect=require('./test-copy/HelenaAndroid/docs/083_C/client');
const d=fs.mkdtempSync(path.join(os.tmpdir(),'asset-test-'));
const env={HOME:d,TMPDIR:d,PATH:path.dirname(process.execPath),NODE_USE_ENV_PROXY:'0'};
const p=path.resolve('exported-bridge/helena-bridge/control.js');
function cmd(op){return JSON.parse(execFileSync(process.execPath,[p,op,'audit-export','default'],{env,encoding:'utf8',timeout:10000}));}
(async()=>{try{
  const s=cmd('start');assert.equal(s.state,'ready'); assert.equal(cmd('status').instance,s.instance);
  const tokenPath=path.join(d,'.helena-083/audit-export/default/token');
  const token=fs.readFileSync(tokenPath,'utf8');assert.equal(fs.statSync(tokenPath).mode&0o777,0o600);
  const c=await connect(s,token);const st=await c.call('estado_codex');
  console.log('Asset real: control start/status concordam; token 0600; MCP tools 5; conta:',st.structuredContent.autenticado,'cota:',st.structuredContent.cota,'origem:',st.structuredContent.origem);
  const r=await c.call('simular',undefined,'teste isolado');assert.equal(r.structuredContent.palavras,2);
  console.log('simular:',JSON.stringify(r.structuredContent));
  // Linux runtime refuses before spawning Codex.
  const r0=await c.call('iniciar','sem-runtime','teste isolado');assert.equal(r0.structuredContent.tarefa,'sem-runtime');
  const r1=await c.final('sem-runtime');assert.equal(r1.isError,true);console.log('sem runtime Termux:',r1.content[0].text);
} finally {try{const stop=cmd('stop');console.log('stop:',stop.state);assert.equal(stop.state,'stopped')} finally{fs.rmSync(d,{recursive:true,force:true})}}})().catch(e=>{console.error(e);process.exitCode=1})
```

## 8. Cinco verificações físicas extras (A14 / Android isolado)

Executá-las **depois** das correções de maior impacto e dos testes JVM, preferencialmente em perfil/app de teste e dados sintéticos. Backup verificado antes; não apagar dados reais nem testar credenciais reais durante esta auditoria.

1. **Instalação/migração e continuidade:** compilar/testar assinatura compatível em ambiente isolado; usar cópia exportada de dados de teste da 0.8.2/0.8.3, atualizar preservando applicationId e dados; conferir projetos, vínculos, conversas/rascunhos, perfis opacos, tarefas e execuções; fechar/matar processo e confirmar tudo sem reconstrução ou perda. Testar estado corrompido isolado (AUD-PER-01/02/03/04).
2. **Helena↔Termux↔MCP↔Codex:** exportar e instalar ponte de teste, conferir hash/versão, RUN_COMMAND, nonce, start/status/stop e pareamento. Validar no mock local de Codex: aprovação exata duas vezes, troca A/B, cancelamento nos três pontos, status lento, perda de rede, cota, Testar durante execução, revisão pós-Codex, respostas tardias. Somente o proprietário poderá posteriormente autorizar validação real de assinatura; sem conta real neste conjunto.
3. **Abas/sessões/download:** duas abas mesmo provedor com perfis sintéticos independentes, login/logout, voltar, rotação, chooser, background/renderer kill; publicar .png/.zip/.apk/.mp4 locais sintéticos, interromper/cancelar serviço antes de ready, retry, duplicação e ponte sem gesto. Confirmar nomes/bytes, arquivos parciais, ausência de instalação automática. Gemini/Copilot/CUSTOM navegador externo conforme limitação, não abrir hosts amplos para "passar".
4. **Grafo/Memória:** importar Markdown repetido (inclusive global→projeto), original ausente, trash/restore, exclusão por projeto, substituição de decisão e fonte fora de escopo; consultar localmente e interceptar requisição fake com marcador fictício de token (nenhum segredo verdadeiro). Gerar 50/250/1000 nós e medir layout/parse/revisão no A14.
5. **Performance e experiência sob carga:** combinar 4+ abas de teste, download/chooser ativo, grafo grande, dezenas de conversas e runs em aberto; registrar PSS/RSS (app e renderer, não somente heap Java), tempos de primeiro frame e ANR pelo Android Studio/adb. Repetir histórico/gesto, nova conversa vazia, rascunho após processo e entrega de workflow. Comparar base e correção em mesma carga, sem forçar OOM no perfil real.

**Conclusão final:** o contrato foi respeitado e a fonte não foi alterada. Os testes possíveis demonstram consistência do asset e 32 testes Node aprovados, além dos probes adicionais; também demonstram comportamentos que requerem correção ou recuperação explícita. A ausência de SDK/compiladores, runtime Termux e teste físico impede certificar o APK ou afirmar operação de IA real, migração ou isolamento de sessões no A14. O critério de aceite da próxima integração deve ser o estado comprovado por envio, retorno e persistência — não a presença do botão nem o texto «Concluído».
