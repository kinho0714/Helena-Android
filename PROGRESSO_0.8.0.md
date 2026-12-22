# Progresso · laCreme 0.8.0 Personal OS

Arquivo de retomada. Atualizado a cada etapa. Base: kit 0.7.9 (versionCode 51), árvore em `HelenaAndroid/`.

## Concluído
1. Base reexecutada: 36 classes · 329 testes · 0 falhas · 3 ignorados (igual ao relatório 0.7.9).
2. Núcleo `PersonalOs.kt` (itens, prioridade, escopo, perguntas, respostas, `OsRef`) + `PersonalOs080Test` (10 testes, dois conjuntos de dados).
3. `PersonalOsRunner.kt` (agregação fora da thread principal), `TodayScreen.kt`, destino **Hoje** na barra, menu lateral e menu da Helena.
4. Chat: perguntas de continuidade locais, fontes clicáveis por ID (`ChatSource.ref`, compatível), escolha de espaço que responde de novo.
5. `HelenaChat.switchSpace` (motivo em vez de silêncio), horário por conversa (`updated`), `personalThreads/personalProjects/threadKnown`.
6. Auditoria F1–F8 corrigida (ver docs/AUDITORIA_0.8.0.md); agendamento com ocorrência perdida, sem acúmulo, laço só em primeiro plano, `resume()` no `onStart`.
7. Testes novos de fluxo: demonstração A14 (`personalOsFollowsA14DemoWithoutLeakOrDuplicates080`), MCP (`personalOsShowsMcpApprovalThenUncertainCheck080`), horário (2 testes). F4 falha na 0.7.9 e passa na 0.8.0.
8. Versão: ramo localPreview 0.8.0 (52); outro ramo, pacote e assinatura intactos.
9. Suíte 37 · 343 · 0 · 0 · 3; assembleDebug OK; lint 0 erros / 18 avisos / 1 info (igual à base); scripts Node OK.
10. Renders Robolectric em docs/renders_0.8.0 (6).
11. Docs: PERSONAL_OS, AUDITORIA_0.8.0, TEST_REPORT_0.8.0, PENDENCIAS_0.8.0, CHECKLIST_A14_0.8.0 (blocos do usuário + mapa de estado).

## Arquivos modificados (código)
build.gradle.kts, HelenaChat.kt, HelenaChatScreen.kt, HelenaTools.kt, LaCremeScreens.kt, LaCremeShell.kt, MainActivity.kt, ProjectDesk.kt, SkillRunner.kt, WorkflowEngine.kt, WorkflowRunner.kt; novos PersonalOs.kt, PersonalOsRunner.kt, TodayScreen.kt; testes PersonalOs080Test.kt, Workflows078Test.kt, Workflows079Test.kt.

12. Docs finais: MAPA_VISUAL_0.8.0, CHANGELOG (raiz e docs), README, ROADMAP (raiz e docs), ARQUIVOS_MODIFICADOS_0.8.0.txt.
13. Pacote laCreme_0.8.0_COMPLETO.zip montado (sem .git, caches, builds, local.properties, APK ou chaves; Helena_Genesis_v1.0.zip e runtime ARM64 mantidos; nenhum arquivo da 0.7.9 ausente; varredura de segredos limpa).
14. Validação em extração limpa: testDebugUnitTest 37 · 343 · 0 · 0 · 3 e assembleDebug OK.

## Próximas tarefas
- Nenhuma no ambiente de desenvolvimento. Restam a assinatura e compilação oficiais (outro ambiente) e o roteiro físico no Galaxy A14 (docs/CHECKLIST_A14_0.8.0.md).
