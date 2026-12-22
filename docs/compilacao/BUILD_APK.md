# Operação de APK laCreme — compilação separada da assinatura

## Base e política

A variante histórica instalada é `br.com.helena.mobile.preview`, sem depuração. A variante Dev `br.com.helena.mobile.preview.dev` é distinta e jamais atualiza a instalação oficial. O build 0.8.7 Fase 1 usa versionName 0.8.7 / versionCode 60; a 0.8.6 instalada tem código 59. O código revisado é a31ac5e9006fc54993c1d625cb5ecc01cc0f1fa9, derivado de 4cb8e40e39602d2dda021f9bc73728d2aa7bc1e7; PR #2 em rascunho. Não mergear, não publicar release e não iniciar Fase 2.

A flag experimental permanece desligada em produção. A configuração Gradle original com as quatro variáveis de assinatura mantém a verificação do certificado permanente. A propriedade **explícita** `-PhelenaUnsignedPreview=true` só funciona com `-PhelenaPreview=true`, recusa variáveis de assinatura e keystore de debug, mantém identidade oficial, JNI, assets e desativa depuração. Não é o APK Dev rebatizado.

## Compilação sem segredos

Use um checkout limpo da branch build/apk-087-fase1, nunca o diretório com a chave do usuário. JDK 21, SDK plataforma 35, Build Tools 35.0.0, Gradle Wrapper 8.10.2, Node 22 (CI fixado em 22.24.0), Python 3 e Git. O workflow `.github/workflows/apk-unsigned.yml` dispara em push **somente** na branch desta entrega; inclui workflow_dispatch para uso futuro quando estiver disponível na branch padrão após revisão. Não é necessário expor credenciais, nem fazer merge para este build. O workflow atual transfere somente relatórios; o APK gerado no runner é efêmero e não fica disponível para download. Qualquer disponibilização temporária do APK sem assinatura em artefato de Actions depende de autorização explícita de Kinho para esse destino. Nunca disponibilizar a chave ou APK assinado dessa forma. A branch de compilação é separada da main e da candidata PR #2. Actions pinadas nos SHAs observados no CI já aprovado.

```sh
git status --short
git rev-parse HEAD
bash tools/build-unsigned-preview.sh a31ac5e9006fc54993c1d625cb5ecc01cc0f1fa9 0.8.7 60
```

A rotina audita a árvore pública e executa testes da admissão de assinatura com ZIP sintético e ferramentas simuladas (sem chave real); valida parentesco do SHA e alterações restritas à infraestrutura; roda JVM com flag padrão desligada e lint, JVM com padrão forçado ligado apenas no checkout temporário e restaura a fonte, Node, estresse e fixtures MCP/mídia/downloads. Só então assembleDebug sem assinatura, zipalign, verificação de pacote/versão/depuração, ausência de assinatura, CRC, JNI ARM64 e assets. Saída em `out/lacreme-unsigned`. O diretório contém evidências e checksum. A rotina exige checkout novo/limpo para cada execução, sem resultados antigos. Não garante compilação bit a bit em runner hospedado mutável; registra ambiente, commits, relatórios e hashes reais.

Para versão futura: fixar SHA da revisão, verificar versão instalada e aumentar versionCode; verificar ferramentas e dependências, atualizar valores do workflow manual ou o gatilho de branch específica após revisão. Não flexibilizar lista de alterações permitidas nem publicar o APK em Git. Se o código ou flag mudaram, revisar testes e a regra de restauração antes de compilar. Referência de aceitação: `docs/087/ROTEIRO_A14_087.md`.

## Assinatura privada no Termux do A14

O arquivo **SEM_ASSINATURA_NAO_INSTALAVEL.apk não pode ser instalado**. Baixe o APK e script de assinatura, confira o SHA-256 do APK por um canal independente (relatório/CI). Não coloque senha em comandos ou arquivos compartilhados. Não envie chave ou senha por chat, Git, workflow ou log. A coordenação já conferiu o PKCS12; seu alias é `lacreme-release`. Certificado SHA-256 esperado (não é o hash do APK):

`e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb`

No Termux, confira primeiro as ferramentas, sem alterar a ponte ou o serviço. Os pacotes oficiais Termux incluem apksigner (usa JDK) e aapt (inclui zipalign); disponibilidade e versão **no aparelho** precisam ser verificadas. Instale somente o que falta a partir dos repositórios oficiais Termux; não use APKs de ferramentas ou scripts desconhecidos.

```sh
for t in apksigner aapt zipalign unzip sha256sum; do command -v "$t" || true; done
# Se faltarem, e só depois de conferir a fonte de pacotes:
pkg install apksigner aapt unzip
```

Use o arquivo de chave já localizado **em HOME privado**. Se estiver em armazenamento compartilhado, copie a partir de sua origem conhecida para uma pasta privada com `umask 077` e `chmod 600` (não mova/apague o backup original). Não coloque a senha em arquivo, argumentos, variáveis de shell ou histórico. O apksigner pede a senha interativamente; se for necessário senha própria da chave, responda ao segundo prompt. O script não acessa ponte, perfis, banco, app instalado ou backup.

Escolha os caminhos reais do APK e do script que baixou. Substitua SHA256_DO_APK por hash de 64 hex do relatório da entrega, **não** pelo certificado. O script valida antes de assinar e para em toda divergência:

```sh
bash /caminho/sign-preview-private.sh \
  /caminho/laCreme_0.8.7_60_SEM_ASSINATURA_NAO_INSTALAVEL.apk \
  SHA256_DO_APK \
  "$HOME/caminho-privado/laCreme_Keystore_Privado.p12" \
  0.8.7 60
```

A assinatura final grava em `$HOME/lacreme-apk-private/laCreme_0.8.7_60_ASSINADO.apk`, verifica assinatura v2 e um único certificado esperado, pacote, código, nome, não depurável, ABI, CRC, igualdade dos assets/JNI antes e depois da assinatura e alinhamento de 4 bytes. CI verifica alinhamento ZIP de 16 KiB para libs não comprimidas antes da assinatura (isso não certifica compatibilidade ELF com páginas 16 KiB). Nenhuma edição do APK após assinar. Se houver divergência ou ferramenta incompatível, não instale nem desinstale. Repita em host privado confiável e não substitua a chave.

Com o APK assinado, registre SHA-256 do arquivo e resultado de `apksigner verify --verbose --print-certs`, sem dados secretos. Faça exportação de backup no 0.8.6, instale por cima, confirme atualização e execute o roteiro físico. Só disponibilize o APK já verificado no dispositivo para a instalação pelo usuário. Não copie a chave para a pasta de downloads. Nenhuma validação física ou uso de contas reais é feita na CI.

Referências técnicas: https://developer.android.com/tools/apksigner ; https://developer.android.com/tools/zipalign ; https://github.com/termux/termux-packages/blob/master/packages/apksigner/build.sh ; https://github.com/termux/termux-packages/blob/master/packages/aapt/build.sh .
