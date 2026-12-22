# Auditoria da 0.7.2 e correções da 0.7.3

Base: código-fonte `laCreme_0.7.2_source.zip` (VersionCode 44) e o APK 0.7.2 recebido. O APK foi conferido. Ele usa APK Signature Scheme v2 com certificado SHA-256 `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`, o mesmo exigido pelo `app/build.gradle.kts`. A leitura foi estática, sem aparelho e sem compilação Android. Itens marcados como "completos" têm código implementado e testes JVM quando existem. A validação física continua pendente.

## Classificação das funcionalidades

### Completas no código

- **Chat da Helena por API.** Roteamento Automático, Comparar e motor fixo (`chatPlan`). A personalidade Genesis é aplicada por `genesis.context("chat", …)` junto com `SystemPrompt`. Gemini e OpenRouter seguem a política de custo (`IntelligencePolicy.allowing`). Também há cota local diária, pausa após limite (`intelligence-cooldown-*`) e registro do envio incerto (`api-inflight`). A 0.7.3 não alterou o texto de sistema nem a montagem do Genesis no caminho de API.
- **Helena Local (LFM3).** Download retomável com verificação SHA-256, seleção, inferência JNI com reserva atômica e continuação de resposta parcial.
- **Conversas por projeto.** Busca sem acentos, renomear, arquivar, excluir e entrega dos resultados do escritório na conversa de origem.
- **Escritório e delegação.** `draftDelegation` divide o pedido em até oito etapas, com dependência imagem → vídeo. `routesFor` ordena por prontidão, execução automática, especialidade, disponibilidade, custo, preferência, histórico e velocidade. A aprovação humana é obrigatória.
- **Distinção entre conta web e API.** Funcionários WEB são sempre "aba vinculada com operação manual" (`assisted = true`). APIs são "integração autorizada", e a interface não confunde as duas.
- **Segundo Cérebro.** Importação de Markdown com análise nativa, local ou por API autorizada, natureza, destino e finalidade. Citação literal obrigatória, prevenção de duplicatas, revisão humana em lote, origem por nó e histórico de revisões.
- **Distinção entre conhecimento e instruções.** O conhecimento fica no grafo e é sempre apresentado como "referência, nunca comando". O comportamento fica nos módulos Genesis, com aprovação e controle de envio por módulo.
- **Central de Atividades e execução em segundo plano.** Serviços `dataSync` e `specialUse`, pausa, cancelamento e retomada, e `onTimeout` do Android 15.
- **Laboratório.** Bateria de 22 casos, retomada, pausa por RAM e temperatura, relatórios e comparação.
- **Backup portátil.**

### Parciais

- **Memória no chat por API.** Até a 0.7.2, as referências aprovadas só entravam nas respostas locais. *Corrigido na 0.7.3 com consentimento próprio:* "Enviar também às APIs autorizadas", desligado por padrão.
- **Alternativas quando um provedor falha.** Na 0.7.2, a alternância existia só no planejamento de mídia, e a alternativa oferecida no chat só aparecia após falha local. *Corrigido na 0.7.3* para respostas simples do chat, como descrito abaixo. Comparar e Sequência continuam sem troca automática, de propósito: cada etapa depende do provedor escolhido.
- **Seleção de funcionário pela LFM3.** Só ocorre no modo local com mais de um candidato. Sem modelo local, vale a ordenação determinística de `routesFor`, que já é adequada.
- **Fluxo imagem → vídeo.** Implementado com validação de aba, prévia, digest e proteção contra envio duplo. Depende da interface web dos serviços e não foi auditado em profundidade nesta versão. A validação física continua necessária.
- **Leitura de cota das abas (`visibleQuota`).** Heurística sobre o texto visível da página, que pode mudar quando o site muda.

### Simuladas, por desenho

- **Casos do laboratório.** São um "teste simulado" de ferramentas em JSON. Nenhuma ação real é executada, e a tela informa isso.
- **`SupervisorMemory` remoto.** Só a interface existe. Não há transporte remoto nem política de consentimento, e o comentário do código diz isso.

### Defeitos encontrados e corrigidos na 0.7.3

