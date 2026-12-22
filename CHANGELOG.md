# 0.8.6 • Integração final R4

- Recuperação de respostas Codex persistida no motor, com confirmação de tarefa, canal, perfil e conversa. Revisão posterior fica pausada. BUSY comprovado exige nova aprovação.
- Organização da memória com prévia, bloqueios por fila e backup privado restaurável. Proteção de originais compartilhados.
- Roteamento local e destino explícito da Helena. Ponte R3 incluída no APK, com atualização separada do serviço no Termux.
- Consulte RELATORIO_086.md para testes e limitações. Validação física pendente.

# 0.8.5 • Integração Claude e Muse

Busca de provedores, cartões e revisão, envio direto opcional por sessão, ponte Termux 0.8.5, recuperação e proteção dos downloads. Ver INTEGRACAO_085.md e ATUALIZAR_TERMUX.md.

# 0.8.4 • Integração visual, provedores e confiabilidade

Seis telas revisadas, navegação interna restrita por origem e perfil, proteção de contexto e persistência de execuções. Atualizar também a ponte externa. Ver RELATORIO_INTEGRACAO_084.md, CORRECOES_084.md e TESTES_084.md.

# 0.8.2 · Motor Central de Orquestração

19/12/2026 · Android 54 · base 0.8.1 (53)

- **Pedir trabalho pelo chat.** A Helena reconhece pedidos de várias etapas e monta um plano no chat. O cartão mostra cada etapa, quem executa, o que recebe e para onde vai o resultado. Botões: **Aprovar** (ou "Ativar e aprovar"), **Ajustar** e **Cancelar**. Uma aprovação cobre as etapas declaradas, sem reconfirmar a mesma coisa.
- **Uma só fonte de verdade.** Cada orquestração é uma execução do motor de fluxos (`WorkflowRun`, origem Helena), com uma definição temporária que não entra na biblioteca. As etapas de funcionário são tarefas da mesma fila do Escritório, ligadas pelo ID. Não há segundo escritório nem segunda fila ([ORQUESTRACAO.md](docs/ORQUESTRACAO.md)).
- **Exemplo 1 offline.** "Resuma este projeto, confira o que ficou pendente e me entregue um plano curto com a próxima ação" roda no aparelho, sem chave e sem modelo. Usa a nova skill `lacreme.plano_curto`, que separa Registrado de Sugestão, cita fontes e diz o que falta. Se as skills estiverem desativadas, a ativação é oferecida dentro do fluxo.
- **Exemplo 2: redator → revisor.** Os nomes e papéis são resolvidos pela equipe (ambiguidade vira seleção). O revisor recebe o texto do redator sem copiar e colar, e a resposta volta uma vez na conversa de origem. A Helena avisa antes de começar se falta o revisor, se ele só existe como aba assistida ou se o funcionário pedido não pode atender. Nesse caso, oferece alternativas sem trocar em silêncio.
- **Acompanhamento pelo chat.** "O que está rodando?", "O que falta de mim?", "Retome a revisão" e "Cancele a tarefa". Quando há mais de uma execução, a Helena pergunta qual. Cancelar não desfaz um envio e entrega o que já existe. Uma conversa nova não cancela nada. Os avisos de intervenção aparecem na conversa de origem.
- **Robustez.** Até 8 etapas, sem ciclo, no máximo 3 tentativas por etapa. O estado é gravado antes e depois de cada efeito, e nada é reenviado depois de reabrir o app. A falha do revisor não refaz o redator. Correção: uma nova tentativa não lê mais a tarefa antiga que falhou.
- **Sem mudanças visuais** além do cartão do plano. A identidade 0.8.1, o grafo, o gesto de histórico, a conversa nova, os dados, as abas, os modelos e a assinatura foram preservados.
- Detalhes em [CANAIS_0.8.2.md](docs/CANAIS_0.8.2.md), [TEST_REPORT_0.8.2.md](docs/TEST_REPORT_0.8.2.md), [PENDENCIAS_0.8.2.md](docs/PENDENCIAS_0.8.2.md) e [CHECKLIST_A14_0.8.2.md](docs/CHECKLIST_A14_0.8.2.md).

