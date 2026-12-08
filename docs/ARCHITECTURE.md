# Arquitetura

- `MainActivity` hospeda o chat e a área de contas web. Mudanças de tela e teclado tratadas pela atividade preservam a instância da WebView.
- `Workspace` salva abas, seleção, seção ativa e endereços reconhecidos de conversas, sem parâmetros de URL ou fragmentos.
- `AccountBrowser` associa um perfil AndroidX WebKit a cada aba interna, guarda até três WebViews, limita o tamanho do histórico serializado e restaura a navegação antes de abrir qualquer página inicial. A navegação externa é uma escolha explícita e usa a sessão do navegador externo.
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
