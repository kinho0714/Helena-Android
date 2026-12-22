# Ponte 0.8.5 · Codex no Termux

## Novo na 0.8.4.1: configurar uma vez por conta

Um serviço local por perfil (conta) atende todos os projetos. Cada projeto usa endereço, token derivado, fila, recibos e destino próprios: nada passa de um projeto a outro.

```sh
node ~/helena-bridge/control.js versao
node ~/helena-bridge/control.js perfil parear default
```

O segundo comando inicia o serviço do perfil (se preciso) e mostra um código como `41873-ABCDE-FGHJK`. Digite-o na laCreme em Integrações → Codex → Conectar Codex. O código vale 5 minutos, uma vez, com 3 tentativas. Ele não é a senha da conta e a chave do perfil nunca aparece no terminal.

Depois disso, em qualquer projeto, a laCreme conecta sozinha. Se o Android encerrar o Termux, inicie de novo com:

```sh
node ~/helena-bridge/control.js perfil start default
```

O app reencontra o serviço, confere a prova da chave e reconecta, sem reenviar tarefas.

Outras operações: `perfil status default` e `perfil stop default`. Para outra conta, use outro perfil (por exemplo `trabalho`) com o login do Codex feito nesse perfil. Perfis não compartilham chave, porta, login nem cota. Para revogar a conta em todos os projetos: pare o serviço, revogue no app e apague `~/.helena-083/.perfis/default/chave`. Execuções em paralelo: `HELENA_CODEX_PARALELO=2 node control.js perfil start default` (padrão 1, máximo 4).

## Modo por projeto (0.8.4, continua compatível)

Use Node 24 com node:sqlite em Linux/Android e HOME privado do Termux. Este pacote já inclui as frentes B e C. Extraia a pasta helena-bridge completa em $HOME. Preserve as pastas privadas dos perfis.

```sh
cd ~/helena-bridge
node -e "require('node:sqlite')"
node control.js start aurora default
node control.js status aurora default
```

Troque aurora e default pelos IDs fornecidos pelo app. Use apenas letras ASCII, números, hífen e sublinhado, até 48 por ID. Cada comando retorna uma linha JSON. ready confirma o serviço MCP. A execução de IA exige o módulo B instalado, perfil configurado e login válido. Codex pode enviar o texto à nuvem e consumir a assinatura.

## Primeiro pareamento

1. Confira projeto, perfil, instance, destino e endereço retornados por status. Cadastre a URL exata no Workspace, exclusivamente para esse par. Nunca reutilize um endereço antigo após reiniciar. Não exponha a porta por túnel, proxy ou LAN.
2. O segredo fica em $HOME/.helena-083/aurora/default/token. Coloque apenas seu conteúdo no campo protegido do app. Não use cat, argumentos, logs, URL, chat ou captura. Prefira visualizador privado e digitação direta sem registro. Se usar Termux:API, desative histórico e sincronização da área de transferência e do teclado antes de usar `termux-clipboard-set < ~/.helena-083/aurora/default/token`. Após colar, use `printf ' ' | termux-clipboard-set` e limpe itens salvos. Se não tiver canal confiável, interrompa o pareamento. O segredo permanece no cofre entre reinícios. Nunca copie credenciais do Codex.
3. Teste a conexão uma vez. Confira estado_codex com o destino exibido. Aprove o texto exato e o perfil antes de iniciar. Guarde o ID da tarefa. Só considere resposta final quando consultar retornar o mesmo ID, concluido, pronto verdadeiro e texto não vazio. Consultas automáticas dependem de autorização limitada a esse ID e prazo no Android.
4. Não refaça a negociação durante o trabalho. Uma nova sessão substitui a antiga e descarta seus resultados. Em caso de incerteza, confira manualmente. Nunca repita iniciar para recuperar uma resposta.

## Parada, revogação e atualização

```sh
node control.js stop aurora default
node control.js status aurora default
```