# 0.8.1 · Reforma visual

18/12/2026 · Android 53 · base 0.8.0 (52)

- **Identidade "Ameixa & Creme".** Nova paleta: lavanda como cor principal e creme para sugestões e custos. Novos componentes compartilhados: linha, grupo, título, ação principal, vazio, progresso, seletor, busca, detalhe e aviso. Os plurais "projeto(s)" viraram texto claro.
- **Grafo global vivo.** O Segundo Cérebro abre o grafo em "Tudo", com núcleos reais por projeto e uma região "Sem conexões".
  - Rótulos por nível de zoom, sem sobreposição.
  - Busca com foco, lista acessível e tela cheia.
  - Sugestões pontilhadas (nunca viram fato) e foco local com "Ver tudo".
  - Layout fora da thread principal, com cache e sem simulação contínua.
- **Helena na barra abre conversa nova** sem criar registros vazios. A restauração e as aberturas por ID ficam iguais.
- **Histórico por gesto:** arrastar da esquerda para a direita abre a gaveta, que segue o dedo. A gaveta perdeu os quatro destinos e ganhou espaço, busca, grupos por data e outros espaços.
- **Telas reorganizadas:**
  - Mais (listas por tarefa) e Configurações (só preferências);
  - Hoje (linha compacta de destino, próxima ação no topo sem pendências);
  - Abas (conta e domínio, seletor pelo contador);
  - Segundo Cérebro (Biblioteca, Grafo, Revisão, Organização, Histórico) e Revisão vazia ("Tudo revisado");
  - Inteligência (quem responde, custos, no aparelho);
  - Backup em página própria;
  - Atividade (um título, limpeza no menu);
  - Genesis (importar e restaurar separados);
  - Fluxos (linha do tempo);
  - "Escritório" virou "Equipe".
- Mapa de destinos, cobertura, limites e cenários físicos: docs/REFORMA_VISUAL_0.8.1.md, docs/PENDENCIAS_0.8.1.md e docs/CHECKLIST_A14_0.8.1.md. Os testes físicos acumulados seguem PENDENTES.

# 0.8.0 · Personal OS

18/12/2026 · Android 52 · base 0.7.9 (51)

- **Hoje.** Novo destino na barra inferior (Helena · Hoje · Abas · Mais), no menu lateral e no menu da Helena. Escopo do projeto ativo ou **Geral · todos** (com a origem de cada item, sem misturar conteúdo). Cartão com o espaço, a conversa e o executor que recebem a próxima mensagem. Primeiro o que exige você (conferência, aprovação, envio manual, proposta da CLI, falha, interrupção, sugestão), depois o que anda sozinho, resultados recentes, conversas e a próxima ação registrada. Vazio explica como começar. Guia em docs/PERSONAL_OS.md.
- **Um ID por trabalho.** Cada item abre o registro real no ponto de retomada: fluxo (Workspace → Fluxos), tarefa (Tarefas), skill (diálogo da execução), proposta da CLI (Integrações), sugestão (só a prévia) ou conversa. Um fluxo que espera uma tarefa aparece uma vez e herda o que a tarefa pede. Nenhum executor novo; nada é aprovado, enviado ou iniciado a partir de Hoje.
- **Perguntas de continuidade.** “Onde parei?”, “O que precisa de mim?” e “Qual é o próximo passo?” (com ou sem “em Aurora”) respondidas no aparelho, sem API, com fontes clicáveis, “Registrado em X” separado de “Sugestão (regra da laCreme, não é registro)”. Nome exato vence (Aurora ≠ Aurora II); ambiguidade pede o espaço e responde de novo com ele; espaço inexistente ou sem registros: nada é inventado.
- **Troca de espaço explícita.** Abrir algo de outro projeto troca o espaço ou diz por que não pode (Helena respondendo, importação). Registro que sumiu é explicado, com outros destinos.
- **Agendamento.** Ocorrência perdida com o app fechado vira uma única sugestão com o atraso real; a nova substitui a antiga sem acumular. Verificação só com o app visível; ao voltar, retornos e horários são reconciliados uma vez. Sem WorkManager, sem notificação nova, nada em segundo plano.
- **Auditoria** (docs/AUDITORIA_0.8.0.md): motores de fluxo carregados na abertura (antes só ao abrir o Workspace), laço de horários fora do segundo plano, troca de projeto silenciosa, ocorrência perdida, conversas sem horário, carga dupla de skills e sincronização em dobro.
- Backup continua versão 5. Sem mudança em assinatura, pacote, perfis Web, sessões, downloads, abas, mídia, modelos ARM64/LFM3, Terminal, MCP ou CLI. Consulte docs/PENDENCIAS_0.8.0.md, docs/TEST_REPORT_0.8.0.md e docs/CHECKLIST_A14_0.8.0.md.

