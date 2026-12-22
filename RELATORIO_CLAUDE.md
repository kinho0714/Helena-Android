# Relatório Claude · 0.8.5 (frente visual)

- **Base:** HelenaAndroid 0.8.4.1, preview 57.
- **Escopo:** só apresentação. Gradle, versão, Manifest, dependências e nomes públicos não mudaram. Nenhum arquivo foi removido, e nenhum arquivo da frente Muse foi tocado.

## Progresso por bloco
1. **Contrato `Visual085Envio`** · concluído.
2. **Cartões de execução no chat** (Codex e Plano da Helena) e chip do Codex · concluído.
3. **Integrações:** executor, conta e aba separados; última verificação; comando do Termux só em Avançado; seletor de provedor com busca (componente) · concluído.
4. **Segundo Cérebro:** remoção em três situações, inativação reversível e lixeira · concluído.
5. **Testes e renders** · concluído.

## Arquivos
| Arquivo | Situação | O que mudou |
|---|---|---|
| `Visual085Envio.kt` | novo | Contrato: `@Composable internal fun Visual085Envio(ativo: Boolean, disponivel: Boolean, aoAlterar: (Boolean) -> Unit)` e `envioLegenda` |
| `Visual085Components.kt` | novo | `Visual085RunCard`, `Visual085Status`, `Visual085Quote`, `Visual085Note`, `Visual085Problem`, `Visual085Monogram`, `Visual085StepNumber`, `visual085RunStatus`, `visual085LastCheck`, `visual085ExecutorGroups` |
| `Visual085Providers.kt` | novo | `Visual085ProviderPicker` (busca), `visual085FilterProviders`, `visual085Matches` |
| `CodexUi.kt` | alterado | `CodexRunCard` redesenhado; `CodexChatChip` com rótulo curto; `CodexCentral` com última verificação, orientação sem comando e comando do Termux em Avançado |
| `OrchestrationUi.kt` | alterado | `OrchestrationPlanContent` no mesmo padrão de cartão (etapas numeradas) |
| `IntegrationsScreen.kt` | alterado | Executores em "No aparelho", "Contas de API" e "Abas assistidas"; linha com estado real e última verificação; origem e destino ao tocar |
| `BrainTrashScreen.kt` | alterado | Confirmação: tudo, nada ou misto; contagens; inativar separado de excluir; lixeira com plural, "Restaurar N itens" como principal e "Excluir de vez" separado |
| `app/src/test/.../Visual085Test.kt` | novo | 4 testes |

### Preservado integralmente
- `codexFromChat`, sem nenhuma alteração.
- Callbacks e efeitos do cartão do Codex: `approve(run, hash)` (habilitado só com hash), `refuse`, `extend`, `replyFor` (esperar limite) e `cancelPlan`.
- A prévia exata (destino e argumentos em monoespaçado) continua no cartão, recolhida em "Dados exatos do envio".
- Problemas (`issues`, `blocking`), ativações e o aviso de cota ficam sempre visíveis, fora de áreas recolhidas.
- Nada aprova por composição; erros e controles não foram ocultados.

## Testes
| Comando | Resultado |
|---|---|
| `gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` | **457 testes, 0 falhas, 3 ignorados** (os mesmos da base); assemble OK; lint **0 erros, 18 avisos** (mesma contagem da base) |
| `Visual085Test` | 4/4: envio falha fechado; última verificação não inventa data; busca de provedor mantém o escolhido e "Outro site"; grupos sem itens vazios |
| Renders Robolectric 360 dp (cópia descartável) | Plano da Helena antes/depois em 100% e 130%. Cartão do Codex (revisão e trabalhando), três estados do Envio direto e seletor. Conferidos visualmente; não vão no ZIP porque `frentes.py` só aceita código |

Diálogos (`AlertDialog`) não são capturados pelo harness. O diálogo de consentimento do Envio e a confirmação da lixeira ficam para conferência no A14.

## Pontos de integração (Codex)
1. **Envio direto:** a Muse fornece `envioDiretoAtivo(projectId, profile)` e `definirEnvioDireto(...)`. A sugestão é colocar o controle em `CodexCentral`, abaixo do resumo, quando o projeto estiver autorizado:
   ```kotlin
   Visual085Envio(ativo = estado, disponivel = authorized && summary.action == null) { quer ->
       scope.launch { estado = codex.definirEnvioDireto(project.id, profileId, quer) && quer }
   }
   ```
   - `estado` deve ser lido de `envioDiretoAtivo` e relido ao trocar perfil ou projeto e ao revogar.
   - Se `definirEnvioDireto` falhar, o estado fica desligado.
   - O componente só chama `aoAlterar(true)` depois de "Permitir" no diálogo; desligar chama `aoAlterar(false)` na hora.
   - Não liguei nada aqui, porque não existe estado real na base.
2. **Seletor de provedor:** em `MainActivity.NewTabDialog` (arquivo da frente Muse), trocar a `Row` horizontal de `FilterChip` por `Visual085ProviderPicker(provider) { provider = it }`.
3. **Cartão do Codex com envio direto ligado:** se a política da Muse pular a prévia, o cartão já mostra o estado de execução ("Enviado · aguardando o Codex", "Trabalhando no pedido"). As mensagens de estado podem ser ajustadas em `visual085RunStatus`.
4. **Reconectar por executor de API ou aba:** não existe ação de backend por entrada (`IntegrationEntry`), por isso não criei botão. Reconectar existe só no Codex.

## Pendências (exatas)
- **Não revisados nesta rodada, por cota:** Hoje, Mais, Workspace, Equipe, Tarefas, Atividade, Skills e Terminal (VIS-02). O padrão novo (`Visual085RunCard`, `Visual085Status`, `visual085LastCheck`) está pronto para reuso.
- **Histórico:** limpeza com confirmação e ações individuais sem apagar tarefas vivas. Não feito.
- **Segundo Cérebro:** grafo, visão geral, zoom e filtros não foram alterados; conferir no A14. Inativação em lote fora do diálogo de remoção (BRN-04) não foi feita.
- **Integrações:** cota já é texto ("não informado" ou "indisponível") e nunca vira zero. Não há barra numérica nova.
- **Teste físico:**
  - 360 dp com fonte 130% e teclado aberto;
  - navegação por gestos e por três botões;
  - diálogo de consentimento do Envio;
  - confirmação mista da lixeira.
