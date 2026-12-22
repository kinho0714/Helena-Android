# laCreme Android 0.8.4 • integração

Base oficial integrada 0.8.3 (55), com as duas entregas incrementais aplicadas ao módulo app. Os manifestos originais em docs/084/CLAUDE e docs/084/MUSE descrevem o estado antes da integração. Consulte também docs/084/AUDITORIA_083.md. Os arquivos de produção entregues pelas frentes não se sobrepunham. Os relatórios permanecem separados.

## Caminhos de interface

Workspace (ProjectDesk) dá acesso a Skills, Terminal e Integrações, incluindo CodexCentral. Equipe e Tarefas usam OfficePanel e DelegationPanel. Os componentes compartilhados estão em Visual084Components. A inspeção das ligações e os testes de lógica não comprovam o layout no aparelho.

## Navegação

Provider, AccountTab, MainActivity, AccountBrowser, BrowserNavigation e consumidores de backup e escritório distinguem navegação de capacidade nativa. Gemini, Copilot, Muse, Grok, Mistral, Qwen, OpenRouter e site personalizado passam pelo controle de origem HTTPS e suporte aos perfis. Autorizar a navegação não libera automaticamente a ponte de downloads ou scripts. Os quatro provedores históricos com capacidades nativas são ChatGPT, Claude, Perplexity e DeepSeek. Hosts externos, inclusive federação de identidade, podem precisar de intervenção. Não há transferência de cookies do navegador externo.

## Continuidade

Manter br.com.helena.mobile.preview e usar -PhelenaPreview=true. A variante debug do projeto é configurada para distribuição com chave externa e depuração desabilitada. Não publicar uma compilação com a chave de desenvolvimento. O pacote fonte não contém o material de assinatura. Nenhum reset de perfis, arquivos, banco ou preferências foi introduzido. As sessões também dependem dos provedores e precisam de verificação física.

## Ponte do Termux

O APK transporta a ponte, mas não substitui a instalação separada no Termux. Termine ou recupere trabalhos em curso antes de parar o servidor. Exporte novamente a ponte em Integrações e atualize os arquivos do programa seguindo o README da ponte, mantendo perfis e configurações privadas. Reiniciar o processo encerra sessões em memória. Não reenvie automaticamente trabalhos sem confirmação. O ajuste de múltiplas sessões exige o novo servidor.
