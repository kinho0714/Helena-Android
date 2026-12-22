# Triagem aberta para 0.8.5

Ver evidências, limites e reproduções em docs/084/AUDITORIA_083.md por ID. Nenhum destes itens é dado como resolvido. A 0.8.4.1 tratou AUD-COD-03, AUD-COD-07 e AUD-ORQ-03 (ver TESTES_0841.md); eles continuam listados até a validação física.

- AUD-COD-02 — Validação de retorno permite placeholder como resposta e rejeita JSON legítimo
- AUD-COD-03 — Perfil verificado e schema podem ser restaurados sem validação fresca
- AUD-COD-04 — Limite de 512 registros é permanente durante a vida da ponte
- AUD-COD-05 — Timeout de status cobre apenas uma fração do orçamento do adaptador
- AUD-COD-06 — Retomar após limite pode repetir o ID irrecuperável ou perder follow
- AUD-COD-07 — Deduplicação de plano não inclui perfil e trunca intenção
- AUD-ORQ-03 — Escolha numérica pendente pode agir em projeto anterior
- AUD-BRN-01 — Exclusão de documento no espaço não bloqueia o caminho bruto quando há dedup
- AUD-BRN-02 — Escopo de um salto pode apagar status de substituição e origem
- AUD-BRN-03 — Reimportação duplicada não recupera original indisponível e pode reiniciar análise
- AUD-PER-02 — Histórico de Skills limita por antiguidade sem preservar abertas
- AUD-PER-03 — Recuperação silenciosa de estado pode sobrescrever dados após erro de leitura
- AUD-PER-04 — Entrega de workflow pode ser marcada feita mesmo quando gravação falha
- AUD-WEB-01 — Script de download pode ser chamado sem gesto do usuário
- AUD-WEB-02 — Download fica bloqueado se o serviço não ficar pronto
- AUD-WEB-03 — Blob desconhecido é materializado inteiro antes do limite nativo
- AUD-HIS-01 — Carga e gravação de conversa inteiras tornam histórico crescente caro

Ver ainda docs/084/MUSE/PENDENCIAS.md para redirecionamentos, DNS e testes de origem, e docs/084/CLAUDE/PENDENCIAS.md para componentes antigos e largura de 360 dp no Segundo Cérebro. Validar o custo de gravação redundante no A14.

## Hipóteses e limites a validar
1. **H-MEM-01 — Grafo e layout.** `K/BrainStore.kt:42–45` recarrega journal e indexa projetos, `K/BrainPersistence.kt:108` desserializa snapshot; `K/SkillRunner.kt:148–155` obtém links + grafo scoped, pelo `K/WorkflowRunner.kt:155–163` (também ao montar prévia). `K/BrainAtlasLayout.kt:172–177` faz proposals × busca de arestas e :201–218 empacotamento espiral com teste de todos os já colocados; grade espacial reduz custo típico, mas densidade/skew podem degradar. Layout é separado da UI em parte do caminho; não inferir freeze só por loop. Benchmark 50/250/1000 nós, densidades variadas, proposals, import e preview concurrentes; medir tempo de parse/layout, heap e frames. Considerar cache versionado/índice de arestas/IO apenas se medição justificar.
2. **H-MEM-02 — WebView sob pressão.** `K/AccountBrowser.kt:383–390` trimViews(1) conserva visible/focused/file/login/transfers; várias protegidas podem sobreviver ao cap nominal. `onRenderProcessGone` :815 e :1081 mostra rota de recovery, não prova preservação de sessão. Testar PSS/renderer, trimMemory, rotação, chooser e transfer em segundo plano, restauração de aba e separação de perfis. Sem medição física ou previsão numérica de RAM. Não resolver descartando WebView de ação ativa sem salvar estado.
3. **H-MEM-03 — Crescimento de runs em RAM e IO repetido.** `K/WorkflowEngine.kt:406–408` mantém runs em memória e `saveRuns` (:230–236) poda apenas arquivo. Confirmar se outros caminhos limpam; criar muitos runs e medir antes/depois de restart. Limitações de arquivos provadas por estrutura em AUD-PER-01/02; duração de GC e OOM ainda hipóteses.
4. **H-HIS-01 — Gesto e rascunhos.** `K/HistoryDrawer.kt:60–102` gesto/velocidade em pixels com tratamento de fim; verificar cancelamento do pointer, drawer fechado rápido, densidade/gestos concorrentes. `HelenaChat.kt:503–542,585–592`: selectThread preserva fresh draft, troca de projeto tem lógica distinta; fresh marker pode manter rascunho invisível até retornar. Não afirmar perda de rascunho sem reprodução. Verificar voltar de app e matar processo durante edição, conversa nova vazia, arquivada/excluída e migração do legado.
5. **H-SEC-01 — Ampliação de hosts.** `Workspace.kt:9–35` + `AccountBrowser.kt:153–159,267–294` acoplam host de navegação ao de bridge. Além de AUD-WEB-01, ampliar pode injetar script e bridge em login de provedores que não são os excluídos atuais. Avaliar redirects, autenticação, upload/chooser, regra de origem exata e perfil; nunca resolver o problema abrindo wildcard, desabilitando TLS ou compartilhando cookie. Sem conta/teste web real.
6. **H-MCP-01 — Alteração concorrente de configuração.** Aprovação hash-bound protege argumentos e schema; `K/Mcp.kt:59–63` normaliza destino para display e há cache de esquema. Testar troca/revogação de registro entre prévia e envio, URL com query/destino, sessão nova e retornos antigos. Não encontrei evidência de que a ponte oficial execute perfil/destino divergente; validação Node é defesa adicional. Não declarar exploração.
7. **L-ORQ-01 — Composição genérica e ações externas.** O planejador por modelo está desconectado da execução produtiva (busca de referências); rota determinística não é defeito se a interface explicita o limite. Nenhuma prova de que qualquer pedido livre seja decomposto corretamente, de que site externo foi operado automaticamente, ou de que retorno manual prove origem IA. Não ampliar agente antes de corrigir estados e entradas.

