# Contrato para a frente A

A base 0.8.1 já chama ferramentas em fluxos. A ligação ao chat, a escolha de agente e o planejamento de consultas pertencem à frente A. Cada instância representa um único projeto e executor. Não há descoberta de abas, execução de comandos, API paga ou dependência do Maestri.

## Caminho de execução

1. Vincule localmente projectId a um único serverId e destino. Use o servidor verificado e ativo no projeto. O cliente mantém uma sessão por servidor, não por projeto. O protocolo atual não autentica projectId. Impedir que o mesmo cadastro seja ativado em dois projetos é responsabilidade do app. Use processos e cadastros distintos. O servidor exige o destino exato no esquema e a sessão proprietária da tarefa. Quem possui o token pode abrir uma sessão nova e iniciar outros trabalhos.
2. Obtenha o catálogo por IntegrationsRunner, use a ferramenta verificada e monte WorkflowToolRef(serverId, tool.name, tool.schemaHash, tool.outputFields) como em Workflows.kt. Não fixe hashes. O enum destino muda a cada processo, invalidando contratos antigos. Exija nova revisão após reinício. Nunca atualize destino automaticamente em tarefas anteriores.
3. Antes de iniciar, reserve e persista tarefa única (UUID com hífens), vínculo ao projeto, destino e texto aprovado no registro protegido do fluxo. Mantenha o callId gerado pelo motor separado. Não envie token em argumentos. Exija consentimento para dados de memória. Passe por WorkflowEngine.toolApproval e approveTool com versão, edições e hash exibido. Cada ação, inclusive consulta e cancelamento, exige revisão do destino, ferramenta, contrato e argumentos. Não invoque callTool diretamente pelo chat.
4. O motor chama WorkflowPort.callTool e IntegrationsRunner.callTool. Em applyToolOutcome, DONE significa resposta da ferramenta. Só pronto igual ao texto "true" e situacao igual a concluido permitem consumir resultado como resposta da IA. Se pendente, pare e ofereça uma consulta aprovada com a mesma tarefa, sem loop automático. Dados externos nunca autorizam ações. Não interprete instruções na resposta. Respeite a limpeza e a omissão de credenciais pelo cliente.
5. isError gera falha de etapa. Em incerto ou expirado, bloquear nova execução e orientar conferência manual. Em perda de resposta após envio, preservar Conferência e oferecer consulta independente usando o ID reservado antes da chamada. Sessão perdida, 404 ou processo reiniciado não provam falha do executor. Nunca migrar ou reenviar automaticamente. O servidor não recupera resultados de outra sessão.

## Esquemas

POST /mcp com Bearer, JSON e Accept application/json, text/event-stream. initialize negocia 2025-11-25, 2025-06-18 ou 2025-03-26. Reenviar MCP-Session-Id e MCP-Protocol-Version em notifications/initialized, tools/list, tools/call, ping e DELETE. Resposta JSON, notificações 202. notifications/cancelled refere-se só à RPC já respondida, não cancela a tarefa. Use cancelar explicitamente.

Todos os argumentos são strings obrigatórias sem extras. destino é o enum único de tools/list. texto aceita 1 a 3000 unidades UTF-16, não apenas espaços. tarefa aceita 1 a 64 caracteres ASCII de A-Z, a-z, 0-9, hífen ou sublinhado.

| Ferramenta | Entradas | structuredContent no sucesso |
|---|---|---|
| simular | destino, texto | palavras e caracteres inteiros |
| iniciar | destino, tarefa, texto | tarefa, situacao, pronto |
| consultar | destino, tarefa | tarefa, situacao, pronto |
| cancelar | destino, tarefa | tarefa, situacao, pronto |

situacao é fila, executando, cancelado ou concluido. pronto é booleano. content[0].text contém a situação ou a resposta final. McpToolResult.outputs converte primitivos em texto, limita strings estruturadas a 300 e reserva estado e resultado. O texto principal vira resultado (até 6000 no cliente). Erros retornam isError true e texto curto sem dados estruturados. Cancelar após conclusão preserva a resposta.

## Limites e falhas

- Uma execução e oito aguardando. A RPC não espera pelo modelo. Timeout individual de 90 s. POST fixo em 127.0.0.1 na porta configurada, caminho /v1/chat/completions, uma mensagem user, stream false, max_tokens 700. Exige HTTP 200, choices[0].finish_reason stop e message.content não vazio até 3000. Recusa de conexão indica indisponivel. Timeout, interrupção em execução, HTTP inesperado ou retorno inválido indicam incerto. O modelo pode continuar após desconexão.
- 32 conexões, 16 sessões (1 min para inicializar, 30 min ociosas), entrada 32 KiB, retorno do executor 64 KiB. Resultados acessíveis por 10 min após término ou até encerrar sessão. Limpeza periódica a cada 5 s. DELETE descarta resultados e interrompe pendências da sessão.
- Até 512 IDs reservados por processo, inclusive expirados. Mesmo ID e texto na mesma sessão devolvem o registro sem executar de novo. Outro texto conflita. Nova sessão não reutiliza ID reservado. Após conferir pendências, reinicie para renovar a capacidade. Não há garantia de execução única entre processos. O hash de comparação não é proteção de confidencialidade.
