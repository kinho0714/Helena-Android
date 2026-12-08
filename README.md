# laCreme 0.5.8

O laCreme combina o chat com a Helena e abas para os sites de ChatGPT, Claude, Gemini, Perplexity, Copilot, DeepSeek e outros serviços HTTPS.

## Instalação e login nas abas

1. Em **Abas → +**, escolha o provedor e dê um apelido à aba. ChatGPT e Claude abrem suas páginas de entrada dentro do laCreme.
2. Cada aba interna usa um perfil separado do Android System WebView. Se o provedor enviar um código, consulte-o e volte ao laCreme pelos **Apps recentes**.
3. Se o login exigir Google, Apple ou Microsoft, o app volta automaticamente ao site na mesma aba e mostra um aviso. Se o site falhar ao reabrir, toque em **Reabrir o site**. Use o método por e-mail do provedor quando ele estiver disponível para a conta.
4. No ChatGPT, a seta do navegador interno e o botão Voltar do Android pulam as etapas de autenticação guardadas no histórico da aba.

## Usar várias contas

Crie uma aba por conta. Use **Contas das abas** para encontrar a aba pelo apelido. As abas internas de versões anteriores mantêm seus identificadores e usam o próprio perfil quando o Android System WebView oferece suporte a perfis separados. Serviços que só funcionam no navegador do Android têm um botão explícito **Abrir site no navegador**.

Em **Contas das abas → ⋮ → E-mails salvos**, cadastre os endereços que você usa. Em **Nova aba**, escolha um e-mail salvo ou digite outro. Use **⋮ → Copiar e-mail da aba** para preencher manualmente o formulário do serviço. O endereço identifica a aba e o serviço realiza a autenticação. O laCreme guarda cada sessão interna por aba, inclusive se duas abas usarem o mesmo endereço.

Para uma conta ChatGPT cujo login depende do Google, **Contas das abas → ⋮ → Abrir ChatGPT no Chrome** abre a sessão do Chrome. Use o seletor de contas do ChatGPT se precisar trocar de conta no Chrome. Você pode manter uma conta no laCreme e outra no Chrome. O atalho usa o perfil do Chrome, separado das abas internas.

As conexões por API no Chat da Helena são configuradas separadamente.

## Imagem → Vídeo

1. Autentique duas abas internas do ChatGPT. Na aba **Helena**, toque em **Imagem → Vídeo** na tela inicial ou no menu **+** do campo de mensagem, selecione as abas e preencha os dois pedidos. Com o Gemini configurado em **Conexões**, também é possível pedir por texto. Por exemplo, peça uma foto de frango assado na primeira aba e um anúncio de 10 segundos a partir da foto na segunda.
2. O fluxo abre uma conversa nova em cada aba, envia o pedido da imagem, salva o resultado no aparelho e tenta anexá-lo à segunda conversa. O botão manual dispensa a API do Gemini. A geração usa os recursos e limites de cada conta no ChatGPT.
3. O Chat da Helena exibe **Assistir** e **Salvar vídeo** ao receber um vídeo. Se uma etapa demorar ou a interface não liberar o resultado, use **Retomar**. Se você já tiver a imagem em um arquivo, use **Escolher imagem** quando a primeira etapa estiver aguardando o resultado. A aba de vídeo precisa oferecer geração de vídeo para concluir o fluxo.

## Projetos e abas no chat

Em **Projetos → Importar .md**, abra o seletor do Android e escolha um Markdown UTF-8 de até 512 KB. A Helena guarda uma cópia privada no aparelho. Cada documento ganha uma conversa e um rascunho próprios. Use **Conversa geral** para voltar ao chat da versão anterior.

Ao enviar um pedido de IA com um projeto ativo, o aplicativo seleciona trechos do Markdown por relevância textual e envia esses trechos ao provedor escolhido junto com a mensagem. Importe somente conteúdo adequado para enviar ao provedor que você usa.

Digite **“Abra o Claude”** ou **“Vá para a aba Claude Trabalho”** para selecionar uma aba pelo chat. Esses comandos são locais e funcionam sem chave de API. Quando um serviço tem várias abas, use o nome da aba. Para serviços disponíveis apenas no navegador do Android, use **Abrir site no navegador**.

## Verificar logins nas abas

Em **Helena → Opções da Helena → Verificar logins nas abas**, ou pedindo no chat **“Veja se alguma aba tem uma conta logada”**, a Helena verifica as próprias abas. Ela usa os sinais visíveis da interface dos sites suportados para indicar sessão ativa, login necessário, estado indeterminado ou sessão no navegador externo. Páginas sem sinais inequívocos, com falhas de rede ou que excedem o tempo de verificação aparecem como indeterminadas. O comando roda no app e funciona sem chave de API. Ele não exporta credenciais nem lê dados do navegador externo.

As respostas da Helena exibem o Markdown com títulos, listas, negrito, itálico e código. O texto pode ser selecionado e copiado.

## Chat da Helena

1. Abra **Helena → Opções da Helena → Conexões** e escolha OpenAI, Claude ou Gemini. **Abrir página de chaves** leva à plataforma oficial do serviço. Adicione a chave na tela de configuração da Helena. É possível alterar o modelo se ele estiver indisponível para sua conta.
2. Envie uma mensagem. No modo **Automático**, mencione o provedor desejado ou use o último que respondeu. Se você nomear vários provedores, a Helena trabalha na ordem mencionada. Exemplo: “Peça ao Claude para redigir a proposta e ao Gemini para revisar”.
3. Use **Comparar IAs** para pedir respostas independentes e uma síntese. Cada etapa mostra o provedor que respondeu. As consultas e a síntese podem gerar cobranças no provedor.
4. Se o Android encerrar a Helena durante uma consulta, abra o chat e toque em **Retomar pedido**. A Helena mantém as etapas que já recebeu e salvou. Quando a rede cai antes de a resposta chegar, o provedor ainda pode ter processado a chamada.

As sessões de navegador e as assinaturas de chat são independentes do acesso à API. O app de uso pessoal recebe uma chave fornecida por você em tempo de execução, a protege com o Android Keystore e consulta o provedor diretamente. Crie e gerencie as credenciais na respectiva plataforma de API. Para distribuição em produção, use um backend próprio com as credenciais no servidor. O histórico e o rascunho do chat ficam nos dados privados do aplicativo. O chat recebe texto e devolve texto, como análise, planejamento, escrita e código.

## Compilação

Abra o projeto no Android Studio ou use JDK 17 ou 21, plataforma SDK 35 e Build Tools 35.0.0.

    ./gradlew :app:assembleDebug

No Windows, use `gradlew.bat :app:assembleDebug`. O APK gerado fica em `app/build/outputs/apk/debug/app-debug.apk`. Para atualizar uma instalação existente, o build precisa ser assinado com a mesma chave. O build de depuração aceita `-PhelenaDebugKeystore=/caminho/para/debug.keystore` para apontar para a chave de assinatura de depuração utilizada na primeira instalação.