# 0.7.9 · Advanced Agent Integration, CLI e MCP

18/12/2026 · Android 51 · base 0.7.8 (50)

- **Central de integrações por Workspace.** Novo botão **Integrações** no Workspace e linha no Resumo. Executores do escritório (local, API autorizada, aba assistida) e servidores MCP lado a lado, com origem, capacidades, disponibilidade, última verificação, dados autorizados e destino. Testar, ativar por projeto, revogar e remover sem apagar resultados. "Configurado" nunca conta como pronto: só depois de um teste real. Nada ativado por padrão. Guia em docs/AGENTES.md.
- **Helena sugere quem executa** com o motivo, por regra de palavras-chave (dito na tela: não é decisão do modelo). Você troca o executor antes de montar o fluxo.
- **Cliente MCP real** (Streamable HTTP, revisão 2025-11-25; aceita 2025-06-18 e 2025-03-26): `initialize`, `notifications/initialized`, `tools/list` paginado, `tools/call`, sessão, JSON e SSE, tempo limite, cancelamento, `ping`, `DELETE`. Só HTTPS (HTTP só para 127.0.0.1), sem redirecionamento, token cifrado no Keystore. Esquemas fora do subconjunto suportado são bloqueados com explicação. Erro da ferramenta nunca é sucesso. Compatibilidade e limites em docs/MCP.md.
- **Etapa MCP nos fluxos** com entrada mapeada, saídas tipadas referenciáveis (ex.: `palavras`), aprovação do JSON exato e do destino em cada chamada. Mudar projeto, ferramenta, contrato, destino, conteúdo ou permissão invalida a aprovação. ID da chamada gravado antes do envio; envio incerto vai para conferência, nunca é reenviado sozinho. 429, 503, rede, tempo, protocolo e erro da ferramenta distinguidos.
- **Fluxos: condição, dois ramos com junção e horário.** Condição sobre estado ou campo tipado (etapa pulada com motivo). Ramos A/B locais com junção, inferência serializada, retomada por ramo (repete só o que falhou) e pausa térmica parando os dois. Agendamento diário que cria uma sugestão deduplicada e mostra o atraso do Android. Ciclos bloqueados. Fluxos lineares inalterados. Modelo novo *Revisão em dois ramos*.
- **CLI pareada opcional** (`tools/lacreme-cli.js`, Termux ou PC sem root): canal só em 127.0.0.1, ligado por você e desligado após 15 min, código de uso único (5 min, 5 tentativas) por projeto, token fora do histórico do shell e com permissão 600, recusa navegador e Host estranho. Comandos `ajuda`, `agentes`, `ferramentas`, `propor`, `status`. Toda proposta espera Aprovar/Recusar no Android. Guia em docs/CLI.md.
- **Demonstração**: servidor MCP de contagem de palavras dentro do app e em `tools/mcp-demo-server.js`, com o roteiro Aurora/Nebulosa → Aurora II/Canela em tools/README.md.
- **Terminal**: `agentes`, `ferramentas` e `sugerir "pedido"` (somente leitura, mesma autorização por sessão). docs/TERMINAL.md.
- **Segurança**: integrações, tokens e pareamentos fora do backup; restaurar v5 ou anterior não reativa nada. `network_security_config.xml` mantém produção só com HTTPS e autoridades do sistema.
- Backup continua versão 5. Sem mudança em assinatura, perfis Web, sessões, modelos ARM64/LFM3, downloads, abas, mídia ou runtime nativo. Consulte docs/PENDENCIAS_0.7.9.md, docs/TEST_REPORT_0.7.9.md e docs/CHECKLIST_A14_0.7.9.md.

