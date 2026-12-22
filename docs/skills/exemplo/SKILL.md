---
id: custom.relatorio_semanal
nome: Relatório semanal do projeto
descricao: Prepara um relatório curto da semana com o que está registrado no espaço ativo.
versao: 1.0.0
capacidades: projeto.ler, memoria.ler, tarefas.ler
saida: markdown
executor: aparelho
entradas:
  - periodo (opcional): Semana ou intervalo a destacar, por exemplo 15 a 19 de dezembro
  - publico (opcional): Para quem é o relatório
---

# Relatório semanal

Organize a resposta em três partes:

1. **Onde estamos** · use o resumo e a próxima ação registrados.
2. **Feito e em andamento** · liste as tarefas do espaço com o estado de cada uma.
3. **Registros aprovados** · cite cada registro com a fonte.

Escreva frases curtas. Quando algo não estiver registrado, diga que falta em vez de supor.
