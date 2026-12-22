# Pendências e revisão · 0.7.8

## Tabela da REVISAO_0.7.7_para_0.7.8

| Item | Teste executado | Evidência | Correção aplicada | Validação física restante |
|---|---|---|---|---|
| **Terminal e projeto** (Alta) | `Terminal077Test` (19, inalterados): `nothingIsReadBeforeAuthorizationAndRevocationBlocksAgain`, `auroraAndAuroraIINeverSeeEachOther`, `processRecreationSignalsInterruptionAndNeverResends`; novo `terminalFlowCommandsRespectAuthorizationScopeAndPreview` | 0 falhas; ID de Aurora em Aurora II: "Nenhuma execução"; `fluxos` sem autorização não lista nada | Comandos `fluxos`/`fluxo` reutilizam a autorização por sessão e o escopo por ID | Autorizar Aurora, trocar para Aurora II, consultar ID da origem; reiniciar e confirmar novo pedido de autorização |
| **Tarefa do zEric** (Alta) | `zEricBriefingFromTerminalKeepsAssistedFlowAndRecordsOneOfOne`, `officeReturnGoesToTheOriginConversation`; novos `updateTemplateRunsEnd…`, `appKilledBeforeAndAfterSend…`, `cancelExplainsManualSend…`; teste Android de troca e reabertura | Uma tarefa, 1/1, entrega única na conversa de origem; reabertura encontra o mesmo ID; cancelar explica envio manual | Aprovação por hash do texto; ID reservado antes do efeito; reencontro da tarefa pelo texto; Conferência necessária quando há dúvida | Duplo toque em Aprovar, segunda conversa, troca de projeto e encerrar pelos recentes com a aba real |
| **Skills e memória** (Alta) | `Skills076Test` (17); novos `memoryExcerptsStayOut…`, `validationBlocks…`, `briefingDeclaresDataInputs…` | Ativação por projeto exigida (botão Ativar explícito); memória fora sem consentimento; registrado ≠ sugestões em seções separadas; sugestões do Terminal só preenchem | Entradas `(dados)` delimitadas; saídas não concedem permissão nem ativam skill | Conferir na tela de aprovação com memória real e conversa sem consentimento |
| **Recuperação** (Alta) | `appKilledBeforeAndAfterSend…`, `localStepInterrupted…`, `providerFailures…`, `taskCompletionOnlySuggestsOnce…`, `cancelExplains…LateReturn…` | Nada retomado sozinho; sem efeito repetido; sem sucesso sem resultado (etapa só conclui com texto da skill ou da tarefa) | Gravação atômica antes/depois de cada efeito; reconciliação de PREPARING/RUNNING/REPLY; conferência humana | Encerrar o app em cada ponto (antes de aprovar, após aprovar, aguardando resposta) e reabrir |
| **Atualização e backup** (Alta) | `Regression074Test` (backup v4), `PortableBackupTest`, novos `backupV5CarriesFlowDefinitionsOnlyAndV4StillReads`, `recordsRoundTripAndRestoreDisablesTriggersWithoutRuns`, `oldSkillRunRecordsDecode…` | v5 só com fluxos; v4/legado lidos; gatilhos desligados; sem execuções; consentimentos não restaurados | Backup versão 5 (`workflows/definitions.json`); painel de backup atualizado | Atualizar por cima da 0.7.7 oficial, exportar e restaurar num perfil de teste |
| **Segundo plano e recursos** (Média) | `Regression074Test` (074-05/06), `providerFailuresPauseRespectWait…` | 503/429/rede/térmica nomeados; espera do 429 respeitada; nenhum provedor trocado | Tipo de falha e `retryAt` gravados na execução de skill e no fluxo | Provedor real com limite e A14 frio; pausa térmica real |
| **Mídia e downloads** (Média) | `node tools/test-tab-downloads.js`, `node tools/test-media-turns.js`, `TabDownloadsTest`, `ImageVideoJobTest` | Saídas 0; sem alteração nesses arquivos | Nenhuma (preservado). Fluxos de texto não exigem provedor de mídia | Imagem→vídeo entre abas e downloads sem duplicação no A14 |
| **Interface** (Média) | Renders Robolectric (9 capturas) + testes Android de jornada, troca e fonte 130% | `docs/renders_0.7.8/` | 4 ajustes de UI encontrados nas capturas (ver TEST_REPORT) | Teclado, 3 botões, gestos, TalkBack, fonte grande, modo avião e saída longa no aparelho |

Base comparada: 266 → 289 testes, 0 falhas, 3 ignorados; lint 18 avisos, 1 informativo, 0 erros (iguais); aviso `quadraticBezierTo` em BrainScreen.kt mantido. O 429 do Maven é do ambiente de compilação. O script de espelho externo não acompanha o ZIP.

## Auditoria da base 0.7.7 (achados e tratamento)

- A confirmação do SkillRunner era "dispara e esquece": quem chamava não sabia se o Skills Engine recusou. Agora `confirmAndStart` devolve o motivo; a tela de Skills mantém o comportamento anterior.
- Falhas de skill guardavam só o texto: sem tipo (503/429/rede/térmica) nem horário de nova tentativa. Agora ficam registrados, sem o texto do provedor.
- `appendOffice` descartava em silêncio a entrega quando a conversa de origem tinha sido apagada. Para fluxos, a entrega confere a conversa antes e, se ela não existe, guarda o resultado em Resultados com aviso.
- No Terminal, o texto entre aspas ia para a primeira entrada da skill mesmo se fosse de dados; agora vai para a primeira entrada de texto.
- O briefing misturava "registrado" e "sugestões" quando recebia os dois; agora cada um tem a sua seção (versão 1.1.0).

## Pendências abertas

- **Validação física no A14** (CHECKLIST_A14_0.7.8.md): ergonomia, TalkBack, aba real do zEric, interrupções reais e aquecimento.
- **Fluxos salvos antes de uma atualização de skill** pedem revisão no editor ("versão mudou"); execuções em andamento com versão antiga precisam ser canceladas e reiniciadas. Isso é proposital (versão congelada).
- A sugestão de fluxo no chat usa palavras-chave simples (nome do fluxo, "preparar atualização", "revisão offline"). Não usa modelo.
- Resultado final consolidado é limitado a 12.000 caracteres; saídas a 6.000 e dados entre etapas a 3.000, com aviso de truncamento.
- Fluxos paralelos, condicionais, agendados por horário, CLI externa, MCP e agentes avançados ficam para a 0.7.9.
- Capturas Robolectric não confirmam fontes reais, insets e teclado.
