# Auditoria da laCreme 0.6.6

Auditoria estática realizada antes das mudanças da 0.6.7, a partir do fonte de 61 arquivos recuperado e dos dois APKs entregues. O APK de referência da 0.6.6 tem SHA-256 `be9b279b70099c1be1bebc02f2a3abf9546f6389db86e4ec38f44c97077e64b8`, igual ao artefato anterior.

| APK de entrada | ApplicationId | VersionCode | SHA-256 do certificado |
|---|---|---:|---|
| laCreme Teste 0.6.6 | br.com.helena.mobile.preview | 25 | 467ab138cddbcdc5732e551e3651f87ce973ec5dcd238eedd6cabedf1cefa75e |
| laCreme 0.6.5 com visual do Claude | br.com.helena.mobile | 23 | ded4851cbbfa5805cae93076b1895970bf4a628bdf4460e6f3a4cf31fffde7e3 |

## Base a preservar

| Fluxo | Evidência no fonte | Decisão 0.6.7 |
|---|---|---|
| Visual do Claude | LaCremeTheme, LaCremeScreens, HelenaChatScreen, dois drawables de marca | Manter tema, composição, ícones, navegação e estilos. Adicionar o acesso ao backup em Projetos. |
| Abas, perfis, sessão | MainActivity, Workspace, AccountBrowser, BrowserNavigation | Preservar formato e identificadores existentes. Restaurar somente itens novos sem importar perfil nem cookies. |
| Downloads e mídia | TabDownloads, TabDownloadScript, ImageVideoWorkflow, ImageVideoJob, WanVideo | Manter mecanismos e formatos. Arquivos públicos continuam em Downloads/laCreme. |
| Chat e provedores | HelenaChat, HelenaApi, IntelligencePolicy, ConnectionVault | Manter modelos locais, catálogo de APIs, política de custo e cofre. |
| Projetos | ProjectStore, ProjectContext | Reaproveitar o índice, o limite e os arquivos Markdown. Importação existente normaliza o texto e guarda cópia no espaço privado. |
| Backup | Manifesto desativa backup do Android. Projetos oferece apenas importação individual. | Adicionar exportação e restauração portátil, com validade do formato e limites verificados antes de pedir confirmação. |
| Assinatura | O build anterior lia LACREME_SIGNING_* ou usava a assinatura de depuração. A chave 0.6.6 estava em armazenamento temporário podado. A busca restrita pela chave não encontrou uma cópia. | Manter ApplicationId .preview, avançar VersionCode e emitir nova identidade persistível. O APK contém o certificado público. O backup legado precisa ser feito antes da reinstalação. |

Nenhuma regressão nova de WebView, login, mídia ou navegação foi reproduzida nesta auditoria estática. O cenário em que um modelo local altera fatos ou repete ideias continua sendo uma limitação observada no piloto. Testes automatizados e checklist físico serão registrados separadamente. O trabalho da 0.6.7 se restringe à fundação e ao backup.
