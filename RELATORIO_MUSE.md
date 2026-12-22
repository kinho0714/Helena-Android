# RELATORIO_MUSE · laCreme 0.8.5 (frente técnica)

Base: HelenaAndroid 0.8.4.1 preview 57. Kit recebido `laCreme_085_MUSE_0_05lr.zip`
SHA-256 `3818522ccf8e629273551b9d8e35789e1ecbe7e6a6c068e0e318118f8591f9db`.
Claude: visual. Codex: integração final, compilação, assinatura e versão do app
(0.8.5 preview 58 se livre). Esta frente não alterou Gradle, versão, assinatura,
Manifest, dependências, nomes públicos nem arquivos visuais do Claude.
Copilot não foi tocado. Nenhum provedor novo, Studio ou rotação de contas.

Cota Muse (semanal gratuita, renova 26/12 17:57 America/Sao_Paulo), marcador inteiro:
início 3% · após auditorias paralelas 4% · após bloco da ponte 5% ·
blocos Kotlin 5% · auditoria estática independente e correções 6%.

Ambiente de execução desta frente: Node 24.22.1 e Python 3.12. **Sem Java, Gradle
ou Android SDK**: testes Node foram executados de verdade; testes Kotlin foram
preparados e **não executados**; nenhum teste em aparelho é reivindicado.

## Arquivos alterados/novos (32, todos da frente Muse)

Ponte JS/MD (`tools/helena-bridge/`): `README.md`, `codex-mode.js`, `control.js`,
`jobs.js`, `private.js`, `server.js`, `codex/adapter.js`, `codex/adapter.test.js`,
`codex/capabilities.js`, `codex/jsonl.js`, `codex/runtime.js`, novo `muse085.test.js`.
Asset regenerado: `app/src/main/assets/helena-bridge.zip`.
Kotlin (`app/src/main/java/br/com/helena/`): `AccountBrowser.kt`, `BrainStore.kt`,
`BrowserNavigation.kt`, `CodexBridge.kt`, `CodexPlan.kt`, `CodexProfiles.kt`,
`CodexRunner.kt`, `HelenaChat.kt`, `ProjectScope.kt`, `Skills.kt`,
`TabDownloadScript.kt`, `WorkflowEngine.kt`, `WorkflowRunner.kt`, `Workspace.kt`,
`MainActivity.kt` (só lógica), `PersonalOsRunner.kt`, `SkillStore.kt`.
Testes Kotlin: `Codex083Test.kt` (expectativas da nova origem explícita e do
caminho Codex), novo `Muse085Test.kt`. Nenhum arquivo removido.

## 1. Ponte Termux/Codex (P0)

- `REFERENCIA_R4/ponte.patch` conferido e integrado na fonte com `git apply`
  (runtime/capabilities/jsonl). Os CJS não foram executados; são evidência.
- `runtime.js`: preload `libtermux-exec.so` validado (sem symlink, dono, modo,
  diretório privado). Prefixo Termux desconhecido falha alto (`UNSUPPORTED`),
  nunca degrada em silêncio para o EACCES; alias `/data/user/0/...` aceito com
  caminho canônico; lib ausente vira `UNSUPPORTED`, não erro cru.
- `capabilities.js`: tolerâncias R3 estreitas preservadas. `unified_exec stable
  true` é capacidade **presente e contida** (shell_tool/shell_snapshot falsos,
  sandbox read-only, approval never, parser estrito), não ausente.
  `unified_exec_zsh_fork` e `shell_zsh_fork` agora são verificados (true recusa).
  `TRUE` maiúsculo não é mais lido como false. Segunda verificação no perfil
  real preservada.
- `jsonl.js`: só o aviso Code Mode exato, uma vez, pré-turno. Sem inferir
  resposta/conclusão. Os 10 casos verify da R4 + negativos extras estão em
  `muse085.test.js`.
- Fila (AUD-COD-04): admissão só por saturação temporária (8 na fila, antes de
  reservar); retenção separada (máx. 512 respostas terminais, expira a mais
  antiga; registro expirado só sai da memória se o recibo persistente cobre a
  idempotência — reuso vira CHECK, nunca reexecuta; sem recibo fica tombstone
  com sessão+hash). Recibos em disco não são apagados.
