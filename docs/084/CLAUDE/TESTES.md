# CLAUDE_084 · Testes

Todos os resultados abaixo são novos, executados nesta sessão sobre a árvore 0.8.3 integrada com as alterações desta entrega. Nenhum resultado antigo foi reaproveitado.

## 1. Execução local (JVM): testes, build e lint

```
bash gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

Rodei com um init script local de espelho do Maven e `--no-configuration-cache`. O script não está no ZIP.

| Etapa | Resultado |
|---|---|
| `testDebugUnitTest` | **415 testes, 0 falhas, 3 ignorados.** A base 0.8.3 tinha 410. Entram os 5 novos de `Visual084Test`. |
| `assembleDebug` | OK. APK de teste gerado e **não distribuído**; fica fora do ZIP. |
| `lintDebug` | **0 erros, 18 avisos.** Todos já existiam e nenhum está nos arquivos desta entrega. Ids: ApplySharedPref, GradleDependency, UsableSpace, AutoboxingStateCreation (LocalModels.kt), ObsoleteSdkInt, SetJavaScriptEnabled e DataExtractionRules. |

### Testes novos em `Visual084Test`

- `tasksNeedingActionComeFirstThenProgressThenDone`
- `codexStepsSeparateInstallPermitConnectPairVerify`
- `teamIsOrderedByWhatNeedsYouAndSummarizedInOneLine`
- `skillSearchIgnoresAccentsAndCase`
- `workspaceShowsRecentFilesAndARealNextAction`

## 2. Simulação: capturas Robolectric

**Ambiente:**
- Robolectric 4.14.1, Compose UI Test, SDK 34, GraphicsMode NATIVE.
- Tela `w360dp-h800dp-xhdpi`.
- Fonte 100% e 130%.

**Como foi feito:**
- O harness ficou numa **cópia descartável** do projeto, com dependências de teste extras. Ele não faz parte da entrega, e o Gradle do app não foi alterado.
- Os dados são fictícios e criados só no armazenamento temporário do teste. Não houve rede nem conta.

As capturas estão em `CAPTURAS/` (WebP compacto):

| # | Tela | Estado |
|---|---|---|
| 01 | Workspace | sem projeto (vazio) |
| 02 | Workspace | projeto ativo: retomada, aguardando, arquivos, ferramentas |
| 03 | Workspace | fonte 130% |
| 04 | Workspace | seção Arquivos vazia, com Voltar no topo |
| 05–06 | Skills | biblioteca, busca, histórico; 100% e 130% |
| 07–08 | Integrações | Codex não configurado: passos 1–5, destino, perfil, aviso do Termux; 100% e 130% |
| 09 | Terminal | autorização de alcance pendente |
| 10 | Terminal | saída de comando e histórico |
| 11 | Terminal | fonte 130% |
| 12 | Equipe | vazia |
| 13–14 | Equipe | três pessoas com estados diferentes; 100% e 130% |
| 15 | Equipe | detalhe da pessoa: disponibilidade e permissões |
| 16 | Tarefas | vazia |
| 17–18 | Tarefas | aguardam você, em andamento, concluídas; 100% e 130% |
| 19 | Tarefas | detalhe de tarefa bloqueada (erro): bloqueio, agente, projeto |
| 20–21 | Segundo Cérebro | só leitura, para a proposta em PENDENCIAS.md |

**O que ajustei por causa das capturas:**
- Cabeçalho do Codex empilhado: a 130% o estado espremia o título.
- Botões de autorização do Terminal antes do texto longo: o botão era cortado.
- Origem da skill movida para o texto de apoio: o título quebrava a 130%.
- Ícone na linha "Todos os arquivos".

## 3. Execução física

**Nenhuma.** Não houve aparelho nem emulador nesta sessão.

## 4. O que ficou sem captura, por tela

| Tela | Sem captura | Como foi coberto |
|---|---|---|
| Workspace | gesto Voltar do sistema | só a lógica, via `BackHandler` |
| Workspace | barras do sistema reais | `safeDrawingPadding` no código, sem captura com barras |
| Skills | diálogo de detalhe (`SkillDetailDialog`) e diálogos de ativação e prévia | compilado e revisado no código |
| Terminal | teclado aberto | `imePadding` e rolagem ao abrir o teclado, sem IME real |
| Terminal | comando em execução e cancelamento | — |
| Integrações | Codex nos estados VERIFIED, PAIRING e BLOCKED | só o teste puro |
| Integrações | servidor MCP com detalhes abertos | — |
| Equipe | diálogo de contratação | — |
| Tarefas | etapa MANUAL aguardando resposta | — |
| Tarefas | tarefa concluída aberta no detalhe | — |
