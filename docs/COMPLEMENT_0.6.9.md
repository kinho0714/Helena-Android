# Complemento da laCreme 0.6.9

## Gemini e custos

A auditoria de 14/12/2026 confirmou `gemini-3.5-flash-lite` como o padrão atual da laCreme. O ciclo de vida do Google registra IDs que continuam respondendo por redirecionamento. São exemplos `gemini-2.5-pro` e `gemini-4-argon`. A laCreme bloqueia IDs de migração conhecidos e aliases `-latest`, preservando a seleção salva para revisão manual. Um 404/410 do Gemini pede revisão do modelo e encerra a tentativa de planejamento. Atualizar o catálogo consulta os metadados da conexão. A disponibilidade efetiva, o faturamento e a cota dependem do projeto.

O modo sem faturamento aceita os IDs documentados `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite` e `gemini-2.5-flash-lite`, com confirmação do projeto pelo usuário. O Google informa que o último depende de acesso prévio à família Gemini 2.5. IDs de texto adicionais auditados exigem autorização de custos no app. As atribuições mantêm o ID aprovado e a confirmação de custos quando aplicável. Valores e status de modelos devem ser reavaliados quando o Google alterar o catálogo. [Descontinuações](https://aistudio.google.com/docs/deprecations) · [Preços](https://aistudio.google.com/docs/pricing)

## Fila e WorkManager

| Requisito | Solução deste complemento |
|---|---|
| Guardar o progresso após fechar o app | Registro local durável, retomada explícita e resultados preservados. |
| Respeitar dependências | A fila libera apenas etapas com pré-requisitos concluídos. |
| API interrompida após o envio | A tentativa é registrada antes da chamada. Resultado incerto exige conferência antes de qualquer continuação. |
| Sessão Web e arquivos | Abrir a aba vinculada, confirmar ações na plataforma e registrar o resultado. O arquivo fica vinculado à etapa. |
| Agendar em segundo plano com rede, reinício e encadeamento | O WorkManager oferece essa infraestrutura. Uma integração futura exigiria chave idempotente ou consulta confiável ao estado remoto, além da fila já existente. |

O WorkManager foi avaliado e a fila atual cobre persistência, ordem e recuperação explícita. O complemento mantém execução em primeiro plano. Agendamento em segundo plano é uma capacidade distinta e fica para uma integração posterior que possa reconciliar a entrega externa. [WorkManager](https://developer.android.com/reference/androidx/work/WorkManager) · [Dependências](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/chain-work)

## Acompanhamento e cotas compartilhadas

O Managed Agents Dashboard do Google serve como referência de apresentação. A laCreme mostra atividade, tipo de execução, arquivos e uso observado nos painéis existentes. O painel do Google solicita login e a referência foi consultada por documentação pública. O app não envia atividade a esse painel. [Apresentação pública dos Managed Agents](https://aistudio.google.com/docs/aistudio-agents#managed-agents-dashboard) · [Painel de referência](https://aistudio.google.com/agent-dashboard)

Em **Equipe da Helena → funcionário → Uso da equipe**, as tentativas correspondem a chamadas iniciadas pela laCreme após os controles locais. Respostas e ocorrências de 429 são registradas separadamente. Tokens são somados somente quando o provedor fornece os campos correspondentes. Para Web e Local, o painel conta resultados nas tarefas mantidas. A medição API começa nesta revisão e se refere às tarefas delegadas nesta instalação. O histórico de Web ou Local pode mudar ao apagar tarefas.

Os limites locais e a pausa por 429 continuam compartilhados por integração no aparelho, independentemente do funcionário. O projeto ou a organização do provedor pode reunir consumo de outras pessoas e aplicativos. A laCreme não deduz o escopo remoto pela chave e não calcula saldo restante. Para o Gemini, um 429 explicitamente diário sem Retry-After usa a virada diária no horário do Pacífico. O limite local definido no app continua com seu próprio relógio UTC. [Cotas Gemini](https://aistudio.google.com/docs/rate-limits) · [Limites OpenAI](https://developers.openai.com/api/docs/guides/rate-limits)

## Second Brain

Registrar `gemini-transcribe-1` como integração futura para transcrever áudio em texto antes da revisão e importação no Second Brain. A avaliação futura deve incluir consentimento para envio de áudio, custos, retenção de dados e revisão do texto antes de anexá-lo ao projeto. O roadmap aprovado continua vigente. [Gemini Transcribe 1](https://deepmind.google/models/model-cards/gemini-transcribe-1/)
