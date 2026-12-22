# Testes 0.8.4.1

Legenda:
- **Implementado**: o código está no ZIP.
- **Testado**: coberto por teste automatizado que passa.
- **Simulado**: exercitado com provedor ou serviço falso, sem conta real.
- **Físico pendente**: exige o Galaxy A14 (Android 15). Ainda não foi validado.

Não há aprovação global: cada item vale só pelo que diz.

## Comandos executados (resultado real)
| Comando | Resultado |
|---|---|
| `bash gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` | **453 testes, 0 falhas, 3 ignorados**; assemble OK; lint **0 erros, 18 avisos** (mesma contagem da 0.8.4) |
| `node --test tools/helena-bridge/perfil.test.js tools/helena-bridge/bridge.test.js docs/083_C/control.test.js tools/helena-bridge/codex/adapter.test.js` | **36/36** |
| Renderização Robolectric 360 dp (cópia descartável com dependências de teste) | Antes e depois em `docs/0841/renders/` |

Os 3 testes ignorados são os mesmos da 0.8.4. O E2E Kotlin↔Node roda quando há Node no ambiente; aqui ele rodou.

Dois testes antigos foram ajustados ao contrato novo, sem afrouxar o que verificam:
- `InternalTabs084Test`: Muse aceita também `auth.muse.ai`, host exato; `www.muse.ai` e `login.muse.ai` continuam externos.
- `Codex083Test`: a única operação nova permitida é `parear`.

## Por ID
| ID | Implementado | Testado | Simulado | Físico pendente |
|---|---|---|---|---|
| **012** Conceder não habilita Conectar | Diagnóstico pelo sistema (`TermuxDiagnosis`, aviso quando a resposta chega em menos de 600 ms "sem mostrar o pedido"), nova leitura em ON_RESUME, "Abrir ajustes do app", alternativa de endereço manual sem RUN_COMMAND | `CodexProfiles0841Test` (texto do diagnóstico) | — | Sim: repetir Conceder no A14. Nenhuma causa é afirmada sem evidência |
| **013** Instalar indicado já instalado | Resumo com uma próxima ação, a partir do estado real (vínculo, canal, autorização). `ready` só confirma o serviço local | `CodexProfiles0841Test` (`codexSummary`) | — | Sim |
| **P0 perfil** (configurar uma vez, reutilizar entre projetos) | `service.js`, `profileStore`, pareamento por código, `/ola`, token por projeto, cofre, `links`/`authorized` | `perfil.test.js` (4), `CodexProfiles0841Test` (vetores iguais aos do Node), `CodexProfileE2E0841Test` | **A_OK/B_OK**, A tardio com B aberto, token de A recusado em B, mesmo ID devolve o resultado sem reenviar, troca de porta e reinício sem acesso novo. Provedor falso, sem conta | Sim: pareamento real, login Codex real e reinício do Termux pelo Android |
| **AUD-COD-03** | Estado "verificado" vira "pronto" ao reabrir | `CodexProfiles0841Test` | — | — |
| **AUD-COD-07** | A deduplicação inclui o perfil e o texto completo | Testes existentes do WorkflowEngine | — | — |
| **AUD-ORQ-03** | Escolha pendente presa a projeto, conversa e prazo de 10 minutos | Testes existentes da orquestração | — | — |
| **011** Exportação incerta | Confirmação com nome, KB e versão; o texto diz que exportar não prova instalação | — | — | Sim |
| **004** Alerta de credencial em "crie uma tarefa" | Causa com evidência: o módulo Genesis 11 tem "Autenticação/OTP: preserve…", que casa com `otp:`. O módulo sai só do envio remoto. Filtros iguais. Origem por categoria e "Tentar só com o pedido" | `Helena0841Test` (pedido limpo, texto do Genesis, ordem das origens, segredo falso) | Segredo falso em pedido, histórico, projeto e memória | Sim: pedido da calculadora em conversa nova e antiga |
| **005** Zero tarefas | "Crie uma tarefa…" abre prévia editável e registra uma tarefa local ao confirmar, sem modelo e sem execução. "Ver tarefa" na conversa. Contadores vêm da mesma lista. A retomada abre a existente | `Helena0841Test` (detecção e duplicação) | — | Sim |
| **006** Calor e cancelamento lento | O cancelamento libera a conversa na hora; o motor nativo encerra depois, e um job antigo não apaga o novo. A pausa térmica diz que nada se repete sob calor e que a nuvem só roda com autorização. "Verificar temperatura e tentar" | `Helena0841Test` (textos e classificação) | Calor simulado pela mensagem de pausa | Sim: nível térmico real e tempo de cancelamento |
| **007** Consulta interna sem confirmação | "Quais IAs…" responde no aparelho em 4 grupos: APIs conectadas, abas assistidas, equipe (prontos e motivo), modelo local | `Helena0841Test` | — | Sim |
| **008** Escopo e títulos repetidos | A resposta diz o escopo. O mesmo título em tipos diferentes é agrupado sem deduplicar. "Busque em todos os projetos …" faz busca global só local (entrada local não entra no histórico remoto) | `Helena0841Test` | — | Sim |
| **009** Ações de imagem em diálogo de texto | As ações só aparecem na conversa de origem, com o pedido identificado. "Usar Wan 2.2" fica oculto em tarefa concluída (antes o botão não fazia nada). Novo "Dispensar" | Compilação e lint | — | Sim |
| **001** Muse em auth.muse.ai | Host exato `auth.muse.ai`, sem curinga, cookie copiado ou agente falso | `Brain0841Test`, `InternalTabs084Test` | — | Sim: login Muse completo |
| **002** Gemini não volta autenticado | Três linhas: entrada Google na aba não suportada, a sessão fica no navegador do aparelho, a alternativa é a API em Integrações. Botões "Voltar à aba" e "Abrir no navegador do aparelho" | `Brain0841Test` (texto) | — | Sim |
| **003** Áreas pretas | Camada imediata "Carregando host…", "Voltando para…" ou "página interrompida". "Recarregar" aparece após 12 s ou na hora quando a página foi interrompida | Compilação | — | Sim: sem evidência de crash. Reabrir aba após pressão de memória |
| **010** Zero elegíveis, mensagens repetidas, lixeira | Motivos agrupados por tipo, com plural certo e sem nome interno. "Tirar da memória ativa", reversível e persistido, sai da busca, da memória, do contexto bruto e da análise, e continua na Biblioteca. Exclusão definitiva só na lixeira, com confirmação própria | `Brain0841Test` (sai da memória, persiste, reverte; arquivo 0.8.4 abre) | — | Sim: lixeira com muitos itens |
| **Biblioteca** | Árvore compacta projeto → documento → seção ("Documento de …" em vez de repetir o título). 360 dp e 130% sem cortes | `Brain0841Test` (árvore) | — | Render antes/depois |
| **Grafo** | O nome do núcleo fica abaixo dos pontos, em fundo opaco | — | — | Sim: o render Robolectric não reproduz a sobreposição vista no A14 |

## Não feito nesta versão (ver PENDENCIAS_085.md)
- Seletor de provedor com busca e separação conta/aba.
- Revisão de Mais/Workspace/Equipe/Tarefas/Atividade, Terminal e Skills.
- Render do diálogo da lixeira: diálogos abrem em janela própria, que o harness não captura.