## Acrescentado na 0.8.4.1 (os itens acima continuam valendo)
- **P0-FIS** · Validar no A14:
  - pareamento por código e login Codex real;
  - reinício do Termux pelo Android;
  - dois projetos na mesma conta;
  - duas contas simultâneas.
- **012-FIS** · Repetir "Conceder" no A14 e registrar o resultado de `TermuxDiagnosis`. Nenhuma causa foi afirmada.
- **SVC-01** · O serviço do perfil não é um serviço Android garantido: depois de o Termux ser encerrado, `perfil start` é manual. Avaliar Termux:Boot só com consentimento.
- **PAR-01** · O paralelismo (`HELENA_CODEX_PARALELO`) é só estrutura. Falta medir dois slots no aparelho e definir uma interface para ajustar.
- **VIS-01** · Seletor de provedor com busca e distinção clara entre conta e aba. Não feito.
- **VIS-02** · Revisar Mais/Workspace/Equipe/Tarefas/Atividade (contagens, ações, vazios), Terminal e Skills. Não feito nesta versão.
- **VIS-03** · Grafo:
  - conferir no A14 se o nome do núcleo, agora abaixo dos pontos e em fundo opaco, ficou legível (o render local não reproduz);
  - conferir zoom e seleção.
- **TAB-01** · Gemini: a entrada Google na aba é declarada como não suportada. Se um fluxo oficial de retorno para WebView surgir, reavaliar, sem curinga e sem cópia de cookies.
- **TAB-02** · Muse: confirmar o login completo via `auth.muse.ai` e o retorno a `muse.ai`. Se o retorno usar outro host, levantar evidência antes de ampliar.
- **TAB-03** · Restaurar abas após pressão de memória sem duplicar (003). Há uma camada de carregamento, mas falta medição.
- **BRN-04** · "Tirar da memória ativa" vale por item. Avaliar a ação em lote para seleção múltipla e o efeito em AUD-BRN-01 (o caminho bruto agora também respeita documentos inativos).
- **MED-01** · Tarefas de mídia antigas, sem conversa de origem registrada, adotam a primeira conversa em que aparecem.

## Situação após integração 0.8.5

A lista anterior é a triagem de entrada. Ver INTEGRACAO_085.md, relatórios das duas frentes e TESTES_INTEGRADOS_085.md para o que mudou.

- VIS-02 continua parcial. Hoje, Mais, Workspace, Equipe, Tarefas, Atividade, Skills e Terminal não receberam a revisão geral desta rodada. Histórico completo, grafo/zoom/filtros e inativação em lote fora do diálogo continuam em aberto.
- AUD-PER-03 (outras lojas e definições), AUD-COD-02 e 05 (formatos e prazos), AUD-BRN-02, H-MCP-01 (MCP genérico), AUD-ORQ-03 (reindexação) e desempenho sob pressão continuam em triagem. Reimportação, cancelamento e controles de origem precisam de validação física. O APK não atualiza o processo do Termux.
- Verificar os dois perfis reais, queda do Termux, credenciais, OTP, web, retorno Gemini, projetos, mídia, memória e navegação no A14. Ausência de resposta ou status incerto não justifica reenvio. Sem aprovação de uso normal antes da validação.
- Copilot, contas extras, Studio e paralelismo de agentes continuam fora desta versão.
