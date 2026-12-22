# Roadmap unificado da laCreme

## 0.8.0 · Personal OS em validação

Entrada Hoje com prioridade para o que exige você, troca explícita de espaço com motivo, retomada pelo ID (fluxo, tarefa, skill, proposta, sugestão, conversa), perguntas de continuidade respondidas só com registros locais, agendamento que recupera a ocorrência perdida sem acumular e só verifica com o app visível, e auditoria da base (F1–F8). O aceite depende do teste físico (CHECKLIST_A14_0.8.0.md). A reformulação visual é a próxima rodada (MAPA_VISUAL_0.8.0.md).

## 0.7.9 · Advanced Agent Integration, CLI e MCP em validação

Central de integrações por Workspace (local, API, aba, MCP; pronto só verificado), cliente MCP Streamable HTTP como etapa de fluxo com aprovação do JSON exato, condição, dois ramos locais com junção e agendamento como sugestão, CLI pareada opcional em 127.0.0.1 e comandos `agentes`/`ferramentas`/`sugerir` no Terminal. O aceite depende do teste físico (CHECKLIST_A14_0.7.9.md). Próximos candidatos: OAuth para MCP, retomada SSE por `Last-Event-ID`, mais de dois ramos e agendamento com WorkManager (exige permissão e avaliação de bateria).

## 0.7.8 · Intelligent Workflows em validação

Fluxos lineares por Workspace com editor, dois modelos (atualização com zEric e revisão offline), aprovação do texto exato antes de qualquer envio, reconciliação após reabrir, gatilho por tarefa concluída só como sugestão, comandos `fluxos`/`fluxo` no Terminal e backup versão 5. O aceite depende do teste físico (CHECKLIST_A14_0.7.8.md). CLI externa, MCP, agentes avançados e fluxos paralelos ou condicionais entraram na 0.7.9.

## 0.7.7 · Terminal em validação

Terminal de comandos internos vinculado ao Workspace, com escopo por projeto, autorização por sessão, prévia obrigatória e execução única compartilhada com as Skills. O aceite depende do teste físico (CHECKLIST_A14_0.7.7.md). Fluxos encadeados entraram na 0.7.8. CLI, agentes e MCP ficam para a 0.7.9.

## 0.7.6 · Skills Engine em validação

Biblioteca de skills por projeto, importação segura de SKILL.md, execução com prévia e histórico, três skills nativas e backup versão 4. O aceite depende do teste físico (CHECKLIST_A14_0.7.6.md). Terminal, workflows, CLI e MCP continuam previstos para os próximos marcos.

## 0.7.5 · Workspace em validação

A base 0.7.4 já traz o motor de ferramentas e delegação assistida. Este marco organiza o trabalho por projeto e trata os itens 074-01 a 074-06. O aceite depende do teste físico. Skills Engine continua previsto para 0.7.6. Nenhum componente de Terminal, CLI ou MCP foi antecipado.

## Histórico · 0.7.2 · Inteligência Central e Orquestração

Em validação. A versão conecta seleção de motor, Genesis, busca local de memória aprovada, planejamento do escritório, revisão por grupos, diagnóstico de recursos e transferência assistida. Conferir no Galaxy A14 antes de abrir o marco 0.7.3. Ver HELENA_CORE.md e CHECKLIST_A14_0.7.2.md em docs.

## Base histórica 0.7.1.12

| Estado | Recursos |
|---|---|
| Implementado | UI redesenhada e logotipo LC, projetos e backups portáteis, configuração de abas e APIs, escritório e permissões, fila e serviços em primeiro plano, modelos e runtime ARM64. |
| Parcialmente funcional | Roteamento entre aba, API e funcionário, delegação de imagem, detecção de sessão por provedor, análise semântica do Segundo Cérebro e retomada de benchmarks no aparelho. |
| Não validado no último ciclo físico | Histórico de conversas, limpeza de atividades, ações inferiores em todas as janelas e combinações de navegação, compatibilidade de atualização e regressão completa. Consulte a auditoria desta versão. |

## Versão em teste e próximos marcos

| Versão | Marco | Escopo previsto |
|---|---|---|
| 0.7.1.11 | Functional Stabilization | Reproduzir e corrigir os problemas da base. Validar navegação, sessões, roteamento, memória, laboratório e manutenção dos dados. |
| 0.7.1.12 | Helena Genesis | Identidade modular, escopo por motor, importação orientada e revisão de memória. Validação física pendente. |
| 0.7.2 | Helena Core | Consolidar intenção, planejamento, execução e observabilidade da Helena. |
| 0.7.3 | Connected AI Office e Agent Bridge | Conectar funcionários e agentes com permissões, capacidades declaradas e rastreabilidade. |
| 0.7.4 | Second Brain Intelligence | Fortalecer análise, busca contextual, consistência, fontes e revisão. |
| 0.7.5 | Workspace | Organizar projetos, contexto, ferramentas e tarefas por ambiente de trabalho. |
| 0.7.6 | Skills Engine | Catálogo, validação, permissões e execução de skills com contratos versionados. |
| 0.7.7 | Terminal | Terminal vinculado ao Workspace com escopo e autorização explícitos. |
| 0.7.8 | Intelligent Workflows | Fluxos encadeados com gatilhos, checkpoints, resultados e retomada. |
| 0.7.9 | Advanced Agent Integration, CLI e MCP | Interfaces de integração, cliente CLI e protocolos de ferramentas. |
| 0.8.0 | laCreme Personal OS | Consolidar fluxos, contexto e experiência do sistema pessoal. |
| 0.8.1 | Connected Devices | Continuidade entre dispositivos vinculados. |
| 0.8.2 | Personal AI Server | Inferência e serviços em servidor pessoal autorizado. |
| 0.8.3 | Helena Voice | Interação e ditado por voz integrados à Helena. |
| 0.9.0 | Ecosystem | Integração dos componentes e extensibilidade com interoperabilidade. |
| 1.0.0 | Personal OS Stable | Estabilidade, recuperação de dados e compatibilidade de distribuição. |

Só considere um marco entregue após registrar suas verificações. A 0.7.2 só começa após a aprovação da 0.7.1.12 no Galaxy A14.

## Validações ainda necessárias no aparelho para a 0.7.2

- Reproduzir a interrupção do Benchmark do Qwen no A14. Distinguir pressão de RAM, proteção térmica, Runtime ocupado e interrupção do processo. Preservar checkpoints.
- Reconciliar atividades presas com o serviço em execução e com os resultados salvos antes de recomeçar.
- Consolidar a interpretação de pedidos por aba, apelido e capacidade. Solicitar os detalhes que faltam e respeitar os limites de autorização.
- Confirmar captura da imagem gerada pela aba correta, validar o arquivo e manter intervenção manual quando necessário.
- Transferir arquivos entre funcionários com rastreabilidade, validação e consentimento, sem repetir envios.
- Medir o custo de contexto por motor no A14 e verificar o comportamento em tarefas mistas.
