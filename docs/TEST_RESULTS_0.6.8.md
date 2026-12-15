# Relatório de testes da laCreme 0.6.8

## Compilação e assinatura

| Propriedade | Resultado |
|---|---|
| ApplicationId | `br.com.helena.mobile.preview` |
| VersionName e VersionCode | `0.6.8` e `27` |
| Rótulo no Android | **laCreme** |
| Certificado SHA-256 | `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` |
| APK SHA-256 | `52984704b5255f33f9c7c5548067372d8feace00875e81b18afb5e4d09a2e19d` |
| Verificação | APK Signature Scheme v2, alinhamento 16 KiB e depuração desativada |
| Motor local ARM64 | Biblioteca idêntica à do APK oficial 0.6.7 |

A 0.6.7 oficial verificada tem VersionCode 26, o mesmo pacote e o mesmo certificado. Esses dados satisfazem os requisitos do Android para uma atualização no lugar. O ZIP de fonte exclui o PKCS#12 e a senha. [Requisitos de atualização do Android](https://developer.android.com/google/play/app-updates)

## Testes automatizados

- Código-fonte da 0.6.7 recompilado. 56 testes passaram.
- Código-fonte da 0.6.8 recompilado e APK assinado. 69 testes passaram, incluindo 13 testes novos de AI Office.
- Lint da 0.6.8. 0 erros e 6 avisos.
- Checagem de alterações no código e pacote. Recursos de tema e marca sem alteração. Novo acesso ao escritório no menu da Helena.
- A simulação JavaScript de downloads confirmou envio inicial, bloqueio de duplicatas, bytes e nova tentativa para PNG, ZIP, APK e MP4. O teste usa eventos simulados. O resultado em WebView real depende do aparelho.
- A bateria de backup abre ZIP reais, compara bytes dos Markdown, valida versões 1 e 2, simula restauração de vínculos e cobre duplicação e descarte de permissões portáteis.

| Suíte da 0.6.8 | Casos aprovados |
|---|---:|
| BrowserNavigationTest | 8 |
| ImageVideoJobTest | 10 |
| IntelligenceTest | 12 |
| LocalModelsTest | 5 |
| OfficeTest | 13 |
| P0StabilityTest | 7 |
| PortableBackupTest | 5 |
| QuotaReadingTest | 3 |
| SavedWebEmailTest | 3 |
| TabDownloadsTest | 3 |

## Emulador Android 15

O executor não dispõe de aceleração KVM. O emulador Android 15 em software não concluiu a inicialização a tempo do teste de instalação.

## Pendente no Galaxy A14

O aparelho físico não esteve conectado. Confirme instalação sobre a 0.6.7 instalada, projetos e arquivos existentes, sessões reais, OTP pelo Gmail, isolamento entre contas, backup pelo seletor do Android, fluidez, uso de memória, downloads autenticados e Imagem → Vídeo. Nenhuma conta de provedor, API paga ou geração externa foi acionada nos testes.
