# Arquitetura

- `MainActivity` hospeda o chat e a área de contas web. Mudanças de tela e teclado tratadas pela atividade preservam a instância da WebView.
- `Workspace` salva abas, seleção, seção ativa e endereços reconhecidos de conversas, sem parâmetros de URL ou fragmentos.
- `AccountBrowser` associa um perfil AndroidX WebKit a cada aba interna, retém normalmente até três WebViews e protege a mais recente, o seletor ativo e leituras blob. O histórico em memória tem até seis snapshots, com 96 KiB por aba e 256 KiB para o Bundle de histórico. Na recuperação, o app tenta o snapshot e pode reabrir a última conversa reconhecida no mesmo perfil. A navegação externa é uma escolha explícita e usa a sessão do navegador externo.
- `HelenaChat` mantém o chat em um ViewModel. O histórico e o progresso são salvos depois de cada etapa. Uma consulta interrompida pela morte do processo pode ser retomada pelo usuário.
- `HelenaRouting` resolve provedor único, execução em sequência e comparação. `HelenaApi` envia solicitações de texto aos endpoints oficiais de OpenAI, Anthropic e Gemini por HTTPS com redirecionamento desativado.
- `ConnectionVault` cifra separadamente a chave de cada provedor usando AES-GCM e uma chave do Android Keystore. O histórico e o rascunho ficam no armazenamento privado do app. As sessões WebView e suas credenciais ficam com o navegador.

- `ProjectStore` importa cópias privadas de documentos Markdown escolhidos pelo usuário. Metadados, conversa e rascunho usam o identificador do projeto. As chaves de armazenamento anteriores continuam servindo à conversa geral.
- `ProjectContext` seleciona trechos para a solicitação de IA e interpreta comandos locais de aba. Somente mensagens do usuário entram no resolvedor de comandos. Conteúdo de documentos e respostas de modelos são tratados como texto.

- `TabSession` reconhece o comando de verificação e classifica sinais da interface como enum. `AccountBrowser` consulta as páginas HTTPS dos provedores suportados no perfil correspondente. Abas sem uma página carregada são verificadas com uma WebView temporária, uma de cada vez, com limite de tempo total. O resultado fica na conversa local.
- `ChatMarkdown` usa a árvore CommonMark para renderizar texto em Compose. HTML permanece texto e o conteúdo renderizado não executa scripts.

- `BrowserNavigation` restringe navegação interna de nível superior a origens HTTPS dos provedores configurados, com porta HTTPS padrão. Quando o provedor redireciona para login federado, o app cancela a navegação e reabre o site no perfil atual. A recuperação automática tenta uma vez e revela a WebView assim que a página volta a renderizar. A aba e a visualização expandida usam o mesmo perfil.
- `BrowserLauncher` abre o navegador do Android para serviços externos e links externos selecionados pelo usuário. A criação e o login das abas com suporte interno usam a página do próprio provedor no perfil da aba.
- O catálogo de e-mails e suas associações são guardados em `Workspace`. Cada aba interna continua vinculada ao perfil WebView criado a partir do identificador da aba. O atalho de ChatGPT no Chrome usa apenas o pacote do Chrome e os dados da sessão desse navegador.


- A verificação de MULTI_PROFILE acontece antes de criar e associar WebViews internas. Se faltar suporte, a página pode ser aberta no navegador externo, com a sessão desse navegador.
- A barra de download publica arquivos em Downloads/laCreme com MediaStore a partir do Android 10 e usa o seletor nas versões anteriores. Após a publicação de uma imagem, a aba de origem oferece uso explícito no fluxo pendente. O arquivo é importado pelo URI do Android e o Wan só é acionado quando o usuário retoma o fluxo.

## Fundação 0.6.7

A base usa Compose, ViewModel, armazenamento privado e um runtime local ARM64 sob demanda. A 0.6.7 mantém o ProjectStore e Workspace sem alterar seus esquemas. HelenaApi também inclui OpenRouter. LocalModels mantém apenas o processo de inferência ativo durante a consulta, com modelos baixados separadamente.

