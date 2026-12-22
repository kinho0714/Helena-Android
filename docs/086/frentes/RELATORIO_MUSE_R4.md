# RELATORIO_MUSE_R4 · laCreme 0.8.6 PRE R4 (frente Muse)

Base consolidada PRE R2 + patch Muse R3, conferida contra `SHA256_BASE.txt`.
Somente perímetro Muse: Brain domínio/persistência (sem telas/visual),
`ProjectStore.kt`, `ImportLedger.kt`, novo `R4Memory.kt`, teste novo
`R4MemoryTest.kt`. Ponte JS, asset, versão, Gradle, manifesto e arquivos de
Claude/Codex intactos. Sem APK, sem contas, sem dados reais.
Cota Muse: início **9%** · fim **10%**.

## Interface congelada

`BrainStore.r4Preview(projectIds, resetMemory)` e
`BrainStore.r4Apply(projectIds, resetMemory, preview)` em `R4Memory.kt`,
assinaturas exatas do contrato. Exatamente um modo por vez; IDs são de
`ProjectDocument`. Prévia legível com escopo, contagens, avisos,
impedimentos e revisão estável (hash de grafo, projetos, ativo, vínculos,
fila de revisão e descartadas). Apply revalida a prévia sob `@Synchronized`,
recusa divergência/escopo inválido/impedimento, retorna resumo só em sucesso
e falha por exceção com mensagem segura. Texto da prévia não é autorização.

## Limpeza, backup e recuperação

- **Remover projetos:** sai da lista ativa (ativo desselecionado com commit),
  arquivo apagado com conferência, nó/documento exclusivo/seções/derivados
  exclusivos removidos, vínculos `space-links-v1` limpos (inclusive órfãos
  que protegiam nós), propostas que referenciam removidos descartadas,
  originais/análises exclusivos apagados. Compartilhados preservados e
  contados na prévia. Abas, contas, chats, integrações, tarefas e arquivos
  externos preservados por contrato.
- **Zerar memória:** conhecimentos, relações, lixeira, revisão, descartadas
  e análises apagados; projetos, arquivos e lista ativa intactos e
  documentos reindexados do zero. Não destrói projetos.
- **Anti-ressurreição:** IDs/chaves/digests removidos ou zerados viram
  tombstones; sincronização (`mergeBrain`), propostas atrasadas e
  reindexação automática de projeto conhecido não recriam o conteúdo.
- **Backup privado:** antes de qualquer mutação, grava em
  `filesDir/second-brain/r4-backups/<data>-<revisão>/` grafo, projetos e
  arquivos, ativo, vínculos, revisão, descartadas e originais, com manifesto
  SHA-256 relido e conferido; original ausente bloqueia. Retenção: 3 mais
  recentes. **Restaurar:** `BrainStore.r4RestoreBackup(nome)` (interno, para
  integrador) verifica o manifesto, repõe projetos por mescla, retira os
  tombstones que a limpeza criou para o conteúdo do backup, mescla memória,
  vínculos, revisão e descartadas sem apagar o que foi criado depois.
- **Interrupção:** intenção persistida após o backup; a próxima carga conclui
  a limpeza idempotentemente antes de qualquer leitura. Intenção/backup
  corrompido vai para quarentena (`.failed-<ts>`) e nunca bloqueia a leitura.

## Reimportação e análise interrompida

Sequência purge→reimportação corrigida distinguindo três casos em
`BrainStore.import`: duplicata ativa (retorna duplicata), item na lixeira
(recusa orientando restaurar por lá) e reimportação explícita após expurgo,
que entra como **nova geração** de identidade (`BrainDocument.generation`,
persistido com compatibilidade para arquivo antigo sem o campo), sem
ressuscitar nós, relações ou propostas da versão descartada. Projeto novo na
memória indexa conteúdo expurgado como geração nova; projeto já conhecido
com documento expurgado não recria nada sozinho após reinício.

Análise: `r4ResumePlan` em `ImportLedger.kt` calcula só as partes faltantes
(ex.: Gemini 503 na parte 1/9 preserva cursor/pendências/ledger e retoma
explicitamente pelo diálogo existente, sem reenvio das concluídas e sem troca
automática de provedor). Documento removido não processa novos lotes: guarda
antes de cada parte e antes da chamada ao provedor, propostas tardias
filtradas por `stage`/`rejectsProposal`, ledger/pendências não gravam para
documento inativo.

## Testes

Novo `R4MemoryTest.kt` (JUnit puro, fixtures fictícias): remoção preservando
compartilhado e outro projeto, tombstones contra sincronização e
reindexação; reset preservando projetos e bloqueando conhecimento zerado;
três casos de reimportação com round-trip de geração e proposta antiga
rejeitada; backup privado round-trip e detecção de adulteração; retomada
503 só com partes faltantes.

**Não executado:** não há JDK/Android SDK neste ambiente, então nenhum teste
Kotlin foi compilado ou rodado aqui — registrado como bloqueio, sem alegação
de teste físico ou de compilação. Auditoria independente estática do diff
conferiu perímetro, assinaturas e tipos; os achados dela (restauração com
tombstones, reindexação automática, intenção corrompida, derivados
exclusivos, backup incompleto/retenção, revisão da prévia, plano de
retomada, deleção conferida) foram corrigidos antes do empacotamento.
Comando para o integrador: `./gradlew :app:testDebugUnitTest --tests "*R4MemoryTest*" --tests "*BrainTrashTest*"`.

## Dependências entre frentes / integração

- Claude: consumir `r4Preview`/`r4Apply` em IO, atualizar UI na thread
  principal; sem stub no retorno.
- Codex: atualizar lista e seleção ao sair de MEMORY sem reativar removidos
  (ativo já é desselecionado na remoção).
- Áreas fora do perímetro que referenciam `projectId` (chats, tarefas,
  skills/fluxos, MCP/Codex, terminal) são preservadas por contrato; a
  maioria já filtra projeto desconhecido. Se a promessa ao usuário for
  exclusão total de conteúdo, essas frentes precisam decidir apagar ou
  anonimizar históricos — não feito aqui por contrato.

## Roteiro curto A14 (após integração, dados fictícios)

1. Criar dois projetos fictícios, vincular conhecimento compartilhado.
2. Prévia de remoção de um deles: conferir contagens/avisos; aplicar;
   confirmar outro projeto, compartilhado, abas e chats intactos.
3. Reimportar Markdown expurgado: entra como documento novo; o mesmo na
   lixeira pede restauração por lá; duplicata ativa é reconhecida.
4. Análise com falha simulada na parte 1: retomar e confirmar que só as
   pendentes são enviadas.
5. Zerar memória: projetos continuam, conhecimentos somem, backup privado
   existe em `second-brain/r4-backups/`.
6. Matar o processo durante uma limpeza e reabrir: estado final consistente,
   sem projeto ressuscitado.

## Arquivos

Alterados: `BrainAnalysis.kt`, `BrainGraph.kt`, `BrainMarkdown.kt`,
`BrainPersistence.kt`, `BrainStore.kt`, `ImportLedger.kt`, `ProjectStore.kt`
(todos em `app/src/main/java/br/com/helena/`). Novos: `R4Memory.kt`,
`app/src/test/java/br/com/helena/R4MemoryTest.kt`. Nenhuma remoção.
Limites: restauração é mescla (não rollback exato); backup privado fica no
armazenamento interno do app; exclusão de arquivo é unlink comum, sem
garantia de apagamento físico em flash.
