# Resultados da laCreme 0.7.1

| Verificação | Resultado |
|---|---|
| Base 0.7.0 | 100 aprovados nesta sessão |
| JVM Android/Gradle na 0.7.1 | 111 testes aprovados, incluindo 11 novos, sem falhas ou pulos |
| Lint Android | 0 erros e 6 avisos |
| Compatibilidade de APK | br.com.helena.mobile.preview, VersionCode 30 → 31, mesmo certificado, APK oficial sem depuração |
| SHA-256 do certificado | `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` |
| SHA-256 do APK 0.7.1 | `a6e79eafb27efdb0e6207119825c949c606013af475644ede205e5ec0e21ff0d` |
| APK | Assinatura v2 válida, alinhamento 16 KiB e biblioteca JNI ARM64, sem pesos embutidos |

## Executados em bancada

- A suíte Gradle cobre também a fila e o orquestrador, funcionários, backups e isolamento lógico. Navegador, sessões, filas, roteamento persistente, Office, cofre, API, downloads e ProjectStore foram comparados byte a byte no fonte.
- Os 11 testes novos cobrem rejeição de evidência ausente e instruções em bloco de código, partes UTF-8, conflito de revisão, vínculos, pedidos em português, exclusão reversível, restauração, leitura do v1, JSON e pontuação do laboratório. Exercitam o journal e o ZIP com arquivos temporários reais.
- Quatro GGUF tiveram tamanho e SHA-256 conferidos. Os quatro carregaram e geraram resposta no llama.cpp b12088 em Linux x86–64. A compilação da biblioteca Android ARM64 foi executada separadamente. A bateria isolada também gerou 88 respostas reais no host, 22 por arquivo. O relatório dos modelos separa esses resultados das medições esperadas no Android.
- Download de PNG, ZIP, APK e MP4 exercitado em simulação do JavaScript do app. Sem sessões reais, contas externas, geração de mídia ou chamadas pagas.

## Pendentes no Galaxy A14

O ADB não encontrou aparelho. Ficam no checklist a atualização instalada sobre a 0.7.0, as sessões, o OTP, os gestos do grafo, a fluidez, a importação via seletor, o restore e a execução dos 22 casos para cada modelo com medição no telefone.
