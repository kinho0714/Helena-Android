# laCreme 0.7.1.10 — Functional Consolidation

- **Navegação**. Os painéis de funcionários, delegação e conversas aplicam as áreas seguras e os ajustes do teclado do Android. Os botões de ação acompanham o espaço disponível.
- **Helena**. Pedidos diretos de imagem em uma aba identificada seguem o fluxo validado da aba antes da inferência local. Quando falta o assunto, a Helena pede a descrição. O fluxo só conclui após salvar um arquivo válido. A delegação consulta as capacidades e permissões dos funcionários.
- **Segundo Cérebro**. A análise considera projetos, decisões, conhecimentos, pendências e relações. Citações exigem correspondência com a seção, com tolerância a diferenças de espaços e quebras de linha. Propostas válidas seguem para revisão quando outra proposta do lote é rejeitada. As seções concluídas permanecem disponíveis para retomada.
- **Conversas**. Histórico persistente por projeto com nova conversa, busca no texto e no título, renomeação, arquivo e exclusão. A conversa existente é disponibilizada no histórico. As conversas mantêm contextos próprios e resultados das tarefas voltam ao contexto correspondente.
- **Central de Atividades**. Exclusão de entradas encerradas por item ou seleção. Filtros para limpar concluídas, falhas e canceladas, com confirmação coletiva. Atividades recuperáveis seguem acessíveis.
- **Escritório**. Verificação por aba usando a sessão existente. As ações de configuração continuam usando o cadastro e as permissões anteriores.
- **Laboratório**. Atualização dos modelos reconhecidos, validação dos GGUF locais, execução individual ou sequencial e feedback de início, falha e retomada. A LFM3 continua como modelo principal. Relatórios substituídos são arquivados.
- **Distribuição**. ApplicationId `br.com.helena.mobile.preview`, VersionCode 41, variante `helenaPreview=true`.

# Changelog

## 0.7.1.9 — Build definitivo da reformulação visual

- APK oficial compilado e verificado como br.com.helena.mobile.preview, VersionCode 40, com o certificado definitivo.
- Regressão JVM com 127 aprovações. Android Lint com 0 erros e 9 avisos.
- Leitura de relatórios v1 no laboratório. O campo histórico correct continua representando o resultado operacional, e o campo error informa a falha quando executionFailed ainda não existia. Os campos atuais continuam tendo prioridade. O caso legado foi adicionado à regressão JVM.
- Central de Atividades e Escritório. Imports do Compose religam remember, getValue e animateFloat aos componentes e às animações entregues no ZIP.
- Chat da Helena. A referência antiga DelegationChatCard aponta agora para o cartão redesenhado DelegationTaskCard. No chat, o cartão exibe os resultados e alertas de etapa que já estavam disponíveis na versão oficial anterior.
- A validação de atualização e das telas no Galaxy A14 permanece no checklist físico.

### Histórico do pacote visual recebido

Última etapa da reformulação visual antes da compilação e validação completa. Escopo visual; sem alterações funcionais.

### Integração e consistência

- Componentes compartilhados em LaCremeComponents.kt: LaCremePill, LaCremeSectionLabel, LaCremeShortcut e LaCremeEmptyState.
- Duplicações removidas: ActivityStatePill e LocalStatePill passam a usar LaCremePill; LocalSectionLabel usa LaCremeSectionLabel; LabEmpty usa LaCremeEmptyState. A aparência permanece a mesma.
- Atalhos do chat (Equipe, Tarefas, Revisão da memória, Laboratório local) usam o mesmo componente, cada um com a cor da sua área. Antes, misturavam OutlinedButton e TextButton. Condições de habilitação preservadas.
- Botão Atividades usa o mesmo atalho; a cor muda quando há atividade em execução.
- Textos fixos "22 casos" e "9 áreas" no laboratório passaram a ser calculados a partir do catálogo de casos.

### Acessibilidade e telas pequenas

- Rótulos das barras do laboratório com 118 dp de largura para caber em fonte ampliada.
- Legenda da comparação com rolagem horizontal quando há vários modelos.
- Atalhos com altura mínima de 48 dp.

### Auditoria de código

Revisão estática, sem compilador. Problemas encontrados e corrigidos:
- Duplicação de componentes de pílula, rótulo e estado vazio (corrigida acima).
- Estilos inconsistentes nos atalhos do chat (corrigido).
- Símbolos referenciados: todos têm declaração no projeto. Os únicos sem declaração local são da plataforma Android e do Compose.

