# Segurança do repositório

Use dados de teste sintéticos e trabalhe com credenciais locais. A configuração de assinatura definitiva fica em variáveis injetadas pelo mantenedor em ambiente privado. O CI público gera apenas a variante de desenvolvimento, com chave de depuração efêmera e permissões de leitura no repositório.

Antes de preparar um commit, execute `python3 tools/verify-public-tree.py --tracked` depois de preparar os arquivos no índice. Examine o diff preparado e rode uma ferramenta dedicada de detecção de segredos ao investigar o histórico antigo. A checagem incluída cobre tipos de arquivo, diretórios, padrões comuns de segredo e integridade dos binários essenciais; revisão manual continua necessária.

Reporte suspeitas diretamente ao mantenedor pelo canal privado combinado. Inclua os caminhos afetados, passos mínimos e impacto, mantendo credenciais e cópias de dados fora do relato público. Se algum segredo tiver sido versionado, o mantenedor deve revogá-lo e avaliar a exposição antes de publicar mudanças.
