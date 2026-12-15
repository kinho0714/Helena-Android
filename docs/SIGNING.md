> Histórico da transição de assinatura. Para o procedimento atual, veja [Build e assinatura externa](../README_BUILD.md#assinatura-externa).

# Assinatura da laCreme

## Identidade definitiva

A 0.7.0 mantém o mesmo pacote e certificado da 0.6.9, com VersionCode 30. Escolha **Atualizar** na instalação do Android.

A 0.6.9 mantém o certificado oficial abaixo e o pacote `br.com.helena.mobile.preview`. O complemento 0.6.9 usa VersionCode 29. Abra o APK com a 0.6.9 oficial instalada e confirme **Atualizar**.

- APK oficial 0.6.8. Rótulo laCreme, pacote `br.com.helena.mobile.preview`, VersionCode `27`. Use **Atualizar** sobre a 0.6.7 oficial instalada. Mantenha os dados do aplicativo. A validação física de cookies e sessões está no plano de testes.
- APK oficial 0.6.7. Pacote `br.com.helena.mobile.preview`, VersionCode `26`.
- Certificado SHA-256 `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`. Alias `lacreme-release`.
- A 0.6.6 tem VersionCode 25 e certificado `467ab138cddbcdc5732e551e3651f87ce973ec5dcd238eedd6cabedf1cefa75e`. A chave correspondente não estava recuperável. O Android recusa atualizar o mesmo pacote quando o certificado muda. A laCreme principal 0.6.5 usa `br.com.helena.mobile` e pode continuar instalada. [Assinatura Android](https://developer.android.com/studio/publish/app-signing)

## Transição da 0.6.6

1. **Antes de desinstalar, guarde os Markdown originais.** Se só restarem cópias dentro da laCreme Teste 0.6.6, use a exportação local abaixo enquanto a versão antiga estiver instalada e valide o ZIP.
2. Anote apelidos e configurações de abas que deseje recriar. Exporte pela interface imagens e vídeos de trabalhos pendentes que ainda estejam em armazenamento privado. Arquivos publicados em Downloads/laCreme ficam no armazenamento compartilhado do Android.
3. A troca de assinatura exige desinstalar somente a laCreme Teste antiga. Serão removidos seus dados privados, incluindo cookies, sessões, chaves de API, e-mails salvos, histórico do chat, abas privadas, modelos baixados e trabalhos locais. É necessário entrar nas contas e baixar os modelos novamente.
4. Instale a 0.6.7. Em **Projetos → Backup e restauração → Importar backup**, confira a prévia e use Mesclar. Também é possível importar arquivos .md originais um a um. Depois, crie um backup portátil da instalação nova.

### Exportação opcional dos projetos antigos

Com Python 3 e ADB autorizados no dispositivo onde a 0.6.6 ainda está instalada, extraia o ZIP do fonte e execute a partir da pasta HelenaAndroid:

```sh
adb devices
python3 tools/export-066-projects.py projetos-0.6.6.zip
unzip -l projetos-0.6.6.zip
```

Se só tiver o A14, o Termux com Python e ADB pode ser usado depois de parear por depuração sem fio. No Android, abra **Opções do desenvolvedor → Depuração sem fio → Parear com código**. Com ADB, use `adb pair IP:PORTA_DE_PAREAMENTO` e, se necessário, `adb connect IP:PORTA_DA_TELA_PRINCIPAL`. Os números das portas podem ser diferentes. Verifique em `adb devices` que o aparelho está autorizado. O caminho `~/storage/downloads/projetos-0.6.6.zip` pode ser usado depois de conceder acesso ao armazenamento no Termux. Esse roteiro depende de teste no A14. [ADB oficial](https://developer.android.com/tools/adb)

O script lê apenas o índice de projetos e suas cópias Markdown, via run-as da versão 0.6.6 depurável. A saída contém o manifesto e um Markdown por projeto. Abra uma cópia do ZIP para conferir o conteúdo antes da desinstalação. Guarde-o em local privado. Se o ADB falhar, preserve a instalação antiga até recuperar os documentos.

## Próximas compilações

O keystore PKCS#12 fica sob custódia do responsável pelo projeto. Guarde duas cópias protegidas fora do Git, e a senha em um gerenciador separado. Nunca compartilhe a senha nem a chave em um repositório, em ZIP de código ou em release pública. Perder a chave implica outra quebra de continuidade da atualização.

Carregue LACREME_SIGNING_STORE, LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD a partir de um cofre ou do ambiente local. Para montar o APK oficial, execute `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug -PhelenaPreview=true`. O build oficial verifica o certificado configurado e desativa depuração. A variante sem chave, quando selecionada com a mesma propriedade, usa `br.com.helena.mobile.preview.dev`.

Antes de distribuir, compare pacote, VersionCode e certificado de qualquer build nova com o APK oficial anterior. Execute `apksigner verify --print-certs CAMINHO_DO_APK`. Um aumento de VersionCode com pacote e certificado iguais mantém a instalação para o próximo teste. Restaure um backup portátil em separado para validar a recuperação antes de qualquer desinstalação futura.

A laCreme 0.7.1 usa VersionCode 31 e preserva o pacote e o certificado do APK oficial 0.7.0. O relatório de entrega registra o SHA-256 do certificado e do APK. O checklist físico cobre a continuidade no Galaxy A14.
