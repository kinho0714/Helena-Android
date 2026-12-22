# Manifesto · laCreme 0.8.4.1 (frente Claude)

- **Base:** integrada 0.8.4 (código 56).
- **Versão reservada:** só na variante `helenaPreview`, versionCode **57** e versionName **0.8.4.1** (`app/build.gradle.kts`). Os valores de produção, o applicationId e a assinatura não mudaram.
- **Pacote:** sem APK, caches, chaves, `local.properties` ou `.git`. Nenhuma conta real foi conectada e nada foi publicado.

## Documentos
| Arquivo | Conteúdo |
|---|---|
| `PROGRESSO_0841.md` | Blocos P0a–P0c, P1a, P1b e encerramento |
| `TESTES_0841.md` | Implementado, testado, simulado e pendente de validação física, por ID |
| `ATUALIZAR_TERMUX.md` | Atualização única da ponte, preservando login e perfis |
| `PENDENCIAS_085.md` | Triagem anterior mantida, mais itens da 0.8.4.1 |
| `docs/0841/CODEX_PERFIS.md` | Arquitetura de perfis (várias contas, isolamento, revogação) |
| `docs/0841/renders/` | Renders reais antes/depois (Robolectric, 360 dp, fonte 100% e 130%) |

## Código alterado
### Ponte (Node)
- **Novos:** `tools/helena-bridge/service.js`, `perfil.test.js`.
- **Alterados:** `private.js`, `control.js`, `server.js`, `codex-mode.js`, `README.md`.
- **Asset:** `app/src/main/assets/helena-bridge.zip` foi regenerado a partir da mesma fonte, sem testes nem fixtures (18 arquivos).

### App (Kotlin)
- **Codex:**
  - novo: `CodexProfiles.kt`;
  - alterados: `CodexBridge.kt`, `CodexRunner.kt`, `CodexUi.kt`, `TermuxControl.kt`, `IntegrationsRunner.kt`, `IntegrationsScreen.kt`, `ProjectDesk.kt`, `WorkflowEngine.kt`, `WorkflowRunner.kt`, `OrchestrationUi.kt`.
- **Helena:** `Guard084.kt`, `HelenaApi.kt`, `HelenaChat.kt`, `HelenaChatScreen.kt`, `Genesis.kt`, `HelenaResilience.kt`, `HelenaTools.kt`, `OfficeRouting.kt`, `DelegationPanel.kt`, `ImageVideoControls.kt`, `ImageVideoWorkflow.kt`, `MainActivity.kt`.
- **Abas:** `Workspace.kt` (Muse), `BrowserNavigation.kt`, `MainActivity.kt` (guia federado e camada de carregamento).
- **Segundo Cérebro:** `BrainGraph.kt`, `BrainPersistence.kt`, `BrainStore.kt`, `BrainTrash.kt`, `BrainTrashScreen.kt`, `BrainScreen.kt`, `BrainRelations.kt`, `BrainAtlas.kt`.

### Testes
- **Novos:** `CodexProfiles0841Test`, `CodexProfileE2E0841Test`, `Helena0841Test`, `Brain0841Test`.
- **Ajustados ao contrato novo:** `InternalTabs084Test`, `Codex083Test`.

## Correções preservadas (CORRECOES_084)
- AUD-SEC-01, AUD-ORQ-01, AUD-ORQ-02, AUD-PER-01 e AUD-MCP-01 continuam intactas.
- Os testes delas seguem passando dentro dos 453.
- O filtro de credenciais não foi enfraquecido. Na 004 muda só *o que* vai no envio: o módulo Genesis que disparava o filtro fica de fora.

## Para o chat de integração
- Compilar com `-PhelenaPreview=true`.
- Antes de assinar, conferir se 57 / 0.8.4.1 ainda estão livres.
- Distribuir a ponte junto com `ATUALIZAR_TERMUX.md`.