# 0.7.8 · Intelligent Workflows

17/12/2026 · Android 50 · base 0.7.7 (49)

- **Fluxos por Workspace.** Novo botão **Fluxos** no Workspace e linha no Resumo. Sequências lineares de 1 a 8 skills existentes, salvas por projeto, com revisão, cópia estável por execução e resultado final na conversa de origem. Guia em docs/WORKFLOWS.md.
- **Dois modelos prontos.** *Preparar atualização do projeto* (resumo local → pendências locais → briefing aprovado e enviado manualmente ao zEric, 3/3) e *Revisão offline do projeto* (2 etapas no aparelho, saída consolidada). Ambos usam o mesmo mecanismo dos fluxos criados por você.
- **Editor em português.** Criar, duplicar, editar, ordenar, remover etapa, salvar, desativar. Executor por etapa, entradas de texto e mapeamento de saídas anteriores para entradas `(dados)`, uso de cada saída visível, validação de ciclos, etapas futuras, outro projeto, versões, entradas obrigatórias e incompatibilidades com explicação. Ativação de skill só por escolha explícita.
- **Aprovação de envio.** A etapa que sai do aparelho para e mostra projeto, destino, executor, autorizações, trechos (com opção de retirar) e o texto exato. Pedido editável. Sem aprovação, nada sai. Trechos com memória ficam travados sem o consentimento da conversa.
- **Execução segura.** ID reservado e gravado antes de cada efeito, reconciliação ao reabrir, conferência humana quando o envio é incerto, toque duplo e eventos repetidos sem duplicar, pausa entre etapas, repetir só a etapa com falha, entradas alteradas invalidam dependentes, cancelamento explica o que já saiu, retorno tardio registrado sem retomar. 503, 429, rede e pausa térmica nomeados, espera respeitada e nenhum provedor trocado sozinho.
- **Gatilho por evento.** Conclusão de tarefa no mesmo projeto vira sugestão pendente (nunca início), deduplicada, sem autodisparo, desligada após restaurar.
- **Integração.** Helena sugere fluxos no chat e abre a prévia; menu + → Executar fluxo. Terminal: `fluxos`, `fluxo iniciar|status|retomar|cancelar ID` com a autorização da sessão. Execuções de fluxo aparecem em Tarefas e Resultados; as execuções de skill continuam únicas em Skills.
- **Skills.** Entradas `(dados)` (até 3.000 caracteres, delimitadas e marcadas como dados), briefing do zEric 1.1.0 com seções separadas para registrado e sugestões, tipo de falha e horário de nova tentativa nas execuções.
- **Backup versão 5** com as definições de fluxos (só quando existem; sem fluxos continua v4). Lê 1 a 5. Restaurar não cria nem retoma execuções e desliga gatilhos.
- Sem mudança em assinatura, perfis Web, sessões, modelos ARM64, downloads, abas, mídia, grafo ou runtime nativo. Consulte docs/PENDENCIAS_0.7.8.md, docs/TEST_REPORT_0.7.8.md e docs/CHECKLIST_A14_0.7.8.md.

# 0.7.7 · Terminal

17/12/2026 · Android 49 · base 0.7.6 (48)

