# Second Brain

## Fundamento da 0.7.0

A Memória abre pela barra principal. A Visão geral reúne registros recentes, importação, projetos, documentos e histórico. A Biblioteca pesquisa títulos, metadados, conteúdo dos nós e texto dos originais. O Grafo oferece gesto de ampliação, movimento, filtro, paginação e exploração dos vizinhos. Para centrar um nó da Biblioteca, abra-o e toque em **No grafo**.

Cada nó tem UUID, título, conteúdo, categoria, origem, fonte, criação e última alteração. A categoria representa projeto, pessoa, conhecimento, tecnologia, conceito, decisão, documento, objetivo, funcionário, tarefa ou resultado. Funcionários, tarefas e resultados podem ser registrados manualmente. Seus sistemas operacionais continuam separados da memória neste marco. Cada aresta tem sentido, rótulo e evidência. São evidências automáticas somente a estrutura do Markdown e o vínculo já existente no ProjectStore. Relações manuais exigem origem e destino distintos, rótulo e motivo.

## Armazenamento e importação

`BrainJournal` é o registro local versionado. Ele grava um instantâneo validado em arquivo temporário, sincroniza com o armazenamento e publica por substituição atômica. O journal guarda metadados e até 1.500 eventos recentes. A escolha aproveita as operações locais já usadas na fila da Helena. Os originais ficam no acervo privado do `ProjectStore`, lidos conforme a necessidade. Limites de bancada desta versão: 1.000 nós, 3.500 relações, 96 documentos e 512 KB por Markdown. A Biblioteca usa lotes de 25 e o grafo trabalha com até 12 vizinhos por página. Os originais são exibidos em trechos.

Os projetos antigos são projetados na memória com IDs derivados do UUID do ProjectStore. O projeto permanece acessível na Helena. O índice referencia os arquivos já guardados; migrações repetidas resultam na mesma projeção. Se versões anteriores normalizaram o arquivo antes de salvá-lo, a cópia disponível no aparelho é a fonte preservada.

Um arquivo novo .md ou .markdown deve ser UTF-8 e conter texto. Os bytes originais são armazenados integralmente. A deduplicação normaliza BOM e novas linhas antes de calcular o hash de conteúdo. O SHA-256 dos bytes confere o original sem normalizá-lo. Um Parser CommonMark reconhece títulos ATX e Setext e distingue blocos de código. Até oito seções por documento entram como nós, e o leitor e a pesquisa dão acesso ao texto integral. Associe a importação a um projeto existente ou guarde na biblioteca geral. O importador é local e trata o conteúdo como texto.

## Backup e recuperação

- O ZIP **Memória** inclui `manifest.json`, vistas Markdown e JSON versionado, originais e histórico. O manifesto guarda tamanho e SHA-256 de cada arquivo. Leitura e verificação acontecem antes da confirmação.
- **Projetos → Backup da laCreme** adiciona a memória ao formato v3. Backups anteriores v1 e v2 continuam legíveis. Projetos importados preservam o ID sempre que possível. Em duplicatas já presentes, o vínculo é remetido à identidade local que corresponde aos bytes.
- A mesclagem preserva as versões locais em conflito, elimina relações equivalentes e reúne o histórico retido. Uma restauração repetida é idempotente. A integridade do ZIP detecta corrupção. Ela não autentica a pessoa que gerou o arquivo.
- Sessões, cookies e os segredos de API ficam fora. Texto e originais podem conter informações privadas. A exportação bloqueia padrões de credenciais reconhecidos, mas não detecta todos os segredos inseridos manualmente.

## Próximo marco

`BrainEdit` descreve alterações validadas de criação, edição, vínculo e exclusão. A futura análise pode produzir propostas nesse formato. Uma camada de revisão deverá conferir evidência, escopo e consentimento antes de gravar. Os documentos importados não são executados e nenhuma memória é enviada automaticamente a provedores.

Gemini Transcribe 1 está registrado como uma via futura para transformar áudio em texto revisável antes de sua entrada no projeto. Conhecimento de conversas, contradições e integração com a equipe ficam para as etapas previstas no roadmap.

## Revisão na 0.7.1

O importador mantém o original que o usuário selecionou e inicia uma análise local depois da gravação. A origem do documento e sua associação ficam em ProjectStore. Blocos de código são retirados da entrada analítica. O restante é processado em partes de até 1.300 caracteres. Rótulos explícitos, como `Decisão — Prazo: Entrega em maio`, passam pela leitura local mesmo sem modelo instalado. Quando a LFM3 Q4_K_M está disponível, até 12 partes por rodada passam pelo modelo, com até seis referências relevantes por parte. A posição da análise semântica fica no dispositivo. Para continuar com o lote seguinte, abra o original e toque novamente em **Analisar na Helena**. O arquivo completo permanece pesquisável. Cancelar preserva o original, as propostas já gravadas e a posição atingida.

O modelo pode devolver um JSON com até quatro itens por parte. Cada fato precisa citar um trecho literal e seu título precisa aparecer no trecho. Uma relação de menção só é aceita quando a fonte cita literalmente o nó existente. O código não encaminha memória ou Markdown a provedores de nuvem. Respostas inválidas ou truncadas são descartadas. Datas, valores ou textos diferentes com o mesmo título são tratados como possíveis divergências para revisão. Esse cruzamento depende do contexto e pode apontar um complemento ou uma mudança legítima. Ele não pretende resolver contradições semânticas gerais.

Propostas pendentes ficam num arquivo privado local. A aprovação grava o grafo e uma revisão no journal v2 de forma atômica. A versão guarda estado anterior e posterior, fonte e trecho, com até 100 registros de revisão. Desfazer verifica se o nó ou a relação continua no estado aprovado e evita apagar vínculos criados depois. Conflitos de restauração preservam a edição local. As versões aprovadas acompanham o ZIP de memória e o backup completo. A 0.7.1 lê journals v1, e a 0.7.0 não lê journals exportados no novo formato. Propostas pendentes e resultados do laboratório ficam apenas neste aparelho.

Pedidos explícitos da conversa transitam pela revisão local antes de qualquer roteamento de API. Para vincular nós, indique os títulos. Em “memorize essa decisão”, Helena usa o último texto do usuário quando há uma referência clara. Quando o conteúdo ou o alvo da edição é ambíguo, ela pede título e conteúdo. A ação para informação obsoleta propõe uma marca que preserva o texto anterior. Uma exclusão pedida explicitamente pode ser proposta para notas manuais sem vínculos. A revisão precisa aprovar, e a versão permite desfazer. A confirmação explícita por proposta também se aplica a decisões. No chat, a comparação pode apontar títulos divergentes. Em Revisão, o filtro Divergências mostra as propostas ainda pendentes.

`relatedBrainNodes` recupera títulos com afinidade textual e vizinhos do projeto. `BrainContextPermission` representa projeto, funcionário e até seis IDs aprovados e limita o que um consumidor futuro poderá recuperar. Nenhum funcionário recebe conteúdo por esse mecanismo na 0.7.1.
