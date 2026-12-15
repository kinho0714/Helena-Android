# Auditoria da laCreme 0.6.9

A base é o complemento assinado, VersionCode 29. A fila em `DelegationStore` persiste projeto, etapas, responsáveis, arquivos e a evidência de envio. `HelenaOrchestrator` confirma a retomada de situações incertas em vez de repetir a chamada. Atividades Web são assistidas e o código de seleção e execução permanece na base. A bateria do complemento será rodada separadamente antes da entrega.

A tela de Projetos e o histórico do chat usam `ProjectStore`, `ProjectDocument` e `ProjectContext`. Os Markdown antigos já estão em armazenamento privado. Nas importações antigas, o BOM era retirado e o texto regravado. Só é possível preservar os bytes da cópia que a instalação ainda possui. O novo importador vai conservar integralmente os bytes. O backup v2 exporta projetos, abas e equipe e evita sessões, chaves e cookies.

A navegação da base tinha três destinos. Equipe e Tarefas estavam no menu de opções da Helena. Esta versão dá acesso direto a essas funções no chat e adiciona um destino de Memória. Arquivos, sessões, downloads e armazenamento de funcionários permanecem nos serviços existentes.