- Retomada (AUD-COD-06): falha certamente pré-envio (`uncertain=false`) permite
  reenfileirar mesmo ID+hash+sessão, recibo volta a `incerto` antes; hash
  diferente = CONFLICT; incerto nunca reexecuta; após restart continua CHECK.
- Atestação de restrito: `estado_codex` ganha `restrito` booleano estrito,
  `true` só quando `inspect()` confirmou restrições naquela verificação.
  Ponte antiga sem o campo = false no Android (envio direto recusado).
- Versão da ponte 0.8.5 em `control.js`, README e `serverInfo`. A resposta
  `ready` traz `versao` gravada pelo processo ativo (distingue exportada ×
  instalada em disco × ativa); parser Kotlin aceita e valida o campo.
- Asset regenerado por allowlist explícita dos 16 arquivos de produção, raiz
  `helena-bridge/`, sem testes/fixture/credenciais. SHA-256 novo:
  `ac7d3180b018a9d018b33595bd71201c3b4d5ab25ea40a241be103a0f6e567a1`
  (anterior `99c8c862c77ab36dd677ed3753d7cbf348690b1960036e07384b8d26d3b21b47`).
  Cada entrada comparada byte a byte com a fonte; ZIP extraído em diretório
  limpo respondeu `control.js versao` = 0.8.5 e todos os JS passaram em
  `node --check`. Hashes (12 hex) dos 3 arquivos do patch: runtime
  `d25c27963f3e`, capabilities `167d2b9a08bf`, jsonl `5bd0429bdd27`.

### Migração da ponte (atualização, backup, reversão)

1. Parar cada perfil/par em uso (`perfil stop <perfil>`). Extrair por cima do
   serviço rodando não troca o processo ativo.
2. Backup: `cp -a ~/helena-bridge ~/helena-bridge.bak-0.8.4.1`.
3. Extrair o ZIP novo só em `~/helena-bridge`, iniciar, conferir
   `control.js versao` (disco) e o campo `versao` do `ready` (processo ativo),
   além de instância nova.
4. Reversão: parar, restaurar a cópia `.bak-*`, iniciar, conferir versão ativa.
5. Pareamentos, chave-mestra, recibos e logins vivem em `~/.helena-083` e nos
   diretórios de autenticação, fora do ZIP: preservados, sem reparear e sem
   reinstalar a cada projeto. Não apagar recibos para liberar espaço.

## 2. Título, dedup e autorização (P0)

- Título (`CodexPlan.kt`): final limitado a `MaxWorkflowNameLength` (prefixo de
  18 + até 42 da primeira linha), sem controles ISO e sem surrogate órfão.
  Pedido, inputs, hash e dedup intactos. Corrige 61–66 (primeira linha ≥43
  nem criava plano). Legado persistido 61–66, se existir no aparelho, continua
  pendência declarada (sem truncar no decode).
- Origem explícita: `CodexAsk.explicit` só para `@codex[/perfil]` digitado.
  Seletor armado, `Codex:` e frase natural nascem inelegíveis ao direto.
- Dedup (AUD-COD-07): `requestHash` SHA-256 do pedido integral persistido no
  run; identidade inclui projeto, conversa, perfil e destino. Duplo toque com
  pedido >1200 não cria dois runs. Legado sem hash usa o critério antigo.
  Mensagem de dedup no `propose` corrigida (não diz mais "preparei, aprove"
  para run reaproveitado).
- Tela genérica de fluxos não aprova mais run com `follow` (só caminho Codex,
  `approveTool(viaCodex=true)`), mesmo com hash válido.

## 3. Envio direto @codex (motor; UI é do Claude, ligação é do Codex)

Contrato entregue em `CodexRunner`:
`internal fun envioDiretoAtivo(projectId: String, profile: String): Boolean` e
`internal suspend fun definirEnvioDireto(projectId: String, profile: String, ativo: Boolean): Boolean`.
Falha fechado em tudo:

- Ativar exige perfil autorizado no projeto, aprovação manual prévia registrada
  nesse projeto+perfil (primeiro uso mantém revisão), canal VERIFIED nesta
  sessão, `restrito=true` atestado, auth `sim`, cota fora do limite. Sem isso,
  `false` e nada persistido. Concessão persistida em `CodexState.direct` com
  binding destino+instância+servidor+schemaHash e epoch; arquivo antigo sem o
  campo = sem concessão; registro malformado/sem autorização cai na leitura.