Revisão estática desta etapa confirmou que os imports e referências da 0.7.1.8 estão corretos. Os problemas encontrados durante a escrita (imports ausentes e um ponteiro inexistente) foram corrigidos antes da entrega da 0.7.1.8.

### Documentação

- DESIGN.md: seção "Referência definitiva (0.7.1.9)" no topo, com paleta, tipografia, forma, componentes, estados e regras de verificação. O histórico abaixo foi mantido.
- CHANGELOG.md acumulado.

### Limitações conhecidas

- Não compilada, não testada e não renderizada. Sem Android SDK e sem acesso a repositórios Maven neste ambiente.
- Testes JVM novos (LocalLabMetricsTest) não executados.
- Confirmações, mensagens de erro e transições existentes foram mantidas; não houve revisão exaustiva de cada texto de erro.
- A tela inicial do chat não foi reestruturada além dos atalhos, para não alterar a navegação funcional.
- Verificação em Galaxy A14 com fonte ampliada, teclado e contraste pendente.

### Versão

- VersionCode 40, versão 0.7.1.9. ApplicationId, assinatura, dados, modelos baixados, projetos, memória, backups, benchmarks e execução em segundo plano não foram alterados.

---

## 0.7.1.8 — Inteligência local e Laboratório de IA (parcial, não compilada)

- Modelos locais em tela cheia: Modelo principal (LFM3, mantido como principal), Modelos experimentais separados e rotulados como somente laboratório, Armazenamento com bytes reais, Informações técnicas (origem, revisão, tamanho exato e SHA-256 truncado), Configurações de inferência em leitura e Arquivos antigos.
- Estados de disponibilidade explícitos por modelo, com as ações permitidas em cada um.
- Download de modelo com progresso em bytes reais e controles de pausar, cancelar e retomar.
- Correção de rótulo: o antigo botão "Cancelar download" pausava o download, sem cancelar. Agora o botão "Pausar download" diz o que faz. O cancelamento real está no cartão do modelo e na Central de Atividades.
- Laboratório com bancada: execução ativa com casos verificados sobre o total conhecido, Pausar e Cancelar, cartões por modelo, configuração da bateria e seleção de caso agrupada por área.
- Abas Comparação, Casos (filtros Erros, Limite e Tempo) e Histórico. Exportação JSON mantida.
- Comparação: semântica, operacional, JSON e estabilidade em taxas; tok/s, primeiro token, tempo total e RAM de pico com barras e direção; acertos e erros por modelo; matriz por área com pontos fortes e fracos. Nenhum vencedor automático.
- Central de Atividades: downloads de modelo e benchmarks usam cartão com bytes ou casos reais e os controles de pausa, cancelamento e retomada.
- Novos arquivos: LocalLabMetrics.kt, LocalExperience.kt, LocalLabResults.kt, LocalModelsScreen.kt e o teste LocalLabMetricsTest.kt. Reescrito: LocalLabScreen.kt. Alterados: HelenaChatScreen.kt (LocalModelsDialog virou invólucro de tela cheia), ActivityCenter.kt e app/build.gradle.kts.
- Não alterados: runtime de inferência e motor nativo, LocalModels, LocalLab (critérios e casos da bateria), LabExecution, BackgroundTasks, MainActivity, dados, memória, ApplicationId e assinatura.
- Limites conhecidos: o armazenamento guarda só a última bateria por modelo, e a aba Histórico mostra apenas esse conteúdo. A execução continua aceitando um caso por vez, sem seleção múltipla. Medidas de RAM aparecem só quando o relatório tem amostra.
- VersionCode 39, versão 0.7.1.8.
- Não compilada e não testada: não foi possível compilar nem renderizar neste ambiente (sem Android SDK e sem acesso ao Google Maven). O teste LocalLabMetricsTest não foi executado. Compilação, lint, testes de regressão, assinatura e conferência no Galaxy A14 ficam para a etapa seguinte.

---

## 0.7.1.7 — Experiência do Segundo Cérebro (parcial, não compilada)