- **Terminal do projeto.** Novo botão **Terminal** no Workspace. Comandos internos em português: `ajuda`, `projeto`, `arquivos`, `memoria "termo"`, `skills`, `executar ID`, `tarefas`, `resultados`, `status ID`, `cancelar ID`, `limpar` e `historico`. Lista fechada e tipada. Nenhum texto chega a shell, processos, scripts, WebView ou interpretadores. Gramática, erros e limites em docs/TERMINAL.md.
- **Escopo e autorização.** Cartão de escopo no primeiro acesso a cada projeto. Autorização por projeto e por sessão, revogável no menu. Trocar de espaço não herda autorização, texto, saída nem histórico. Projeto removido bloqueia leitura e execução.
- **Execução única.** `executar` usa o SkillRunner existente: prévia obrigatória, mesmo ID em Terminal, Skills, Tarefas e Resultados. Toque duplo e Enter repetido não duplicam. Retornos tardios ficam só no projeto de origem. Após o encerramento do processo, a execução volta com o estado real ou como interrompida, sem reenvio.
- **Confirmação revalidada (também na aba Skills).** Antes de executar, a laCreme confere de novo projeto, versão e ativação da skill, o consentimento de API da conversa de origem e se os dados lidos mudaram desde a prévia. Prévia desatualizada é descartada sem executar.
- **zEric em duas conversas.** O registro da Helena volta para a conversa que originou a execução, e não para a conversa ativa no momento do retorno. Tarefas de outro projeto sem conversa "original" não se perdem mais.
- **Sincronização global.** Execuções aguardando o escritório concluem mesmo com o Workspace fechado.
- **Histórico por projeto** (até 40 comandos, sem credenciais), recuperação sem executar, **Apagar histórico** separado de `limpar`. Saída limitada a 6.000 caracteres por comando e 160 linhas.
- **Interface.** Tela escura em roxo da identidade laCreme, saída selecionável, exemplos que só preenchem o campo, prévia em cartão, resultado em Markdown, ações acima do teclado, alvos de 48 dp e leitura dinâmica para TalkBack.
- Backup versão 4 sem alteração. Sem mudança em assinatura, perfis Web, sessões, modelos, downloads, grafo ou runtime nativo. Consulte docs/PENDENCIAS_0.7.7.md, docs/TEST_REPORT_0.7.7.md e docs/CHECKLIST_A14_0.7.7.md.

# 0.7.6 · Skills Engine

17/12/2026 · Android 48 · base 0.7.5 (47)

- **Skills Engine.** Biblioteca na aba Skills do Workspace e no chat (menu + → Executar skill). Criar, editar, duplicar, importar e exportar `SKILL.md`, ativar ou desativar por projeto com aprovação das capacidades. Prévia obrigatória com projeto, dados, executor e destino. Execuções com ID, versão, origem, estado e resultado. Cancelar, falhar e tentar de novo sem reenvio automático. Formato em docs/SKILLS.md e exemplo em docs/skills/exemplo/SKILL.md.
- **Três skills nativas:** Resumir projeto (no aparelho, sem API), Revisar pendências (registrado × sugestões) e Preparar briefing para zEric (contexto autorizado, plano, aprovação, envio manual na aba vinculada e retorno 1/1).
- **Segurança.** Conteúdo importado é dado sem privilégios. Scripts, shell, plugins, MCP e `allowed-tools` são ignorados e informados. Autoaprovação, credenciais e pedidos para ampliar permissões são recusados. Envio externo desligado por padrão. Acesso restrito ao projeto de origem.
- **Backup versão 4.** Inclui resumo, próxima ação e vínculos dos espaços (space-links-v1) e a configuração de skills por projeto. Aceita backups 1 a 4. Não sobrescreve dados novos nem restaura `envio.externo` automaticamente.
- **074-04.** O escritório e o chat contam os funcionários prontos com o mesmo critério: autorização de API e tarefas em andamento.
- **074-05/06.** Linha de pausa separada por tipo (térmica, memória, provedor). O 503 e o 429 mostram a causa e o horário de retomada, inclusive na pausa local seguinte, sem trocar de provedor.
- Sem alterações em perfis Web, sessões, modelos, abas, downloads ou runtime nativo. Consulte docs/PENDENCIAS_0.7.6.md, docs/TEST_REPORT_0.7.6.md e docs/CHECKLIST_A14_0.7.6.md.

