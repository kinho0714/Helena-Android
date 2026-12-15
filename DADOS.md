# Dados e continuidade da instalação

As preferências e os caminhos files/ e cache/ abaixo são relativos a esta instalação Android. SharedPreferences gera os XML no espaço privado do pacote. Os arquivos apresentados no pacote de transferência são fonte e artefatos de build.

| Dados | Persistência observada no fonte |
|---|---|
| Abas, contas Web e OTP | SharedPreferences workspace, incluindo tabs, selected, assistant, removed, web-emails e web-sign-in-tab. O registro serializado preserva o ID da aba e o nome do perfil pelo qual AccountBrowser seleciona o armazenamento de cookies do WebView via AndroidX WebKit. O histórico em Bundle de Activity usa helena.browser.history. O estado restaurável de login guarda o ID da aba, sem guardar URL de autenticação ou código OTP. |
| Chaves de API | SharedPreferences helena_connections. A chave de cada provedor é cifrada com AES/GCM, contexto autenticado por nome do provedor e chave do AndroidKeyStore no alias helena.api.connections.v1. A escolha do modelo fica em <provedor>_model. O projeto não usa EncryptedSharedPreferences. |
| Chat e preferências de inteligência | SharedPreferences helena_chat. Conversas e rascunhos têm variantes por ID do projeto, com modelo, política de uso e estado relacionado a despachos. |
| Funcionários | Registro decodificado de workspace na chave office-v1. Estatísticas observadas em office-usage-v1. Cada vínculo usa IDs de aba ou origem definidos no escritório. |
| Projetos e originais | SharedPreferences helena_projects, chaves items e active. Originais em files/project-documents/<UUID>.md; documentos independentes da Memória em files/project-documents/brain-originals/<digest>.md. |
| Segundo Cérebro, grafo e análises | JSON files/second-brain/knowledge.json, formato lacreme-brain, escrita v2 e leitura v1/v2. Sugestões em files/second-brain/review.json. Checkpoints em files/second-brain/analysis/*.part-count. O grafo antigo v1 é lido sem a coleção de revisões v2. ProjectStore mantém vínculo com o original pelo conteúdo e ID. |
| Modelos locais e laboratório | SharedPreferences helena_local_v1. Modelos completos e parciais em files/local-models/ com nomes do catálogo, .gguf e .part. Relatório em files/local-lab/runs.json. A bateria atual é v2 e relatórios antigos podem continuar no arquivo. |
| Tarefas e mídia | Delegações em files/office-tasks/<id>.json, esquema v1, e retornos em files/office-artifacts/. Atividades em background-jobs-v1. O fluxo de imagem/vídeo usa image-video e files/media-jobs/<id>/. |
| Downloads | HTTP temporário em cache/ com web-<chave>.part e web-<chave>.etag quando disponível. A ponte blob usa temporários aba-*.part. No Android 10 ou posterior, o app publica via MediaStore em Download/laCreme. Nas versões anteriores, o local vem da seleção no sistema. |
| Backups | ZIP portátil lacreme-portable. Leitura v1/v2/v3 e escrita v2/v3 conforme a inclusão da memória. O arquivo de Memória usa lacreme-brain-archive v1. A restauração mescla estruturas portáteis e trata conflitos de IDs e conteúdo. A saída é escolhida pelo usuário. Sessões Web, segredos de API, pesos e despachos em curso ficam na instalação original. |

Não há banco Room, DataStore nem enumeração de migrações SQL no projeto. Além dos leitores versionados, os formatos das preferências têm compatibilidade por chave e campos opcionais. Os testes existentes cobrem backup, material portátil, grafo e navegação.

Para a atualização visual, conserve br.com.helena.mobile.preview, certificado definitivo e VersionCode crescente. Preserve IDs e perfis das abas, chaves e arquivos das preferências, alias do Android Keystore, identificadores dos projetos e funcionários e leitores históricos do grafo e dos backups. Use Atualizar no instalador Android, mantendo dados e instalação. A validade de uma sessão Web ainda depende do provedor e do dispositivo.
