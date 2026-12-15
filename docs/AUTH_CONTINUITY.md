# laCreme 0.7.1.1 — Volta do Gmail

A página de login tem um botão que pede ao Android para abrir o Gmail em uma janela adjacente. O app não lê o e-mail. A versão também corrige situações em que a seleção da aba era reaplicada e mantém a WebView da autenticação enquanto continua viva. Em segundo plano, libera outras abas sem sacrificar a que pede o código. Se o Android encerrar a página, avisa e oferece iniciar uma nova entrada na mesma aba. O histórico restaurável não inclui URLs de login ou códigos.

Os APKs 0.7.0 e 0.7.1 conferidos têm o mesmo pacote e certificado. A 0.7.1 não contém migração de IDs de perfis. O retorno das abas de fábrica indica que o app não encontrou o registro anterior. A verificação do código-fonte não identifica a causa da perda no aparelho. O hotfix não contém armazenamento de senhas nem restauração de cookies que já foram removidos.

## Verificação

- 113 testes JVM no Gradle, incluindo os dois novos de navegação e retenção. Zero falhas ou testes ignorados.
- Lint Android com zero erros e 7 avisos.
- A simulação de downloads passou com PNG, ZIP, APK e MP4.
- APK com pacote br.com.helena.mobile.preview, versão 0.7.1.1 e VersionCode 32. Assinatura v2 válida e alinhamento de 16 KiB. Biblioteca ARM64 preservada.
- SHA-256 do certificado: `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`
- SHA-256 do APK: `8ed069a08b402f3a0aa1a5d5fb322ee70f48377ea1408d0635ea7155f6191ebe`

## No Galaxy A14

1. Instale pelo botão Atualizar, sem desinstalar. Antes de pedir um código, verifique se as abas que existiam antes deste hotfix mantêm nome, conta e posição.
2. Na aba do ChatGPT, peça um código novo. Abra o Gmail, volte pelos Recentes à laCreme e use esse código. Confira se a tela original e a aba continuam selecionadas.
3. Na próxima tentativa, toque em **Gmail ao lado**, se disponível, e veja se o ChatGPT permanece visível.
4. Com duas abas de IA, confira se alternar entre elas e depois voltar do Gmail não leva a outra conta.
5. Em nova tentativa, se o Android encerrar a página, confira o aviso e a opção Iniciar novo login. O código anterior fica vinculado à tentativa anterior.
6. Se houver um backup da laCreme, importe-o em Projetos para recuperar a estrutura que ele contém. Esse backup não repõe sessões removidas.

A instalação e o OTP com uma conta real aguardam o aparelho físico.
