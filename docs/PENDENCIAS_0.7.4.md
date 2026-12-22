# Pendências reais · laCreme 0.7.4

## Entrega

- **APK com a chave definitiva.** Não gerado: a keystore não estava no ambiente, e não deve estar. O APK entregue usa a chave de depuração, tem outro pacote (`.preview.dev`) e **não** atualiza a 0.7.3 instalada. Gere-o com o comando do `TEST_REPORT_0.7.4.md`.
- **Validação física no A14.** Nada da interface foi visto em aparelho. Veja `CHECKLIST_A14_0.7.4.md`.

## Funcionalidade

- **Envio automático às abas web.** Não implementado, de propósito: automatizar o envio e a leitura de contas web violaria os termos desses serviços. O fluxo é assistido (copiar e abrir a aba; colar a resposta). Para automação real, o funcionário precisa usar uma API autorizada.
- **Chamada de ferramenta pelo modelo.** O protocolo JSON foi implementado e testado na análise, mas não com respostas reais do Gemini. Se o modelo não seguir o formato, a resposta é tratada como texto comum, sem efeito.
- **LFM3.** Manter o modelo carregado entre pedidos e tornar configurável o prazo nativo de 90 s exigem mudar `local_inference.cpp`, recompilar com NDK e medir RAM no A14. O motor de ferramentas não depende da LFM3.
- **Relações.** As sugestões usam evidência estrutural (seção, citação, origem). Relações semânticas (tecnologia usada por um projeto, pessoa responsável), quando não estão escritas no texto, não são inventadas e ficam para uma análise com modelo, sempre como proposta.
- **Duplicatas.** São apontadas, não mescladas. A mescla com histórico ainda não existe.
- **Contradições.** Detectadas para tecnologia ("usar X"), data e valor. Outros tipos de conflito não são detectados.
- **Skills.** Só o registro e três Skills reservadas. Não há motor de execução, importação de Skills nem tela própria.

## Herdadas da 0.7.3 e ainda abertas

- Telas com a aparência anterior (navegador multiabas, Escritório, Segundo Cérebro, Laboratório, diálogo "Inteligência da Helena"). Nesta versão receberam só os ajustes funcionais descritos.
- Troca automática em Comparar e Sequência (fica desligada, de propósito).
- Fluxo imagem → vídeo depende das interfaces web dos serviços: validar no aparelho.