Para revogar, confirme stopped, remova o acesso no app, feche o controlador automático e só então execute `rm -- ~/.helena-083/aurora/default/token`. O próximo start gera outro segredo e exige novo pareamento. Não apague recibos ou perfis. Para atualizar (0.8.5): pare cada perfil/par em uso (`perfil stop <perfil>`), faça backup da pasta atual (`cp -a ~/helena-bridge ~/helena-bridge.bak-0.8.4.1`), extraia o ZIP novo por cima somente em `~/helena-bridge`, inicie de novo e confira. Extrair por cima do serviço rodando **não** troca o processo ativo: ele continua com os módulos antigos em memória. Três versões distintas: a **exportada** (ZIP/asset), a **instalada** (`node ~/helena-bridge/control.js versao`, lê o arquivo em disco) e a **ativa** (campo `versao` na resposta `ready` de `perfil status`/`status`, gravado pelo processo em execução; instância nova após o start também prova processo novo). Reversão: pare o serviço, restaure a cópia `~/helena-bridge.bak-*` no lugar de `~/helena-bridge`, inicie e confira `versao` ativa. Pareamentos, chave-mestra, recibos e logins vivem em `~/.helena-083` e nos diretórios de autenticação, fora do ZIP: atualizar só a pasta da ponte os preserva, sem reparear e sem reinstalar a cada projeto. Não altere HOME, a pasta .helena-083 ou os diretórios de autenticação, e não apague recibos para liberar espaço.

## Diagnóstico

- UNSUPPORTED indica instalação incompatível. Confira Node com SQLite nativo. NOT_INSTALLED indica adaptador ausente. LOGIN_REQUIRED pede autenticação no perfil escolhido.
- BUSY pede nova consulta de status após alguns segundos. Não mate processos por PID. INVALID pede conferir IDs, dono, 0700 nos diretórios e 0600 nos arquivos. Evite armazenamento compartilhado, links e restauração parcial de estado.
- limite pausa o perfil inclusive em outros projetos. Confira estado_codex. Sem horário conhecido aguarde confirmação disponível do app-server. Nunca troque contas automaticamente. Uso de tokens não mede a cota.
- Android pode suspender ou matar o Termux e processos destacados. O controle depende das permissões e da política de execução do Termux. Um filho destacado não é um serviço Android garantido. Reconfirme status ao voltar. Após encerramento forçado, execução na nuvem pode continuar. A trava local termina com o processo. Confira o trabalho antes de autorizar outro.
- Validação offline no fonte completo, a partir de HelenaAndroid, com `node --test tools/helena-bridge/bridge.test.js docs/083_C/control.test.js`. Após o merge, rode `node docs/083_C/pos-merge.js` em ambiente de teste sem credenciais.

## Modos anteriores por server.js

As instruções a seguir valem apenas para o servidor avulso, com segredo temporário e fila em memória. O modo controlado usa control.js e mantém recibos entre reinícios.

### Simulação e servidor de inferência

Use Node 18 ou posterior. Copie a pasta helena-bridge para o HOME privado do Termux. Confira o código antes de executar. Não rode em armazenamento compartilhado. Se precisar instalar Node, use `pkg install nodejs-lts` com internet. Depois, o teste funciona offline.

```sh
cd ~/helena-bridge
node --test bridge.test.js
node server.js oficina
```

Troque oficina pelo identificador local do projeto (1 a 48 letras ASCII, números, hífen ou sublinhado). Mantenha o Termux rodando. O início mostra endereço, destino e caminho privado. Cada início cria porta, destino e token novos. Só a simulação funciona sem modelo.

## Conectar no Workspace