O BackupArchive é um ZIP versionado com manifesto e arquivos Markdown. Lê um documento por vez dentro dos limites do ProjectStore. O seletor do Android concede acesso ao arquivo escolhido. BackupPanel mostra contagens e confirma a mesclagem. A recuperação cria IDs de aba novos sem conectar perfis antigos. ProjectStore grava arquivos adicionados antes de publicar o novo índice. O Workspace mantém o ID selecionado e os IDs de abas atuais. Caso projetos já tenham sido gravados e o salvamento das abas falhe, o app informa o resultado parcial.

As estruturas propostas para funcionários, fila, grafo e Skills estão em [AI Office](AI_OFFICE.md), [Second Brain](SECOND_BRAIN.md) e [Skills](SKILLS.md). Elas serão introduzidas somente nas etapas correspondentes.

## AI Office 0.6.8

`OfficeLink` referencia o UUID de `AccountTab`, um `Engine` do cofre de conexões ou um `LocalModel`. `Workspace` persiste os funcionários com seus próprios UUIDs. `OfficeRuntime` observa o estado dos fluxos existentes. O painel consulta os dados disponíveis e só aciona o navegador quando o usuário abre uma aba.

`OfficeAssignment` permite relacionar o UUID do funcionário a um ID real de tarefa exposto pelo fluxo Imagem → Vídeo. Preferências e permissões fazem parte do cadastro persistido. A validação do uso dessas preferências na seleção de funcionários entra com a delegação da 0.6.9.

## Second Brain 0.7.0

`BrainGraph` organiza nós, arestas, fontes e eventos. `BrainEdit` define as alterações que são validadas antes de `BrainJournal` gravar. Os documentos permanecem sob `ProjectStore`. As projeções dos projetos existentes usam os UUIDs anteriores, e a mesclagem de backup resolve diferenças de identidade pelo documento. `BrainStore` executa operações locais. `BrainArchive` fornece JSON e Markdown portáteis, originais e verificação de integridade. Veja [Second Brain](SECOND_BRAIN.md) para os limites e o contrato de revisão da memória.

## Orquestração híbrida e segundo plano na 0.7.1.2

- O app inicia serviços visíveis sob demanda. Transferências e solicitações de rede usam o tipo Android dataSync. Benchmarks e análise offline usam specialUse no Android 14 ou posterior. A Central acompanha as mesmas tarefas das notificações. Uma operação de processamento local pode funcionar por vez.
- A execução pode sobreviver à troca de tela. Após perder o processo, a Central carrega os registros em pausa e o usuário retoma pelo ponto persistido. As solicitações API com resultado incerto pedem conferência. Modelos guardam arquivo parcial privado e validam SHA-256. Arquivos de abas exigem o mesmo perfil e link para retomar um intervalo com validador forte. A leitura de blob requer a página.
- WorkManager é uma opção para manutenção adiável. UIDT é específico para transferências iniciadas pelo usuário no Android 14 ou posterior e tem regras próprias de retomada e visibilidade. O serviço visível também cobre as versões anteriores suportadas. O Android 15 limita dataSync e o timeout pausa o trabalho. Uma força de parada exige reabrir o app.
- A supervisora pode selecionar somente um índice conhecido do escritório. A fila persiste o plano e pede aprovação. Conexão, modelo e política de custos são revalidados na execução. O modelo recebe os nomes e as capacidades necessárias para escolher e o aplicativo acessa o cofre. Funcionários Web usam retorno manual validado.
- Memória em quatro fases. Armazenamento do original, análise segmentada, validação de citações e aprovação. CommonMark identifica a estrutura localmente. O modo automático usa a LFM3 instalada ou o importador. A escolha externa exige consentimento por documento e analisador, com validação literal e cursor por origem.
- O benchmark v2 registra checkpoint a cada caso e exporta notas separadas para semântica, JSON, prontidão operacional e falhas de execução. As quantizações continuam opcionais e o motor local admite uma inferência por vez.

[Trabalho em segundo plano](https://developer.android.com/develop/background-work) · [Tipos de serviço](https://developer.android.com/develop/background-work/services/fgs/service-types) · [Limites dos serviços](https://developer.android.com/develop/background-work/services/fgs/timeout) · [UIDT](https://developer.android.com/develop/background-work/background-tasks/uidt)