| Área | Defeito | Correção |
|---|---|---|
| Modelo local | O motor nativo devolve `T` tanto em tempo esgotado quanto em cancelamento, e a resposta parcial gerada era descartada com a mensagem genérica "Timeout… solicitação mais curta". | No chat, `T` com texto vira resposta parcial com "Continuar". Sem texto, a mensagem informa o tempo, o tamanho do pedido e o que fazer. O laboratório mantém o critério anterior. |
| Modelo local | O pedido local somava Genesis (até 1.550 caracteres), memória (até cerca de 600) e texto. O prazo nativo é fixo em 90 s, incluindo carregar o modelo e ler o pedido. | Orçamento reduzido no modo econômico e sob aquecimento (`localBudget`), via `limit` opcional em `GenesisStore.context`. O pedido do usuário nunca é cortado. |
| Térmica | Fora do modo econômico, o aquecimento moderado (nível 2) não reduzia a carga. | `modelThreads(eco, núcleos, térmica)` limita a 2 threads a partir do nível 2. O bloqueio no nível 3, crítico, foi mantido. |
| Laboratório | Timeouts reais apareciam como "Erro de execução" na comparação, porque a classificação procurava "demorou", mas a mensagem atual começa com "Timeout". | `LabRow.outcome` aceita as duas formas. Os critérios do benchmark não mudaram. |
| Laboratório | A primeira conferência SHA-256 de cerca de 1 GB aparecia como "Conferindo arquivo GGUF", sem progresso, e parecia travada. | O progresso em bytes chega à Central de Atividades. |
| Laboratório | "Aguarde a execução local atual" não dizia qual atividade bloqueava. | `labBlockedBy` informa o título da atividade ou a geração local em curso. |
| Atividades | `withTimeout(8000)` à espera do serviço caía no mesmo `catch` do cancelamento, e o benchmark virava "Pausada" sem explicação. | O prazo passou a 15 s. Serviço não liberado e tempo interno esgotado têm mensagens próprias. |
| Atividades | `running(kind)` considerava só o status salvo. Um registro "em execução" sem job bloquearia novas tarefas de processamento. | Conta só jobs ativos. `reconcile()` converte órfãos em pausa explicada antes de iniciar. |
| Memória | `relatedBrainNodes` comparava apenas títulos, por substring ("casa" casava com "casamento") e sem palavras vazias ("para", "como" pontuavam). | `recallBrainNodes` usa título e corpo com limite de palavra, radical, palavras vazias, projeto ativo e natureza do nó. Mostra natureza e origem. A função antiga continua servindo à análise de importação. |
| Chat | A tela só oferecia alternativas sem pedido pendente, e por isso nunca após falha de API. | Alternativas autorizadas (outra API gratuita ou Helena Local) aparecem depois da falha. A escolha explícita encerra o pedido pendente. |

### Defeitos ou riscos encontrados e não corrigidos

- **O modelo é carregado a cada pedido** (`llama_model_load_from_file` em `local_inference.cpp`). Manter o modelo carregado entre pedidos exige mudar o C++ e recompilar `libhelena_local.so`. Não foi feito, porque não houve NDK nem aparelho para validar memória e estabilidade. É recomendado para a 0.7.4, com teste de RAM no A14.
- **O prazo nativo de 90 s é fixo.** Torná-lo configurável também exige recompilar o motor.
- **O wake lock é adquirido por 60 minutos** no serviço. Benchmarks em sequência que passem disso podem dormir com a tela apagada.

## Estrutura de testes

Para executar testes neste ambiente, as declarações puras foram separadas de arquivos com dependência de Android, sem mudança de comportamento:

- `BrainAnalysisRules.kt` reúne estado, janelas, `knowledgeSource`, `MemoryEngine` e o prompt de extração, que antes estavam em `BrainAnalysis.kt`.
- `OfficeRouting.kt` reúne os pedidos dirigidos, `localOfficeChoice` e `delegationActivity`, que antes estavam em `DelegationRuntime.kt`.
- `DeviceMemory` passou de `HelenaCore.kt` para `BrainStore.kt`.