- Elegível só: `@codex` explícito, etapa única `iniciar` sem revisão, inputs
  exatos destino/tarefa/texto, sem contexto privado automático, binding igual,
  projeto/conversa ainda os da decisão. Anexo/segredo/custo/publicação não são
  classificados por palavras: a garantia é estrutural (etapa única, executor
  restrito atestado) + bloqueios existentes de credencial. Cota desconhecida é
  indicada na mensagem de envio; limite bloqueia.
- Mesmo caminho auditável: plano pendente persistido → prévia/hash →
  `approvePlan`+`approveTool`. Intenção gravada antes de transmitir
  (`BridgeFollow.directEpoch` + callId/fingerprint do motor). Duplo toque e
  repetição após queda: dedup + versão + CHECK, nunca reenvio.
- Revogação: invalida epoch/par em memória antes de carregar/persistir; portão
  de envio revalida concessão/epoch/projeto/conversa e o epoch é reconferido
  sob o lock do motor no ato da reserva, antes de transmitir. Revogar até a
  reserva bloqueia; depois dela o envio está em transmissão e revogar não o
  desfaz (cancelar é o caminho). Se a gravação da revogação falhar,
  retorna `false` mas a sessão continua fechada; risco residual de reviver
  após reinício se nunca gravou — declarar na UI.
- Mudança de destino/instância/servidor/schema, troca de conta/perfil/projeto:
  inelegível, volta ao cartão manual. Revogar perfil/projeto ou remover perfil
  limpa concessão e aprovação manual do par.
- Sem atestação `restrito` (ponte antiga), `definirEnvioDireto(true)` retorna
  `false`: a UI não deve simular disponibilidade (`disponivel=false`).

Pontos de ligação para o Codex na integração:
1. `Visual085Envio(ativo, disponivel, aoAlterar)` do Claude ligado a
   `envioDiretoAtivo`/`definirEnvioDireto`, com estado observável atualizado na
   troca de projeto/perfil e na revogação; compositor mostrando perfil+projeto
   ativos antes do envio; explicação de primeiro uso (consumo possível, limite
   desconhecido, revogação) no controle do Claude.
2. `BridgeAssetVersion` em `IntegrationsScreen.kt` (arquivo do Claude):
   atualizar para `"0.8.5"` para casar com o asset novo.
3. `ATUALIZAR_TERMUX.md` (fora da frente Muse): alinhar com a seção de
   migração acima (parar, backup, versão ativa, reversão).
4. Versão do app 0.8.5 preview 58, build, lint e assinatura.

## 4. Integridade de dados, cérebro, web, abas, Gemini, cancelamento

- AUD-PER-03 (parcial): `CodexStore` corrompido vai para quarentena
  `codex-v1.json.corrupt-<ts>`, bytes preservados e `save` recusado; conversa
  corrompida é marcada e a próxima gravação não sobrescreve (aviso na tela).
  Pendente: mesmo tratamento em Integrations/HelenaThreads/definições de
  workflow.
- AUD-PER-04: exceção de gravação na entrega não marca `delivered`; fica
  pendente e retenta ao reabrir, com officeId estável anti-duplicação. Só
  conversa ausente (false sem exceção) é terminal.
- AUD-PER-02: `encodeSkillRuns` nunca poda execuções abertas; fechadas ocupam
  o restante do teto de 120.
- AUD-BRN-01: `forSpace` preserva inativos/ocultos (antes `withoutInactive()`
  era no-op em escopo de projeto) e o Markdown bruto é bloqueado pela aresta
  "documento original", não só pelo `legacyId` do dedup.
- AUD-BRN-03 (parcial): reimportação idêntica repara original
  ausente/corrompido. Pendente: `restart` de análise na reimportação (diálogo
  é visual; motor não deve zerar ledger sem pedido explícito).
- BRN-04: `BrainStore.setActive(ids, active)` em lote atômico (uma carga/uma
  gravação, ID inexistente recusa o lote). Seleção múltipla é ligação visual.
