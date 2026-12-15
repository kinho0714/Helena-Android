# Modelos locais e laboratório da laCreme 0.7.1

| Arquivo | Licença declarada | Arquitetura GGUF | Bytes |
|---|---|---|---:|
| LFM3-1.7B-Q4_K_M.gguf | LFM Open License 1.0 | lfm3 | 1.099.627.808 |
| MiniCPM5-2B-Q4_K_M.gguf | Apache-2.0 | llama | 1.561.318.368 |
| Qwen3.5-2B-Q4_K_M.gguf | Apache-2.0 | qwen35 | 1.280.835.840 |
| LFM3-1.7B-QAD-Q4_0.gguf | LFM Open License 1.0 | lfm3 | 1.049.615.680 |

- [LiquidAI](https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF)
- [OpenBMB](https://huggingface.co/openbmb/MiniCPM5-2B-GGUF)
- [Unsloth](https://huggingface.co/unsloth/Qwen3.5-2B-GGUF)

Foram baixados os quatro arquivos exatos e conferidos os SHA-256 contra os valores LFS dos respectivos repositórios. O catálogo fixa a revisão, o tamanho e o hash. Nenhum peso acompanha o APK. O downloader verifica espaço livre, tamanho e SHA-256 e grava o arquivo final após a verificação. Gemma 3 270M e Qwen3.5 0.8B permanecem reconhecíveis apenas como identidades antigas e arquivos legados. O app mantém esses arquivos até remoção confirmada.

Foi inspecionado o `tokenizer.chat_template` de cada GGUF. O MiniCPM e o Qwen usam separadores ChatML e uma resposta sem modo de raciocínio. A LFM usa prefixo de início próprio, ChatML e `<think></think>` no perfil medido. O fluxo principal da LFM mantém seu perfil anterior. Os templates usados no app são formatação controlada e não executam o Jinja do arquivo nem habilitam ferramentas. O texto do usuário não pode introduzir delimitadores de papel.

O llama.cpp b12088 em Linux x86–64 carregou, tokenizou e gerou uma resposta com os quatro GGUF, um por vez, em contexto de 2.048 tokens. Foi um teste de compatibilidade do arquivo e da arquitetura com a mesma revisão do motor. A biblioteca JNI Android foi recompilada para ARM64 com NDK r27d. Esse carregamento de bancada não estabelece compatibilidade de RAM, estabilidade, velocidade ou qualidade no Galaxy A14.

O laboratório instala apenas por escolha do usuário e roda 22 casos fixos em português, sem abas, APIs, memória privada ou efeitos sobre o grafo. Cada caso usa contexto 2.048, até 256 tokens gerados, até três threads, CPU e semente 1234. LFM e QAD usam temperatura 0,1, top-k 50 e penalidade de repetição 1,10. MiniCPM e Qwen usam temperatura 0,2, top-k 20 e penalidade 1,14 para o teste curto. A escolha desses parâmetros limita dispersão em JSON. Pontuação automática avalia o campo esperado e seu tipo, sem medir toda a qualidade conversacional.

O primeiro token e o tempo total são medidos pelo motor. A taxa conta os tokens posteriores ao primeiro. A memória é o máximo amostrado do RSS do processo do app, incluindo outras estruturas residentes. Uma amostra ausente aparece vazia. Cada caso carrega e libera o modelo. Falhas, saídas truncadas, interrupções e CPU insuficiente podem reduzir a quantidade de respostas verificadas. O relatório JSON inclui parâmetros, versão da bateria, dispositivo, resultados e saídas dos casos fixos.

A LFM Q4_K_M continua como modelo principal. Os três candidatos ficam no laboratório para comparação física.


## Execução da bateria em Linux x86–64

| Modelo | Casos corretos | Falhas do processo | Mediana por caso no host |
|---|---:|---:|---:|
| LFM3 Q4_K_M | 16/22 | 0 | 1935 ms |
| MiniCPM5-2B Q4_K_M | 16/22 | 0 | 2414 ms |
| Qwen3.5-2B Q4_K_M | 12/22 | 0 | 2050 ms |
| LFM3 QAD Q4_0 | 16/22 | 0 | 1916 ms |

Foram 88 respostas reais. A execução de bancada usou o mesmo conjunto de comandos e os mesmos parâmetros de contexto e amostragem, em um executável Linux separado do APK. O tempo inclui iniciar o processo, carregar o modelo e gerar a saída nesse computador. O laboratório Android mede seus próprios tempos, tokens e RSS. A decisão do modelo principal continua condicionada ao seu teste no A14.