# 0.7.5 · Workspace

16/12/2026 · Android 47 · base 0.7.4 (46)

- Área de trabalho por projeto com criação, retomada, resumo, próxima ação, conversas, documentos, conhecimentos aprovados, tarefas e resultados. Vínculos por identificador. A conversa geral continua disponível.
- A seleção do Markdown ocorre depois de liberar a trava de importação. A conversa guarda seu próprio consentimento para referências externas. A fila de tarefas e a busca local usam o identificador do espaço.
- Revisão com lote, parte e origem. Registro local por documento e analisador. Tratamento distinto de 503 e 429, consulta offline e proteção contra reenvio ambíguo.
- Perguntas sobre versões exigem fonte específica. O executor apresenta o resultado da ferramenta no aparelho e evita o envio de volta ao modelo. O escritório usa um critério comum de prontidão para texto.
- Modelo Genesis distribuído com perfil neutro e reconhecimento dos hashes anteriores. Sem alterações nos perfis Web, armazenamento de chaves, downloads ou runtime nativo.

Consulte docs/PENDENCIAS_0.7.5.md, docs/TEST_REPORT_0.7.5.md e docs/CHECKLIST_A14_0.7.5.md. Os registros abaixo pertencem às entregas anteriores.

# laCreme 0.7.4 · Helena supervisora

16 de dezembro de 2026 · Android 46 · atualização da 45. Mesmo `applicationId` e mesmos armazenamentos. Compilada e testada neste ambiente (207 testes, 0 falhas; lint sem erros). O APK entregue está assinado com a chave de **depuração**, porque a keystore definitiva não estava disponível: veja `docs/TEST_REPORT_0.7.4.md`.

- **Motor de ferramentas da Helena** (`HelenaTools.kt`, `ToolRuntime.kt`). Registro único com 10 ferramentas: `equipe.listar`, `equipe.capacidades`, `abas.listar`, `tarefa.planejar`, `tarefa.delegar`, `tarefa.resultado`, `atividades.listar`, `memoria.consultar`, `memoria.propor` e `memoria.reorganizar`. Cada uma tem parâmetros, permissão e ambiente. O motor não depende do modelo: as frases do usuário são resolvidas no aparelho, e Gemini ou outra API podem pedir uma ferramenta em JSON (`{"ferramenta":…}`). A chamada é validada, executada e devolvida ao modelo numa segunda chamada. As respostas mostram o rótulo "Ferramenta · …" quando houve execução real.
- **Delegação corrigida.** "Peça para o zEric escrever…" agora encontra o funcionário pelo nome, pela aba ou pelo provedor, sem exigir dois-pontos, e cria a tarefa já atribuída a ele. Funcionários de aba web continuam em **fluxo assistido**, por respeito aos termos dos serviços: a etapa mostra "Copiar pedido e abrir aba" (copia e abre a aba certa com um toque) e depois "Colar resposta". A Helena diz isso explicitamente e não afirma ter enviado nada.
- **Perguntas de estado em linguagem natural:** "quais funcionários estão disponíveis?", "o que o zEric pode fazer?", "quais abas estão abertas?", "o que está rodando agora?", "mostre o resultado da tarefa".
- **Recuperação de memória unificada** (`recallMemory`). Considera título, corpo, aliases, projeto, relações e raridade dos termos. Exige cobertura mínima e números presentes: "Projeto Abacaxi Lunar 987654" responde "Não encontrei registros na memória sobre…", sem falso positivo. As fontes aparecem como chips com nome legível e abrem o conhecimento no Segundo Cérebro. O status é indicado como fato aprovado, hipótese, proposta, desatualizado ou substituído.
- **Relações do Segundo Cérebro.** "Sugerir relações" (no cartão "Organização" ou pela frase "reorganize a memória") analisa os conhecimentos existentes sem reimportar e propõe relações com evidência (mesma seção, citação explícita, mesma origem). As propostas vão para a revisão, com aprovação individual ou em lote. Pares já ligados, descartados ou pendentes não se repetem. O cartão mostra órfãos e possíveis duplicatas, que **não** são mescladas automaticamente.
- **Decisões e contradições.** "Memorize que…" ou "Registre a decisão:…" extrai só o conhecimento, sem as instruções. A proposta fica vinculada às entidades citadas e ao projeto ativo, e não mais em "Geral". Uma decisão que contradiz outra aprovada (tecnologia, data ou valor) gera uma proposta de divergência, inclusive em conversa nova. Ao aprovar, a decisão anterior é preservada e ligada pela relação "substitui".
- **Interface (design 0.7.3 mantido).** O teclado fecha ao enviar e ao rolar. A área de mídia some enquanto se digita. "Detalhes da tarefa" só aparece com tarefa ativa. Chips mostram a atividade real dos funcionários ("trabalhando", "aguardando você", "pausa por limite"). O Markdown passa a renderizar tabelas.
- **Estabilidade.** O wake lock é renovado a cada 50 min enquanto houver atividade (antes expirava aos 60 min). Uma atividade em execução sem progresso há 4 min recebe o aviso "Sem progresso há N min", na Central e na ferramenta `atividades.listar`.
- **Helena Skills.** O registro de ferramentas aceita Skills com nome, descrição, entradas, saídas, permissões e ambiente. Há três Skills reservadas, indisponíveis e sem motor implementado.
- Sem migração destrutiva. Os campos novos (`links` das propostas e `sources` das mensagens) são opcionais, e os dados da 0.7.3 são lidos sem conversão, com teste.

