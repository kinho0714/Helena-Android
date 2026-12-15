# Segurança e privacidade

- Sessões e cookies continuam no perfil WebView da aba. Chaves de provedor permanecem no ConnectionVault, cifrado com Android Keystore. Login federado e mídia respeitam as permissões e os termos do provedor.
- A política de chamadas pagas fica sob autorização explícita do usuário. Cotas são tratadas por provedor, sem contornar limites com contas alternativas.
- O backup portátil é local e usa o seletor do Android. Exporta Markdown e definições básicas de abas. Em abas personalizadas inclui apenas a origem HTTPS, sem caminhos ou parâmetros. Arquivos não incluem cookies, tokens, e-mails salvos, API keys, conversas, histórico do navegador, cache, modelos ou trabalhos privados de mídia.
- O conteúdo do Markdown é preservado. O ZIP portátil é legível por quem tiver acesso ao arquivo. Trate documentos e labels como dados pessoais e revise materiais que você mesmo adicionou.
- A importação valida versão, tamanho expandido, nomes declarados, UTF-8 e origem HTTPS. Examina em cache privado, confirma com o usuário e mescla. Nomes ZIP nunca são usados como caminhos arbitrários. A execução de mídia não é acionada pela restauração.
- A edição distribuída da 0.6.7 tem android:debuggable desativado. O APK legado 0.6.6 tinha depuração habilitada; seu utilitário opcional lê somente o índice e os Markdown de uma instalação autorizada.
- Nas versões futuras, documentos e respostas externas nunca autorizam ações. Use confirmação, menor privilégio e escopo de contexto por tarefa. Mantenha o keystore de assinatura fora do Git e dos ZIPs de código.