- AUD-WEB-01: script de download exige gesto confiável recente (clique
  `isTrusted`) ou chamada nativa do download listener; página não inicia
  sozinha e `prepare` forjado só prepara aviso. AUD-WEB-03: leitura em fluxo
  com `getReader()`+`AbortController`, teto durante a leitura; `blob()` só
  como fallback com tamanho declarado dentro do teto. AUD-WEB-02: guard de download
  liberado quando o bloco de fundo nunca executa (timeout antes de ready),
  com retry.
- H-SEC-01: `bridgeHosts` separado de `allowedHosts`; login
  (`auth.openai.com`, `auth0.openai.com`, `auth.muse.ai`,
  `accounts.google.com`) nunca recebe ponte/script; provedores não-nativos
  (Gemini, Muse, Grok, Mistral, Qwen, OpenRouter, Outro site) têm
  `bridgeHosts` vazio. Sem wildcard, sem cópia de cookie, sem falsificar agente.
- Gemini: motor expõe `geminiOptions(apiConfigured, apiFreeConfirmed)` com as
  três opções (aba sem login / conta no navegador, sessão não transfere, troca
  de conta = outra aba/perfil / API Helena sem promessa de cota pela
  assinatura). UI e retorno ao projeto (origem em `AccountTab`) são ligação
  pendente; Muse e seu perfil preservados.
- Cancelamento: resposta local tardia de tentativa cancelada ou de
  projeto/conversa trocados não grava nem executa efeito (fencing por job +
  projeto + conversa). MED-01: tarefa legada sem origem registrada não adota conversa na entrega,
  nos controles nem no Hoje (`taskThreadOrNull`).

## 5. Cobertura por ID

Corrigido nesta frente: ponte divergente R4, título, AUD-COD-04, AUD-COD-06,
AUD-COD-07 (hash integral + destino), AUD-PER-02, AUD-PER-04, AUD-BRN-01,
BRN-04 (motor), AUD-WEB-01/02/03, H-SEC-01, confirmação repetida para
`@codex` elegível com concessão (sem desligar aprovações globalmente).
Parcial: AUD-PER-03, AUD-BRN-03, AUD-COD-03 (verificação fresca + binding de
instância/schema no direto; canal manual já reverificava), AUD-ORQ-03 (sem
regressão; reindexação ao sumir run continua pendente), H-MCP-01 (binding
destino/instância/schema no direto; query de MCP genérico continua fora),
Gemini (motor), cancelamento local.
Sem alteração, pendência declarada: AUD-COD-02 (defesas existentes mantidas:
`bridgeFinalText` recusa JSON de controle e a ponte recusa envelope; sem
contrato novo unilateral), AUD-COD-05 (orçamentos de timeout status/execução
seguem incoerentes; status sem atestação fecha o direto), AUD-BRN-02 (status
de substituição em escopo de um salto), AUD-HIS-01 e H-MEM-01/02/03 (medir no
A14 antes de otimizar/migrar), TAB-01/02/03, 003–012 e MED-01 físicos,
P0-FIS, 012-FIS, SVC-01, PAR-01, VIS-01/02/03 (visual), L-ORQ-01.
Fora de escopo: Copilot, novos provedores/contas, paralelismo de agentes,
Studio, chamadas pagas, contas reais.

## 6. Testes

Executados (Node 24.22.1, a partir de `HelenaAndroid/`):
`node --test tools/helena-bridge/muse085.test.js tools/helena-bridge/bridge.test.js
tools/helena-bridge/perfil.test.js tools/helena-bridge/codex/adapter.test.js
docs/083_C/control.test.js` → **42/42, 0 falhas** (6 novos em `muse085.test.js`:
R4 verify, validFlags negativos, termuxExecEnv, tarefa 513, retomada
pré-envio/incerto, schema `restrito`). Asset extraído limpo: `versao` 0.8.5 e
`node --check` em todos os JS.

Preparados, **não executados** (sem Java/Gradle/Android SDK aqui):
`Muse085Test.kt` (11 testes: título 42/43/44/48/80+emoji+multilinha+tab,
origem explícita, `restrito` estrito, concessão decode/revogação, quarentena
do CodexStore, Skills abertas, inativos em escopo, bridgeHosts, invariantes
do script de download, opções Gemini, versão ativa no contrato) e ajustes em
`Codex083Test.kt`. Build/lint/testes Kotlin e validação física no A14 ficam
para a integração do Codex e o roteiro de seis testes da auditoria, sem
reivindicação nesta entrega.
