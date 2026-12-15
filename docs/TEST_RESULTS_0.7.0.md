# Resultados da laCreme 0.7.0

| Validação | Resultado |
|---|---|
| Fonte do complemento 0.6.9 | 88 testes aprovados |
| Fonte da 0.7.0 | 100 testes aprovados, 12 novos |
| Lint Android | 0 erros e 7 avisos |
| APK anterior → 0.7.0 | VersionCode 29 → 30, pacote br.com.helena.mobile.preview |
| Certificado SHA-256 | `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` |
| SHA-256 do APK 0.7.0 | `5aeec33de0ed55e03043e76249528ed2d1db288d7ea303176e2f1454afb526af` |
| Integridade do APK | Assinatura válida, alinhamento 16 KiB e pacote oficial sem depuração |
| Motor local | Biblioteca ARM64 idêntica à do complemento 0.6.9 |

## O que foi executado

- A suíte da base foi recompilada e executada. Verifica o orquestrador, tentativas incertas, permissões, modelos Gemini e uso observado, entre os demais casos existentes. Navegador, contas, cofre, código de downloads, orquestrador, fila e tema foram comparados byte a byte no fonte.
- Os testes novos gravaram e reabriram o journal local. Exercitaram criação, edição, relação, exclusão, pesquisa sem acento, importação UTF-8, títulos ATX e Setext, originais, duplicatas, migração repetida, round-trip, restauração idempotente, conflitos e corrupção de ZIP.
- O teste de subgrafo preparou 1.000 nós, aplicou filtro e paginou os vizinhos, com no máximo 13 nós na seleção. Foi um teste da seleção dos dados em bancada. A fluidez da interface, os gestos e o consumo de memória ainda dependem do A14.
- Downloads PNG, ZIP, APK e MP4 foram exercitados no simulador JavaScript do app. Os cenários de provedor e erros de rede usam respostas simuladas.

## Validação física pendente

Nenhum A14 apareceu no ADB. Package ID, assinatura e VersionCode foram conferidos nos dois APKs. A atualização instalada sobre a versão anterior, o isolamento de sessões, o tempo de resposta do grafo, a digitação e a importação pelo seletor do Android seguem no checklist.

Nenhuma conta real ou chamada paga foi usada na bancada.
