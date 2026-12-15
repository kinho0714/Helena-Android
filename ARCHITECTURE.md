# Arquitetura da laCreme 0.7.1.10

Um módulo Android :app com namespace Kotlin/Java br.com.helena. A variante de distribuição usa o applicationId br.com.helena.mobile.preview. A extensão local ARM64 fica em src/localPreview. O original detalhado permanece em HelenaAndroid/docs/ARCHITECTURE.md.

| Área | Pontos de entrada no projeto |
|---|---|
| Navegação principal | MainActivity, HelenaWorkspace e WorkspaceDock. Destinos Helena, Abas, Projetos e Memória. Atividades tem entrada direta. |
| Chat da Helena | HelenaChatScreen e HelenaChat, o AndroidViewModel. A interface apresenta mensagens, rascunhos, seleção de inteligência e atalhos. |
| Escritório e funcionários | OfficePanel, EmployeePanel, Office.kt, OfficeRuntime e OfficeUsage. Os vínculos identificam abas, APIs ou o modelo local. |
| Tarefas e delegação | DelegationPanel, DelegationPlan, DelegationRuntime, DelegationStore e HelenaOrchestrator. |
| Abas e login | WebTabs e AccountPanel em MainActivity, AccountBrowser, Workspace, BrowserNavigation e TabSession. Isolamento de perfis no WebKit quando suportado. |
| Projetos e backup | ProjectWorkspace em LaCremeScreens.kt, ProjectStore, BackupPanel e PortableBackup. |
| Segundo Cérebro e grafo | BrainScreen, BrainMap, BrainGraph, BrainStore e BrainPersistence. |
| Importação, análise e revisão | BrainImportDialog, MemoryEngineDialog, BrainMarkdown, BrainAnalysis, BrainWeb e BrainReviewScreen. |
| Atividades | ActivityCenter e BackgroundTasks, com notificação e registro para retomada. |
| Laboratório local | LocalLabScreen, LocalLab, LabExecution, LocalModels e LocalInference via JNI. |
| Downloads e mídia | AccountBrowser, TabDownloads, TabDownloadScript, ImageVideoWorkflow e ImageVideoControls. |
| Configurações | ConnectionsDialog e LocalModelsDialog em HelenaChatScreen, ConnectionVault e IntelligencePolicy. |
| Tema | LaCremeTheme, Material 3, vetores em res e estilos Android em values. Veja DESIGN.md e os recursos originais. |

A Activity integra os destinos Compose e as permissões. O AndroidViewModel HelenaChat mantém chat, conexões e acesso ao orquestrador. O chat usa classificadores determinísticos e os provedores configurados. A delegação resolve rotas autorizadas por capacidade, disponibilidade e política. HelenaOrchestrator valida a atribuição e persiste a etapa antes do despacho. HelenaApi executa chamadas autorizadas. Uma aba Web pode exigir intervenção e registro manual do resultado.

O coordenador BackgroundTasks existe por processo. TransferWorkService usa dataSync. ComputeWorkService usa specialUse no Android 14 ou posterior. Checkpoints de tarefas e análises ficam nos repositórios descritos em DADOS.md. Uma etapa externa com resultado incerto segue para conferência. Blob e sessão de aba dependem do contexto do WebView.

Os dados se distribuem entre SharedPreferences, documentos Markdown, arquivos JSON, armazenamento de perfis WebView e Android Keystore. Os arquivos estão descritos em DADOS.md. O projeto não declara Room, SQLite próprio ou DataStore.

## Pontos de integração da 0.7.1.10

- **Entrada e roteamento.** `HelenaWorkspace` em `MainActivity.kt` encadeia intenção de memória, delegação, mídia, verificação de sessão e abertura de aba. `HelenaChatScreen` chama o chat normal se o comando não foi tratado. `HelenaRouting.kt` e `HelenaChat.kt` escolhem provedores e modos do chat. Os três usos de IA (API de texto, conta em aba e inferência local) têm rotas e permissões independentes.
- **Mídia e escritório.** `singleImageRequest` e `singleImagePlan` tratam pedidos explícitos de imagem em aba interna do ChatGPT. `ImageVideoWorkflow` usa a ponte do WebView, valida o arquivo e persiste a etapa. A interface do escritório cria tarefas por origem e capacidade com `delegationCandidates`. Uma tarefa Web assistida registra retorno manual ou anexa o arquivo do fluxo. Confira o resultado antes de reenviar solicitação externa.
- **Conversas.** `HelenaThreads.kt` define metadados e chaves no `helena_chat`. `HelenaChat` guarda conversa ativa e arquivos de conversa lógica no mesmo SharedPreferences, com conteúdo e rascunho em chaves distintas por projeto e ID. O identificador `original` conserva a chave anterior. Tarefas continuam armazenadas no escritório. A associação `office-thread-<id>` indica o destino do retorno.
- **Memória.** `BrainAnalysis.kt` usa importação/extração nativa ou analisadores autorizados e mantém o cursor por documento e engine. `BrainReview.kt` valida JSON, citação, categoria e referência. `BrainStore` preserva as propostas para revisão antes de alterar o grafo.
- **Atividades e laboratório.** `BackgroundTasks` indexa operações de transferência e compute. `ActivityCenter` manipula a visibilidade de registros encerrados. `LabExecution` usa o mesmo runtime serializado, verifica GGUF antes de usar e preserva checkpoints por caso. `LocalLab` arquiva relatórios substituídos em `files/local-lab/archive/`.
- **Persistência.** [DADOS.md](DADOS.md) descreve a base histórica. Para conversar, laboratório e atividades prevalecem as extensões acima. A instalação em atualização preserva o namespace Android existente, os formatos armazenados e os perfis WebKit.