- Visão geral redesenhada: cabeçalho com contagens reais, constelação por categoria e cartões de projeto com identidade visual própria (cor estável derivada da paleta do grafo).
- Biblioteca: filtro por categoria em chips coloridos com a mesma paleta do grafo, cartões com faixa da categoria, contagem de resultados e estado vazio.
- Detalhes do conhecimento: banner na cor da categoria, seção "Fontes e relações" em cartões, documento original em bloco próprio, estado vazio quando não há relações.
- Importação de Markdown: passos "Documento" e "Destino", prévia do início do texto e estrutura real do arquivo, destinos com identidade de cada projeto.
- Seleção de quem analisa: cartões por motor com descrição do que cada um faz. Estados de aplicação e de envio externo mantidos.
- Análise em andamento: mostra quem analisa, partes concluídas de fato e barra determinada apenas quando o total é conhecido. Indeterminada enquanto as partes são preparadas.
- Revisão da memória: tipo de alteração em cores (Adição, Alteração, Divergência, Vínculo, Remoção), comparação lado a lado entre o registrado e o proposto, trecho da fonte, linha do tempo das versões com desfazer.
- Histórico: linha do tempo com tom por tipo de evento.
- Carregamento com shimmer e estados vazios em todas as telas.
- Lógica, aprovação, rejeição, desfazer, importação, exportação, dados, grafo, logotipo, escritório e central de atividades não foram alterados. ApplicationId e assinatura continuam no mesmo ramo. VersionCode 38.
- Não feito nesta versão: histórico de alterações por conhecimento (o modelo atual não associa eventos a um nó específico), e o Laboratório de IA permanece intocado.
- Não compilada e não testada: compilação, testes de regressão, lint, assinatura e conferência no Galaxy A14 precisam ser feitos na sua máquina.

---
## 0.7.1.6 — Central de Atividades e Tarefas (parcial, não compilada)

- Central de Atividades reorganizada em faixas de resumo (em andamento, na fila, com falha, concluídas) e agrupada por tipo: downloads, memória, benchmarks, escritório e outros.
- Cartões de atividade com progresso real quando há total mensurável (feito/total). Sem total conhecido, a barra é indeterminada e aparece somente em atividades em execução. Nenhum percentual é inventado.
- Pulso animado apenas em atividades em execução. Ações de pausar, cancelar, retomar e abrir origem ficam no próprio cartão.
- Estados vazios e carregamento tratados separadamente.
- Fila de delegação agrupada: Em andamento, Aguardam você, Na fila, Concluídas e Canceladas.
- Detalhe da tarefa como linha do tempo de etapas, com marcadores de concluída, atual e pendente, barra de etapas feitas e bloco "Ação necessária" para intervenções manuais.
- Barra de ações fixa na parte inferior: aprovar, executar ou retomar, pausar, cancelar e apagar registro.
- Mesmas ações, callbacks e chamadas ao HelenaOrchestrator, DelegationStore e BackgroundTasks. Lógica funcional, dados, sessões, projetos, memória, execução em segundo plano, ApplicationId e assinatura não foram alterados.
- Animações leves, pensadas para o Samsung Galaxy A14.
- VersionCode 37, versão 0.7.1.6.
- Não compilada e não testada: a compilação, os 124 testes JVM, o lint, a assinatura e a conferência no Galaxy A14 precisam ser feitos na sua máquina.

---
## 0.7.1.5 — Escritório de IA e funcionários (parcial, não compilada)

- Painel da equipe redesenhado: cabeçalho "Equipe de IA", indicadores calculados a partir do estado real (trabalhando, aguardando, prontos, atenção) e cartões com avatar, estado e especialidades.
- Avatares por funcionário com cor estável, iniciais e marca do tipo de conexão (Web, API ou Local). O ponto de estado mostra disponibilidade; o pulso aparece somente enquanto o funcionário trabalha.
- Ficha individual em tela cheia: estado com detalhe, capacidades, conversas, especialidades, disponibilidade e permissões, preferência na fila em controle segmentado, uso da equipe e histórico em linha do tempo.
- Estados vazios para equipe, contratação e histórico. Erros aparecem em bloco próprio. O carregamento usa a barra do topo enquanto a operação roda.
- Contratação em tela própria, com capacidades de cada conexão.
- Lógica, callbacks, assinatura de OfficePanel, dados e armazenamento não foram alterados. ApplicationId, assinatura e VersionCode continuam no mesmo ramo, agora em 36.
- Não compilada e não testada: a compilação, os testes de regressão e a conferência no Galaxy A14 precisam ser feitos na sua máquina.

## 0.7.1.4 — Refinamento visual (parcial, não compilada)

