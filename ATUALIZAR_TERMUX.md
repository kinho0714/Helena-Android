# Ponte 0.8.5 no Termux

O APK atualiza a laCreme. A cópia no Termux é independente. Não desinstale o app, não limpe dados e não remova ~/.helena-083, os logins, os perfis ou os recibos.

1. Espere os trabalhos terminarem e recupere os resultados. Uma parada perde sessões em memória. Se um envio ficar incerto, confira antes de repetir.
2. Em Integrações → Codex → Avançado → Exportar ponte, salve helena-bridge.zip. A confirmação indica a versão exportada, não a instalada. Ajuste o caminho se o Android acrescentou um número ou se escolheu outra pasta.
3. Exemplo para o perfil default. Substitua pelo ID do seu perfil, não pelo apelido. Pare **todos** os perfis ativos antes de substituir o programa. Para um par legado, use node ~/helena-bridge/control.js stop ID_PROJETO ID_PERFIL.

```sh
node ~/helena-bridge/control.js perfil stop default
```

Confirme a parada. Se ainda não deu acesso a Downloads, use termux-setup-storage. É preciso unzip e Node. Para atualizar uma instalação existente, rode uma vez:

```sh
cd ~ && unzip -tq ~/storage/downloads/helena-bridge.zip &&
cp -a helena-bridge "helena-bridge.bak-$(date +%Y%m%d-%H%M%S)" &&
unzip -o ~/storage/downloads/helena-bridge.zip -d ~ &&
node ~/helena-bridge/control.js versao
```

4. O comando versao deve informar 0.8.5 no disco. Inicie cada perfil já pareado e confira o processo.

```sh
node ~/helena-bridge/control.js perfil start default
node ~/helena-bridge/control.js perfil status default
```

Procure ready, versao 0.8.5 e nova instância. Sem versão na resposta, não presuma atualização. Para par legado use start e status com os dois IDs. Volte ao app e verifique o canal. Não é necessário parear de novo por projeto. Autorizar o acesso de um projeto e permitir envio direto são decisões separadas. O primeiro pedido requer aprovação manual. O consentimento para pular a prévia vale só até o processo da laCreme encerrar. Não exponha códigos de pareamento na gravação.

## Reversão

Pare todos os serviços, renomeie a pasta helena-bridge atual e restaure a cópia feita acima como ~/helena-bridge. Reinicie os perfis. Confira as versões de disco e do processo. Uma ponte sem atestação de executor restrito exige revisão manual.
