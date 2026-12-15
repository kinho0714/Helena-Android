# Plano e resultados de teste da 0.6.7

## Bancada automatizada

- JUnit: 56 testes passaram, incluindo 51 da base e cinco casos de backup. Os novos casos cobrem round-trip com bytes Markdown intactos, rejeição de caminho fora do formato, limite de conteúdo expandido, arquivo ausente, preservação da aba existente na mesclagem e descarte de partes sensíveis de URLs.
- Migração 0.6.6: executada com ADB simulado. Conferidos manifesto, conteúdo Markdown byte a byte e recusa de sobrescrever uma saída existente. A recuperação via ADB ainda precisa ser exercitada em um A14 com a 0.6.6 instalada.
- APK: pacote br.com.helena.mobile.preview, VersionCode 26, assinatura válida, alinhamento de 16 KiB e depuração desativada. A biblioteca ARM64 tem os mesmos bytes da 0.6.6. O tema, a marca e o chat foram comparados byte a byte no fonte. SHA-256 do APK `4f423a1e05b26847a1505ce9a5918000c36445d52e2c5ec8e90b8bb27b69cee6`.
- Lint: zero erros e sete avisos. A assinatura permanente da 0.6.7 difere dos dois APKs anexados.
- Nenhum A14 conectado ao executor. O checklist abaixo é de validação física pendente. Nenhuma API paga, autenticação real ou geração externa foi acionada durante a bancada.

## Checklist físico no Galaxy A14

1. Com a 0.6.6 ainda instalada, guarde os Markdown originais ou valide a exportação legada descrita em [assinatura](SIGNING.md). Confira pelo menos um título e o texto. Guarde à parte arquivos de mídia e dados de acesso ou anotações que você quiser reutilizar.
2. Instale a 0.6.7 conforme a transição de assinatura. Confirme que o pacote da laCreme principal, se instalado, segue presente.
3. Abra **Projetos → Backup e restauração**. Importe o arquivo, confira a contagem, confirme e abra dois projetos representativos. Exporte um novo ZIP, importe novamente e verifique que os projetos e apelidos não duplicam. Teste um ZIP inválido e confira que os itens existentes continuam.
4. Crie duas abas internas com contas distintas em um provedor suportado. Saia de uma sessão e confira a outra. Refaça o cenário também com retorno do Gmail durante OTP, bloqueio da tela e volta pelos Recentes.
5. Baixe uma imagem e um APK ou MP4. Confira progresso, confirmação, arquivo final e retorno à aba. Teste toque repetido e, se precisar, falha de conexão e nova tentativa.
6. No modo avião explícito, consulte um modelo local, confira identificação e tempo, cancele outra consulta e teste uma resposta parcial. Com rede, teste Gemini/OpenRouter somente com chaves próprias e autorização de custos desativada.
7. Com as abas necessárias e permissão do provedor, execute Imagem → Vídeo. Confira origem, destino, retomada e exportação. O teste deve avaliar se a resposta planejada e o arquivo são os esperados.
8. Compare tema, ícone, chat, navegação e Projetos com a 0.6.6 do Claude. Passe para o próximo marco somente após aprovação da 0.6.7.