- Grafo do Segundo Cérebro redesenhado: cor por categoria com legenda contada, vizinhos agrupados em arcos por tipo, conexões curvas com destaque nas ligadas ao nó em foco, entrada animada a partir do centro e zoom/arrasto com recentralização por toque duplo. Lógica de navegação e de abertura do conteúdo inalterada.
- Ícone e marca lC da 0.7.1.3 mantidos.
- VersionCode 35 e VersionName 0.7.1.4 no ramo helenaPreview. Pacote, certificado e armazenamento não foram alterados.
- Pendentes nesta versão: Escritório de IA e funcionários, Tarefas, Central de atividades, Biblioteca, importação de Markdown, Revisão da memória, Laboratório, comparação de benchmarks, modelos locais e menus. Nenhuma delas foi redesenhada ainda.
- Nenhuma compilação, teste de regressão, verificação de assinatura ou teste no Galaxy A14 foi executada nesta entrega.

## 0.7.1.3 — Identidade visual em andamento (parcial, não compilada)

- Ícone novo: monograma lC com L em lavanda e C em periwinkle, traçado contínuo. Camadas separadas para o Adaptive Icon (fundo, primeiro plano e versão monocromática para ícones temáticos do Android 13+). O símbolo em camadas da 0.7.1.2 foi removido.
- Marca interna do cabeçalho atualizada para o mesmo monograma.
- VersionCode 34 e VersionName 0.7.1.3 no ramo helenaPreview. Pacote, certificado e armazenamento não foram alterados.
- Ainda não entram nesta versão: redesenho das telas, grafo do Segundo Cérebro, escritório de IA, central de atividades e animações. A compilação, os testes de regressão, a assinatura e a verificação no Galaxy A14 precisam ser feitos em máquina com Android SDK e a chave definitiva.

## 0.7.1.2 — Orquestração híbrida e execução em segundo plano

- Central de Atividades com trabalho iniciado pelo usuário, notificações, pausa, cancelamento e retomada controlada.
- Downloads HTTPS de abas preservam o parcial quando o servidor oferece validação forte. Modelos retomam por intervalo e verificam o SHA-256 completo antes da instalação.
- A LFM3 seleciona uma rota conhecida do escritório. O executor confirma a configuração e permissões, chama a API oficial aprovada ou espera a atuação na aba. Resultados persistidos voltam ao chat.
- A Memória oferece importação nativa, análise local, Gemini, OpenRouter e análise assistida por abas habilitadas. Cada parte analisada grava um ponto de retomada e a aprovação atualiza o grafo.
- A bateria v2 separa semântica, JSON, formato operacional e falhas. O laboratório registra casos individuais, métricas e condições do aparelho.
- VersionCode 33 e continuidade do identificador da 0.7.1.1 assinada.

## 0.7.1.1 — Sessões ao alternar aplicativos

- A autenticação interna conserva a aba em uso durante a alternância de aplicativos. Caso o Android encerre a página, o app indica a interrupção e abre uma nova tentativa somente por ação do usuário. O código e a URL de autenticação ficam fora do estado restaurável.
- A página de entrada do ChatGPT oferece abrir o Gmail ao lado no Android 12L ou posterior, quando o aparelho aceita tela dividida.
- A seleção externa de uma aba é consumida uma vez. O registro grava alterações de abas antes de abrir seus perfis e mantém os mesmos identificadores para as abas já existentes.
- A gravação dos cookies do perfil ocorre ao voltar de uma rota de login e quando o app vai para segundo plano. A operação de I/O não depende do ciclo de vida da tela.
- Mesmo pacote e certificado do APK oficial da 0.7.1, VersionCode 32. A instalação por cima mantém o armazenamento disponível. Uma atualização não recupera sessões apagadas antes da instalação.


## 0.7.1 — Memória Inteligente

- Revisão com propostas fundamentadas, comparação antes e depois, histórico e reversão com verificação de estado.
- Importações Markdown continuam preservando os originais. Processamento em partes, validação literal de evidência e análise local opcional com LFM3.
- Solicitações de memória encaminhadas à revisão pela conversa. Pesquisa e edição offline preservadas.
- Acesso direto a Revisão e ao Laboratório local na Helena. Propostas, Divergências e Versões agrupadas na Memória.
- Laboratório com 22 casos em português, métricas nativas, comparação e relatório JSON. LFM3 Q4_K_M permanece principal. Modelos antigos saem do catálogo ativo e a remoção de arquivos é confirmada.
- Journal da memória v2 com leitor v1 e continuidade dos backups já exportados. VersionCode 31, pacote de produção e certificado definitivo preservados.


## 0.7.0

