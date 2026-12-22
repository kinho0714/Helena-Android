# Auditoria · laCreme 0.7.4

Base: código-fonte da 0.7.3 (Android 45), compilado aqui como referência antes das mudanças: `assembleDebug` concluído, 180 testes, 0 falhas, 3 ignorados.

## Causas encontradas nos testes físicos da 0.7.3

| Sintoma | Causa no código | Correção na 0.7.4 |
|---|---|---|
| A Helena não delegou à aba zEric e pediu cópia manual do prompt | (1) O reconhecimento de pedido dirigido exigia separador ("zEric: …"). (2) O nome do funcionário era comparado só com o nome cadastrado, não com o rótulo da aba nem com o provedor. (3) Funcionários de aba web são sempre `Attempt.MANUAL`, e a tela só dizia "copie o prompt". | `parseDelegation` aceita "Peça para o zEric escrever…", "zEric, …" e variantes. `resolveMember` procura por nome, aba e provedor e informa ambiguidade. A tarefa é criada com `targetEmployeeId`. A etapa web mostra "Copiar pedido e abrir aba" e "Colar resposta". O envio automático continua **fora**, por respeito aos termos dos serviços web. |
| "Projeto Abacaxi Lunar 987654" trazia notas sem relação | A busca pontuava qualquer termo em comum, inclusive "projeto", sem cobertura mínima e sem respeitar números. | `recallMemory`: peso por raridade (IDF), cobertura de pelo menos 0,6 dos termos do assunto, números de 3 ou mais dígitos obrigatórios, aliases e vizinhos da entidade. Sem resultado, a resposta diz que não há registros. |
| A decisão sobre Aurora caiu em "Geral", sem relações | A proposta do chat não tinha `targetId` nem `topic`, e a revisão agrupava por esses campos. Não existia vínculo de proposta com nós existentes. | `conversationKnowledge` extrai o conhecimento, detecta as entidades citadas, define o tópico e cria `ProposalLink`, aplicados como arestas na aprovação. |
| Segundo Cérebro com 60 conhecimentos e 0 relações | A importação de Markdown só cria relações de seção para documentos novos, e não havia reanálise de relações. | `suggestRelations` e `reorganizeBrain` propõem relações com evidência, sem reimportar, dentro da capacidade da fila (100). |
| Memória não usada pelo Gemini quando a pergunta era natural | A consulta só acontecia com o comando explícito "consulte a memória". | `memoryQuestion` reconhece perguntas sobre entidades e projetos registrados. Com consentimento de envio à API, o contexto vai ao Gemini; sem consentimento, a resposta é local e diz isso. |
| Benchmarks longos dormiam | O wake lock de 60 min não era renovado. | Renovação a cada 50 min enquanto houver atividade do tipo, com lock sem contagem de referência. |
| Atividade "travada" sem aviso | Sem detecção de ausência de progresso. | `stalledNotice` após 4 min sem progresso, na Central e em `atividades.listar`. |

## Decisões de projeto

- **Ferramentas independentes do modelo.** As intenções comuns são resolvidas no aparelho, deterministicamente, e não dependem do Gemini nem da LFM3. O modelo pode pedir uma ferramenta pelo protocolo JSON (`toolProtocol`). As ferramentas com efeito (`tarefa.*`, `memoria.propor`) só **planejam ou propõem**: a aprovação humana continua obrigatória. `memoria.reorganizar` não é chamável pelo modelo.
- **Nada é declarado executado sem execução.** O resultado da ferramenta vem de `ToolResult.real`. O texto "Nada foi enviado ainda" aparece em toda delegação web.
- **Conhecimento aprovado não é alterado.** Divergências e substituições são propostas. A decisão anterior fica preservada e ligada por "substitui". Duplicatas são só apontadas.
- **Relações descartadas não voltam.** Ficam em `second-brain/dismissed-relations.json`.
- **LFM3.** O mesmo motor de ferramentas serve ao modo local, porque a resolução é feita antes do modelo. A geração local continua com o prazo nativo de 90 s. Manter o modelo carregado e tornar o prazo configurável exigem recompilar `libhelena_local.so` (NDK) e medir RAM no A14. Nada disso foi feito nem simulado.

## Preservação

`applicationId`, `namespace`, nomes de preferências, arquivos (`second-brain/*.json`, conversas, Genesis, modelos), WebView e cookies não mudaram. Os campos novos são opcionais. `UpdateCompatibilityTest` lê uma proposta no formato da 0.7.3.
