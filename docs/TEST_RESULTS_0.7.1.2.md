# Verificação da laCreme 0.7.1.2

| Verificação | Resultado |
|---|---|
| Testes JVM no Gradle | 124 aprovados. 113 regressões da base e 11 testes novos. Zero falhas e zero ignorados. |
| Android Lint | 0 erros e 9 avisos. |
| Simulação de downloads | PNG, ZIP, APK e MP4 passaram com validação de bytes, toque repetido e nova tentativa. Simulação JavaScript em ambiente host. |
| APK | VersionName 0.7.1.2, VersionCode 33, pacote br.com.helena.mobile.preview, rótulo laCreme, app de distribuição sem modo depurável. |
| Assinatura | APK Signature Scheme v2 verificado, mesmo certificado da 0.7.1.1 e alinhamento para 16 KiB. |
| Runtime | Biblioteca local ARM64 idêntica à da 0.7.1.1. Pesos são downloads opcionais. |
| Login e dados | Navegação de autenticação, registro de perfis, backup e ProjectStore comparados com a base. Regressões JVM aprovadas. A instalação física e as sessões ativas precisam do A14. |

**Certificado SHA-256**  
e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb

**APK SHA-256**  
6aa39496b3af90678e4e7879bc23000c33a97f4375d93f288b5082e9cfb0d56a

## Reavaliação do relatório físico anterior

O relatório do Galaxy A14 SM-A146M já gravado mediu MiniCPM5 com 22 casos, quatro timeouts, média de 0,435 token/s nas respostas, 23,1 s para o primeiro token, RSS máximo amostrado de 1.452 MiB e tempo total de 1.275,354 s. O replay JVM usou as saídas registradas, com **16/22 acertos semânticos**, **17/22 respostas em JSON válido** e **13/22 resultados operacionais**.

| Caso | Interpretação | JSON | Prontidão operacional |
|---|---|---|---|
| 9, aguarde | Correta | Válido | A ação declarada pelo esquema é aguardar. |
| 13, Planejamento | Correta | Ausente | O campo titulo deve ser enviado no objeto. |
| 15, Etapa 2: revisão | Correta | Válido | O contrato do caso só aceita revisão. |

Nenhuma inferência foi refeita no A14 durante o replay e nenhum modelo foi substituído.

## Pendências de integração

O roteiro físico cobre atualização sem desinstalação, login em duas contas, OTP, perda de processo, alternância e bloqueio, pausa/retomada sob carga real, importação offline e seleção de motor, aprovação e backup. As chamadas Gemini e OpenRouter precisam de uma configuração autorizada. As abas Web exigem atuação manual. O APK foi verificado estaticamente e a assinatura atende a atualização sobre a 0.7.1.1 conferida. WebViews e links temporários continuam sujeitos ao ciclo de vida e à disponibilidade da sessão.