1. Em Integrações, adicione um servidor MCP com nome exclusivo do projeto e o endereço exato mostrado, como http://127.0.0.1:49152/mcp. Nunca use a porta do modelo como endereço MCP.
2. Em outra sessão do Termux, transfira somente o conteúdo do arquivo para o campo de token, sem prefixo Bearer. Se tiver Termux:API e o pacote termux-api, use `termux-clipboard-set < CAMINHO` substituindo CAMINHO pelo caminho impresso. Desative antes histórico e sincronização do teclado e da área de transferência. Após colar, use `printf ' ' | termux-clipboard-set` e limpe itens salvos. Se não conseguir impedir o histórico, use um visualizador privado sem registro e digite diretamente no campo seguro. Nunca imprima o segredo no terminal ou coloque em comando, URL, captura ou chat.
3. Teste a conexão e ative só no projeto correspondente. O app guarda o token cifrado. Não teste a conexão novamente durante um trabalho, pois isso cria outra sessão.
4. Crie uma etapa MCP simular. Em destino, selecione o valor anunciado. Com texto “café azul” espere palavras 2 e caracteres 9. Aprove o JSON exato. A resposta identifica a simulação.
5. Antes de encerrar, consulte ou cancele pendências, revogue a integração no app e use Ctrl+C no Termux. O arquivo é removido na saída normal. Se Android matar o processo, remova o arquivo residual indicado com `rm CAMINHO` e revogue o cadastro antigo antes de reconectar. Não reutilize portas antigas. Não configure encaminhamento, túnel ou escuta na LAN.

## Gerar texto real

É necessário um servidor de inferência de confiança já instalado no mesmo aparelho, escutando apenas em 127.0.0.1 e aceitando Chat Completions sem chave. Confira o processo e o modelo antes de enviar dados. Use um modelo local sem ferramentas, sem encaminhamento externo e sem registro de prompts. Uma assinatura web ou uma aba autenticada não fornece essa API. Exemplo para um serviço existente na porta 8080 com identificador local:

```sh
PORTA_IA=8080 MODELO=local node server.js oficina
```

Cadastre a nova instância. Exemplo de fluxo com D substituído pelo destino exibido:

- iniciar com `{"destino":"D","tarefa":"nota-17","texto":"Sugira um título para um conto sobre chuva"}` → executando ou fila.
- consultar com `{"destino":"D","tarefa":"nota-17"}` → por exemplo, situacao concluido, pronto true e resultado “Chuva no quintal”. Só prossiga após conferir pronto. Uma consulta pendente exige nova consulta aprovada.
- cancelar usa os mesmos argumentos de consultar. Em fila o trabalho é removido. Durante a execução a conexão é interrompida e o resultado fica incerto.

Não envie segredos. O app pode guardar entradas e resultados do fluxo. Se a resposta se perder, consulte o ID original na mesma sessão ou use recuperar (abaixo). Nunca crie outro envio sem conferir o executor. Consulte docs/frente_C/INTEGRACAO.md para os limites.

## Recuperação de respostas e retenção (pré-0.8.6 R3)

No modo Codex, a resposta concluída (e a tardia, após timeout/cancelamento já
iniciado) é persistida num arquivo privado `0600` ao lado do recibo da tarefa,
só com hash do conteúdo, instante e a própria resposta — o prompt não é
gravado. A ferramenta somente-leitura `recuperar` (`destino` + `tarefa`)
devolve essa resposta após reinício do serviço ou perda da sessão, sem
reexecutar; `consultar`/`iniciar` mantêm a semântica anterior. Resposta tardia
volta com `situacao: incerto` e `pronto: false`: é evidência, não conclusão.
Qualquer sessão pareada do mesmo projeto+perfil pode recuperar pelo ID da
tarefa; outro projeto/perfil não enxerga nada.

Retenção limitada: respostas expiram em 24 horas ou acima de 512 por
projeto+perfil, com exclusão por sobrescrita antes de deslinkar (em memória
flash isso é best-effort, não apagamento físico garantido). Recibos terminais
só são podados com mais de 30 dias **e** acima de 2000 por projeto+perfil;
recibo `incerto` ou retomável nunca é podado. Apagar um recibo reabre aquele
ID, então a garantia de não duplicar vale dentro dessa janela.
