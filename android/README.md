# Rastreio de Encomendas — Android

Versão para celular do app **Rastreio de Encomendas** do Windows
(<https://github.com/MarcosSJC/rastreio-encomendas>), em Kotlin + Jetpack Compose.
Mesmas consultas, mesmas regras e a mesma paleta (roxo #6200EE e verde-água #03DAC5).

## O que já faz

- **Correios**: cole o código (ex.: AB123456789BR). A consulta é feita pelo PacoteVício, com a chave da sua conta
  (Conectar lojas → Transportadoras → Correios; grátis: 1.000 consultas/mês, cada código no máximo de hora em hora).
- **Shopee (SPX Brasil)**: cole o código (ex.: BR123456789012A) e veja o histórico completo.
- **Samsung**: cole o link "Acompanhe seu pedido" do e-mail da loja. Dá também para usar
  **Compartilhar → Rastrear encomenda** direto do app de e-mail.
- **Câmera**: escaneie o código de barras/QR da etiqueta (leitor do Google, sem pedir permissão de câmera).
- Lista com **Loja (selo), Apelido, Código, Status atual, Previsão de entrega, Última atualização,
  Data da compra e Tempo decorrido**; ordene por qualquer um deles (escolher de novo inverte) e filtre por
  situação (A caminho / Entregues) e por loja.
- Toque e segure numa compra: **Arquivar / Desarquivar** (só entregues ou "Faturado") e **Excluir** (pede confirmação).
  "Mostrar arquivados" mostra só as arquivadas.
- Depois de cada atualização, pergunta se quer **arquivar as compras entregues** que ainda estão na lista.
- **Atualiza ao abrir** e no intervalo de **"Atualizar a cada"** (15 min a 12 h; padrão 1 hora), mesmo com o app fechado.
- **Avisos**: cada novidade vira notificação e fica no **Histórico de avisos** (🔔, até 500). Compras com aviso
  não lido ficam destacadas em amarelo. Opção **"Somente entregas"**. Mais de 5 novidades viram um aviso só.
- **Telegram**: os avisos chegam também por um bot criado por você no @BotFather (mesmo passo a passo do PC).
- Tema claro/escuro (e, se quiser, as cores do papel de parede).
- **Mesma lista no PC e no celular**: Configurações → "☁ Mesma lista no PC e no celular". Entre com a mesma conta
  (usuário e senha) aqui e no app do Windows: compra adicionada, renomeada, arquivada ou excluída de um lado aparece do
  outro, com o rastreio mais recente; o "Atualizar a cada" também vale nos dois. Sincroniza a cada atualização, ao abrir o app (e a cada 2 min com ele na tela) e logo
  depois de cada mudança. Os logins das lojas continuam separados. Servidor: pasta `servidor` do app do Windows.

## Contas conectadas (botão Conectar lojas)

Os mesmos botões **Conectar** do PC: **Shopee, Amazon, Mercado Livre, Samsung, Ultrafarma, Rastreaê e a
portaria (CPRO)**. O site da loja abre dentro do app, você entra com e-mail e senha (a senha vai só para a loja)
e o login fica guardado no navegador interno. A partir daí cada atualização abre as páginas de pedidos escondidas
e traz as compras para a lista, como no PC (só as do último mês; as concluídas não são reabertas).

- Login pelo botão do Google não funciona dentro de apps (o Google bloqueia): use e-mail e senha.
- Login expirado: a loja volta para "Não conectado" e as compras dela mostram o aviso.
- Portaria: botão 📬 Portaria (mostra quantas aguardam retirada), com aviso quando chega e quando é retirada.
- Compra de uma loja excluída da lista não volta na próxima leitura.

## Como rodar

1. Abra esta pasta no Android Studio (versão recente) e espere o Gradle sincronizar.
2. Rode no celular ou emulador (▶).

Linha de comando: `./gradlew :app:assembleDebug` gera `app/build/outputs/apk/debug/app-debug.apk`.

## Testes e prévias

- `./gradlew :app:testDebugUnitTest` — testes das consultas (Correios, Shopee, Samsung) e das regras
  (entregue, arquivar, previsão, tempo decorrido).
- `./gradlew :app:testDebugUnitTest -Proborazzi` — desenha as telas com encomendas de exemplo em `app/build/previas/`.

## Onde está cada coisa

```
app/src/main/java/com/rastreio/app/
├── data/fontes/        Correios.kt, Shopee.kt, Samsung.kt, Telegram.kt (portados do C#)
├── data/conexoes/      contas das lojas: Navegador (WebView escondido), Amazon, MercadoLivre, ShopeeConta,
│                       SamsungConta, Ultrafarma, Rastreae, Cpro (portados do C#)
├── data/SincronizacaoLojas.kt  traz as compras das contas para a lista
├── data/               PacotesRepository (Adicionar, ConsultarAsync, AtualizarTudoAsync), AvisosRepository, Configuracoes
├── data/local/         banco Room: pacotes, eventos, avisos
├── modelo/             Lojas (selos) e Situacao (Entregue, PodeArquivar, Cancelado)
├── work/               atualização em segundo plano e notificações
└── ui/                 telas: lista, adicionar, detalhe, avisos, configurações, conexões, portaria
```
