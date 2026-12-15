# Testes da laCreme 0.6.9

| Validação | Resultado |
|---|---|
| Suite da 0.6.8 recompilada | 69 testes aprovados |
| Suite da 0.6.9 | 83 testes aprovados, incluindo 14 novos |
| Lint Android | 0 erros e 6 avisos |
| APK | br.com.helena.mobile.preview, VersionCode 28, versão 0.6.9, nome laCreme |
| Certificado SHA-256 | `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` |
| SHA-256 do APK | `e4667192357169054f7892a464cf26723b1a6238c537550e03456cfa626dda2b` |
| Integridade do APK | Assinatura verificada e alinhamento de ZIP a 16 KiB |
| Atualização | Pacote e certificado iguais aos da 0.6.8 oficial, que tem VersionCode 27 |
| Regressão estática | Recursos de visual, perfis, fluxo de mídia, backup, projetos e downloads comparados com o fonte da 0.6.8 |
| Motor local | Biblioteca ARM64 comparada byte a byte com a 0.6.8 |

## Exercitado na bancada

- A fila escreveu e releu tarefas em arquivos reais, incluindo o ID de envio, projeto, permissões de rota, etapas e resultados. O teste de reinício reabriu esses arquivos e conferiu que tentativas incertas exigem intervenção.
- Os testes de arquivos usaram o verificador de formato, tamanho e digest para a transferência de uma etapa à outra e rejeitaram um arquivo alterado.
- Os testes de seleção usaram funcionários e observações simulados, com critérios de permissão, capacidade, especialidade, disponibilidade, custo, limite e duração. A bateria também cobre dependências inválidas e mudança de modelo após seleção.
- Os testes de HTTP 429, timeout, rede e resposta inválida usaram falhas simuladas da camada de integração. Na simulação, HTTP 429 aguarda o prazo e os demais erros ambíguos não provocam novo envio.
- O script JavaScript de regressão de download simulou PNG, ZIP, APK e MP4. Confirmou início, bloqueio de duplicatas, bytes e nova tentativa.

| Suíte | Testes |
|---|---:|
| BrowserNavigationTest | 8 |
| DelegationTest | 14 |
| ImageVideoJobTest | 10 |
| IntelligenceTest | 12 |
| LocalModelsTest | 5 |
| OfficeTest | 13 |
| P0StabilityTest | 7 |
| PortableBackupTest | 5 |
| QuotaReadingTest | 3 |
| SavedWebEmailTest | 3 |
| TabDownloadsTest | 3 |

## Validação física pendente

Nenhum aparelho apareceu no ADB e o ambiente não oferece KVM. A verificação de atualização comparou os APKs oficiais, sem instalação no A14. Confirme no roteiro físico a preservação das sessões e funcionários, isolamento, retorno do Gmail, desempenho, fluxo de mídia, downloads autenticados, delegação de texto com uma conta autorizada e entrega pelo chat. A bancada usou respostas simuladas, sem contas reais ou chamadas pagas.

A equipe Web trabalha com intervenção. A imagem chega à etapa de vídeo com o arquivo identificado e conferido. O envio manual na plataforma depende do usuário. Recuperação da fila após encerrar o app conserva a última evidência, e a continuação exige retomar pelo painel.
