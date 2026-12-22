# laCreme 0.8.6 • atualização reversível no Termux

O APK atualiza o Android. A pasta do serviço no Termux é independente. A ponte R3 e a antiga devolvem 0.8.5 em `versao`. Para distinguir, confira o SHA-256 do ZIP e a ferramenta de leitura `recuperar`.

## Antes da troca

1. Espere os trabalhos terminarem. Guarde os resultados e os IDs. A parada encerra as sessões MCP em memória. Não repita pedidos incertos. Não desinstale o app, não limpe dados nem apague ~/.helena-083 ou ~/.codex.
2. Baixe helena-bridge.zip desta entrega em Downloads ou exporte a ponte do novo APK. Se o Android renomeou o arquivo, ajuste o caminho abaixo. Use o Termux com Node 24, unzip e acesso a Downloads (termux-setup-storage se necessário).
3. Em cada perfil ativo, troque default pelo ID real e pare o serviço. Para modo legado, use `node ~/helena-bridge/control.js stop ID_PROJETO ID_PERFIL`. Só continue após confirmar stopped para todos.

```sh
node ~/helena-bridge/control.js perfil stop default
```

## Instalação sobre a pasta existente

Cole o bloco inteiro. Ele recusa sobrescrever uma cópia de segurança anterior e não toca nas credenciais.

```sh
(
set -eu
umask 077
cd "$HOME"
z="$HOME/storage/downloads/helena-bridge.zip"
echo "40332cb8b0e0c20e5e5db0c170cf7d2ec904229e54f54c546019070daed6d79b  $z" | sha256sum -c -
node -e "require('node:sqlite')"
test -f helena-bridge/control.js
test ! -e helena-bridge.pre086
stage=$(mktemp -d "$HOME/ponte086.XXXXXX")
unzip -q "$z" -d "$stage"
node "$stage/helena-bridge/control.js" versao
node -e 'const j=require(process.argv[1])("teste",null,90000,600000,{store:{profile:"teste"}}); if(!j.tools.some(t=>t.name==="recuperar"&&t.annotations.readOnlyHint))process.exit(1)' "$stage/helena-bridge/jobs.js"
mv helena-bridge helena-bridge.pre086
mv "$stage/helena-bridge" helena-bridge || { mv helena-bridge.pre086 helena-bridge; exit 1; }
rmdir "$stage"
echo "Troca concluída"
)
```

Somente após “Troca concluída”, inicie e verifique cada perfil que estava ativo.

```sh
node ~/helena-bridge/control.js perfil start default
node ~/helena-bridge/control.js perfil status default
```

Espere ready. No app, reconecte o perfil existente, confirme projeto e destino e confira se o canal Codex oferece recuperar. Se o destino tiver mudado, confira a prévia novamente. Em modo legado, reinicie o par com start ID_PROJETO ID_PERFIL e confira o endereço atual. Não compartilhe chaves, códigos ou logs. Se faltar recibo, mantenha a tarefa em conferência.

## Voltar à ponte anterior

Espere os trabalhos e pare todos os serviços como acima. Confira que helena-bridge.pre086 existe. Volte apenas o código do serviço.

```sh
cd "$HOME" && test -f helena-bridge.pre086/control.js && test ! -e helena-bridge.guarda086 &&
mv helena-bridge helena-bridge.guarda086 &&
mv helena-bridge.pre086 helena-bridge &&
node ~/helena-bridge/control.js perfil start default
```

Reinicie os demais perfis usados. A versão antiga pode não oferecer recuperação. Não tente downgrade do APK nem apague dados para voltar a ponte.