# laCreme 0.7.3 · Helena resiliente e nova navegação

16 de dezembro de 2026 · Android 45 · atualização da 44. Mesmo pacote e mesma assinatura. Não compilada neste ambiente: veja `docs/TEST_REPORT_0.7.3.md`.

- **Alternativas autorizadas no chat.** Se a API principal atingir o limite, ficar indisponível ou recusar o modelo, a Helena oferece outra API gratuita autorizada ou a Helena Local. Com "Trocar automaticamente entre APIs gratuitas" ligado, a troca acontece sozinha e com aviso, só quando o provedor não chegou a receber o pedido. Rede e tempo esgotado ficam com o usuário.
- **Memória nas conversas.** A recuperação considera título e corpo, palavras inteiras e flexões, ignora palavras vazias, prioriza o projeto ativo e mostra natureza e origem. O envio de memória aprovada às APIs exige uma opção própria, desligada por padrão. A linha "Memória consultada" informa o que foi usado.
- **Modelo local.** Um tempo esgotado com texto gerado vira resposta parcial com "Continuar". As mensagens diferenciam cancelamento, tempo antes da resposta e tempo durante a resposta. O contexto Genesis e a memória encolhem no modo econômico e sob aquecimento, e as threads caem para 2 no nível térmico 2. O diagnóstico registra o tamanho do pedido.
- **Atividades e laboratório.** Registros "em execução" sem tarefa ativa deixam de bloquear novos benchmarks. O tempo de espera do serviço em segundo plano tem mensagem própria e prazo de 15 s. A conferência SHA-256 do GGUF mostra progresso, o bloqueio informa qual atividade ocupa o processamento e timeouts aparecem como "Tempo esgotado" na comparação.
- **Navegação nova.** Barra inferior com Helena, Abas e Mais. Gaveta com conversas, nova conversa, busca e configurações. Central "Mais" com todas as áreas e números reais. Configurações agrupadas com busca. Cabeçalho único com motor e indicador de atividades. Saudação com sugestões reais. "+" contextual, com Imagem → Vídeo só quando pertinente. Paleta escura em camadas com lavanda e monograma LC.
- **Testabilidade.** Regras puras separadas em `BrainAnalysisRules.kt`, `OfficeRouting.kt` e `HelenaResilience.kt`. Novo `HelenaResilienceTest` com 13 casos. Harness JVM em `tools/jvm-harness`.
- Sem migração destrutiva. Sessões, cookies, contas, chaves, conversas, arquivos, modelos e memória usam os mesmos armazenamentos. Pendências em `docs/PENDENCIAS_0.7.3.md`.