- Memória na navegação principal, Biblioteca pesquisável, grafo interativo e histórico filtrável.
- Criação e edição manual, relações com evidência e confirmação de exclusão.
- Projeção dos projetos existentes com leitura do documento original na memória e acesso ao chat do projeto.
- Importação Markdown local, detecção de duplicatas, índices de títulos e seções e exportação do original.
- ZIP da memória em Markdown e JSON versionado, manifesto de integridade e backup integrado v3 com leitura de v1 e v2.
- Equipe e Tarefas ganham botões no chat. A barra principal exibe rótulos em todos os destinos.
- VersionCode 30, pacote e certificado oficiais preservados.

## 0.6.9 — complemento (VersionCode 29)

- Verificação do ciclo de vida dos IDs Gemini. Geração e teste de conexão sinalizam IDs redirecionados, aliases móveis e modelos de texto que esta build ainda precisa revisar.
- IDs elegíveis ao uso gratuito preservam a confirmação de projeto sem faturamento. Troca de modelo após descontinuação exige escolha manual e o fallback de planejamento usa somente integrações configuradas como gratuitas.
- A fila distingue execução API, sessão Web assistida e modelo local. O perfil do funcionário mostra uso observado, avisos 429 e tokens informados pela API.
- Mantida a fila durável local com retomada explícita, após avaliação do WorkManager. Gemini Transcribe 1 registrado como estudo futuro do Second Brain.

## 0.6.9

- Orquestração no chat em **+ → Delegar à equipe**, pelas opções da Helena e pelo prefixo `/equipe`.
- Planejamento local para texto, imagem e vídeo, com dependência de imagem para vídeo. O plano mostra o conteúdo de cada etapa, sugere um funcionário e permite trocar a escolha antes da aprovação.
- Seleção usa as permissões e especialidades do cadastro, disponibilidade conhecida, política de custo, limites registrados e histórico de execução observado.
- A fila registra projeto, etapas, funcionários, tentativas, dependências, resultados, erros, horários e arquivos. A execução automática fica limitada a uma tarefa por vez.
- Funcionários API e modelos locais selecionados executam texto pela integração existente. As abas Web mantêm interação assistida. Arquivos ficam vinculados à etapa e são conferidos antes de salvar ou transferir.
- A recuperação mantém etapas concluídas. O HTTP 429 aguarda o prazo informado ou uma pausa local conservadora. Uma tentativa ambígua fica aguardando conferência manual.
- Aplicação oficial `br.com.helena.mobile.preview`, VersionCode 28 e assinatura definitiva preservada.
- Tarefas carregam IDs que permitirão associá-las ao conhecimento do projeto na versão prevista para o Second Brain.

## 0.6.8

- O painel **Equipe da Helena** lista as abas, APIs com conexão e modelos locais instalados que podem ser adicionados. Cada funcionário tem UUID próprio. Funcionários Web usam o ID e o perfil da aba que já existe.
- Edição de nome, especialidades, preferência, permissões para futuras atribuições e atividade. Ações manuais abrem a aba ou levam à conversa com a API no chat da Helena. A remoção atua apenas no cadastro da equipe.
- Estados baseados nas verificações de sessão, configuração de API, consultas e fluxo de mídia da build atual. O histórico local registra eventos de equipe e transições observadas.
- Backup portátil v2 inclui a configuração da equipe. A importação mantém os backups v1, preserva dados locais e pede revisão das permissões restauradas.
- O nome no Android passa a ser **laCreme**. Pacote oficial preservado, VersionCode 27 e mesma assinatura da 0.6.7.
- A navegação e o tema do Claude foram reaproveitados. O painel permaneceu dentro das opções do chat da Helena.
- O próximo marco continua sujeito à validação da 0.6.8 no A14.

## 0.6.7

- ApplicationId br.com.helena.mobile.preview e VersionCode 26. Chave permanente nova. Build oficial com depuração desativada e certificado verificado durante a configuração. Caso compile sem chave, a edição de teste usa o pacote separado .preview.dev.
- Exportação e restauração de projetos Markdown e definições básicas de abas em Projetos → Backup e restauração. Prévia, confirmação, limites de arquivo e mesclagem. Sessões não trafegam no arquivo.
- Utilitário local de exportação dos Markdown da 0.6.6 via ADB autorizado.
- Documentação oficial da visão, roadmap, arquitetura, visual, assinatura, segurança, AI Office, Second Brain, Skills e validação.
- Visual, perfis, fluxo de mídias e provedores reaproveitados da 0.6.6. A etapa de implementação permanece na 0.6.7.

## 0.6.6

- Visual do Claude incorporado ao chat e à navegação existente. Qwen, Gemma e LFM3 mantidos. Cancelamento, identificação de modelo e tempo e continuação de resposta parcial.
