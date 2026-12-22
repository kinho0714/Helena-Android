# Termux — frente B 0.8.3

## Pré-requisitos e preparação

Esta frente implementa o adaptador, **não** o serviço/pareamento (frente C), integração ao Android (A), atualização do asset ou APK. Aguarde a integração oficial antes de instalar/atualizar a ponte. Não use este ZIP isolado para substituir a ponte em uso.

No Termux privado do titular, Node 24 e Codex CLI instalado no prefixo confiável:

```sh
node --version
command -v codex
"$PREFIX/bin/codex" --version
"$PREFIX/bin/codex" login status
"$PREFIX/bin/codex" exec --help
"$PREFIX/bin/codex" features list
"$PREFIX/bin/codex" app-server --help
```

São verificações locais de metadados/ajuda, sem prompt. Não cole a saída bruta do login ou de configuração em relatórios. Não instale binários de origem incerta. O módulo verifica o caminho absoluto do pacote, seu alvo, dono e permissões; não usa o PATH do pedido. A variante adaptada 0.163.0 precisa ser confirmada no aparelho: ajuda, formato de recursos, sandbox e capacidades podem divergir do upstream.

### Perfil default

O serviço C deve preservar o HOME privado original do Termux e CODEX_HOME herdado, quando definido como caminho absoluto privado dentro desse HOME; caso contrário, o padrão é `$HOME/.codex`. Não altere o CODEX_HOME global, não mova, não copie e não exiba o arquivo de autenticação. Se já existir login ChatGPT em armazenamento de arquivo, o titular não precisa refazê-lo. A ponte usa o próprio CLI para detectar sessão, não lê credenciais. Se o ambiente estiver em keyring, API key, CODEX_HOME fora do HOME privado, configuração gerenciada não verificável ou distribuição sem as restrições exigidas, a ponte pode bloquear honestamente. Não migra nem exporta o keyring automaticamente.

### Perfil adicional (exemplo: trabalho)

Escolha um identificador ASCII [A-Za-z0-9_-] de 1 a 48 caracteres, distinto de `default`. Execute **somente** pelo titular e após confirmar que este é um perfil novo, nunca para copiar uma sessão existente:

```sh
umask 077
PROFILE_HOME="$HOME/.helena-codex/profiles/trabalho"
mkdir -p "$PROFILE_HOME/.codex"
chmod 700 "$HOME/.helena-codex" "$HOME/.helena-codex/profiles" "$PROFILE_HOME" "$PROFILE_HOME/.codex"

# Login interativo próprio; as variáveis afetam apenas este processo.
env -i HOME="$PROFILE_HOME" CODEX_HOME="$PROFILE_HOME/.codex" \
  PREFIX="$PREFIX" PATH="$PREFIX/bin" TMPDIR="$PREFIX/tmp" LANG=C.UTF-8 \
  SSL_CERT_FILE="$PREFIX/etc/tls/cert.pem" \
  "$PREFIX/bin/codex" -c 'cli_auth_credentials_store="file"' login

# Verificação local sem prompt de modelo.
env -i HOME="$PROFILE_HOME" CODEX_HOME="$PROFILE_HOME/.codex" \
  PREFIX="$PREFIX" PATH="$PREFIX/bin" TMPDIR="$PREFIX/tmp" LANG=C.UTF-8 \
  SSL_CERT_FILE="$PREFIX/etc/tls/cert.pem" \
  "$PREFIX/bin/codex" -c 'cli_auth_credentials_store="file"' login status
```

Caso o login interativo padrão não funcione no Termux, veja `codex login --help`: se e somente se o CLI oferecer login manual por dispositivo, o titular pode optar por ele. Não automatize login, não forneça chaves/tokens em argumentos e não use links simbólicos/hardlinks para arquivos de autenticação. O diretório e os metadados do arquivo adicional devem permanecer privados (0700 e sem permissões para grupo/outros, respectivamente). O perfil só é habilitado com sessão ChatGPT confirmada; nunca há fallback para default. O identificador não revela e não prova uma identidade: conferir manualmente as contas escolhidas no login, sem enviar identificadores ao app. Não alternar perfis para contornar cotas.

## Como a restrição funciona

- Cada operação tem cwd vazio e HOME/XDG/TMP descartáveis 0700, CODEX_HOME específico e ambiente reduzido. O controle negativo usa outro CODEX_HOME vazio. A sessão real só é usada após o controle confirmar que está deslogado.
- A CLI deve suportar `--ignore-user-config` e todos os flags contratuais, inclusive sandbox read-only e ephemeral; não há modo degradado que execute sem as proteções. Recursos essenciais devem constar e confirmar desativação. Configurações extras, ferramentas e hooks são desabilitados; sem MCP, busca web, plugins ou injeção de contexto de projetos. Políticas/AGENTS não verificáveis bloqueiam.
- Read-only restringe escrita, não garante confidencialidade nem bloqueia leitura arbitrária. HOME/cwd separados não são uma nova fronteira de segurança entre processos com o mesmo UID. O pacote Termux e o próprio Codex precisam ser confiáveis. Não envie credenciais ou dados sensíveis no texto aprovado. A detecção de padrões óbvios de segredos não é DLP completa.
- Pertence ao CLI a manutenção de suas próprias credenciais e estado de autenticação. O adaptador jamais lê ou copia conteúdo de auth.json. No perfil adicional só inspeciona metadados de arquivo para rejeitar links/permissões inseguras.
- Se um encerramento for inconclusivo, a instância do adaptador fica bloqueada; não repetir o ID. Se houver área temporária órfã em `$HOME/.helena-codex/work/session-*`, limpar manualmente apenas depois de confirmar que o serviço e o processo filho já terminaram. Nunca apagar `profiles`, `$HOME/.codex` ou o diretório de pareamento.

## Testes locais e aceite posterior

Após integrar o fonte B+C, os testes B podem ser executados do diretório de fontes:

```sh
node --test tools/helena-bridge/codex/adapter.test.js
```

São fixtures, não acessam conta, não inicializam a CLI real e não consomem cota. Na ponte oficial, primeiro observar `estado_codex` de default e do perfil adicional sem enviar texto; conferir com as contas escolhidas pelo titular. Cotas podem permanecer desconhecidas se o App Server ou seu esquema não funcionar.

Somente após integração, autorização do titular e teste substituto B+C, realizar o aceite físico do contrato no chat original: aprovar uma única vez “Responda somente HELENA_CODEX_OK”, conferir destino, usuário/perfil, resultado e estado. Testar recusa, toque duplo, cancelamento pós-envio, troca de projeto e perda de sessão sem repetir iniciar. Esta etapa não foi executada nesta frente.

## Referências técnicas consultadas

- https://developers.openai.com/codex/cli/reference
- https://developers.openai.com/codex/config-reference
- https://developers.openai.com/codex/app-server

Documentação upstream consultada para flags, configuração e protocolo; não substitui a confirmação das capacidades do binário Termux real.