# laCreme 0.7.2 · Inteligência Central e Orquestração

15 de dezembro de 2026 · Android 44 · atualização da 43.

- Chat com escolha de motor, consulta offline, controle de contexto e nova tentativa após erro local. Seleção de módulos Genesis por tarefa.
- Planejamento pelo chat e seleção local entre funcionários elegíveis. Resumo das etapas. A aprovação e as ações manuais continuam necessárias.
- Segundo Cérebro com classificação ampliada de estado, intenção e referências, caminho da seção, revisão por grupos, filtros e reanálise com preservação de edições pendentes.
- Modo econômico, diagnóstico de recursos, retomada de benchmarks, tratamento de falhas de rede e encerramento de registros interrompidos.
- Transferência assistida de imagem com verificação de integridade e de vínculo, entrada manual e verificação mais estrita do envio no navegador.
- Atalhos recolhidos durante digitação e rolagem para controles de mídia. Sem migração destrutiva ou mudança de perfis. Validação física pendente.

# laCreme 0.7.1.12 · Helena Genesis

15 de dezembro de 2026 · Android 43 · atualização da 42.

- Nova área em Inteligência da Helena. Pacote inicial 1.0, importação de ZIP e Markdown individual, validação, histórico por conteúdo, edição, comparação, restauração, aprovação e controle de envio a APIs por módulo.
- Composição de instruções por tarefa com prévia local e de API. O envio remoto exige liberação individual. As ferramentas existentes conservam autorização e validação próprias.
- Importação com natureza, destino, finalidade e escolha de analisador. A opção de arquivar guarda somente a fonte. Os documentos novos deixam de gerar conhecimentos de seção automaticamente. As seções antigas permanecem.
- Categoria Ferramenta, criação manual de documentos, agrupamento, fontes, edição de sugestões e revisão em lote com confirmação. Vínculos aprovados têm histórico próprio.
- Metadados opcionais em propostas e orientações locais de análise. Sem renomear o armazenamento existente, apagar sessões ou alterar o Runtime. O pacote pessoal não inclui modelos nem chave de assinatura.
- Validação no aparelho e pendências para Helena Core descritas no checklist e roadmap. A versão 0.7.2 não foi iniciada.

# laCreme 0.7.1.11 · Functional Stabilization

Versão Android 42, variante debug com helenaPreview=true e configuração de assinatura permanente. Base 0.7.1.10, código 41. Candidata à validação no Galaxy A14.

- Escritório, edição de funcionários e tarefas compartilham a área útil da janela principal. Rodapés e formulário de delegação permitem rolagem.
- A frase “na aba gpt zeric me gere uma imagem” aciona o pedido de descrição e deixa o comando no campo para completar. A busca considera também o nome do funcionário Web, identificadores e a ordem das palavras. Um destino ambíguo exige intervenção. O fluxo individual valida a aba e a permissão de arquivos antes de iniciar.
- Pedidos explícitos de texto em aba com verbos suportados abrem o plano para revisão. A escolha dirigida deixou de desempatar em favor da API. Verificação de sessão nas abas já abertas ao entrar na equipe, com estados separados para verificação inconclusiva e ausente.
- Memória reconhece campos Markdown em negrito. Evidências conservam o trecho original mesmo quando a resposta omite a ênfase. Partes rejeitadas ficam pendentes e o progresso prossegue. A revisão continua obrigatória.
- Laboratório registra RAM disponível, sinal de pouca memória, limite do sistema, nível térmico e caso interrompido na pausa de proteção. Falhas de carregamento ficam fora do total de casos concluídos. Uma reserva atômica protege a entrada no runtime.
- Conversas permitem pesquisa sem acentos. A Central preserva falhas retomáveis inclusive na rotação automática do histórico. Para remover uma falha recuperável, cancele a operação antes.
- Sem migração destrutiva, troca de inteligência principal, alteração da rotina de OTP ou mudança de logotipo. Helena Core continua planejado.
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
