# Rastreio de Encomendas

App para Windows que acompanha suas encomendas.

- Shopee (SPX Brasil): cole o código, dê um apelido e veja o histórico completo. Ou use "Conectar Shopee": depois do login no site oficial (navegador interno), as compras do último mês com código de rastreio entram sozinhas, com o produto, a data da compra e o histórico do pedido.
- Amazon: botão "Conectar Amazon" abre o site oficial; depois do login, os pedidos do último mês entram na lista com o histórico de "Rastrear pacote" (cancelados ficam como finalizados).
- Ultrafarma: botão "Conectar Ultrafarma" abre o site oficial; depois do login, os pedidos do último mês entram na lista com as etapas do pedido (aprovado, separação, faturado, transporte, entregue). O rastreio da transportadora abre pelo botão direito.
- Samsung: botão "Conectar Samsung" (Conexões → Marketplaces) entra na conta da loja; os pedidos do último mês entram na lista com o rastreio da Samsung. Colar o link "Acompanhe seu pedido" do e-mail continua funcionando.
- Correios: cole o código de rastreio (ex.: AB123456789BR) na caixa de cima; a consulta é feita pelo Melhor Rastreio, sem login.
- Samsung: cole o link "Acompanhe seu pedido" do e-mail da loja Samsung no campo do código.
- Rastreaê (Mandaê): botão "Conectar Rastreaê" abre o site oficial num navegador interno; depois do login, as encomendas da conta (em trânsito e finalizadas) entram na lista com o histórico. O app lê só o que a própria página carrega.
- Mercado Livre: botão "Conectar Mercado Livre" abre o site oficial num navegador interno (WebView2); depois do login, as compras em andamento entram sozinhas na lista. A senha vai só para o Mercado Livre.
- Portaria do condomínio (CPRO): botão no topo "Conectar portaria (CPRO)"; depois do login no site oficial, vira "📬 Portaria" e alterna a tela para o relatório de encomendas da portaria (as para retirar primeiro). Chega um aviso perto do relógio quando há encomenda nova e quando ela é retirada.
- Colunas: Loja (com o logo), Apelido, Código, Status atual, Previsão de entrega, Última atualização, Data da compra e Tempo decorrido (até a entrega).
- Clique no título de uma coluna para ordenar (clique de novo para inverter); com o botão direito, filtre por um valor dela (dá para combinar filtros). Arraste o título para trocar a ordem; duplo clique na divisória ajusta a largura ao texto. Larguras e ordem ficam salvas.
- Botão direito numa compra: Arquivar / Desarquivar e Excluir (a tecla Delete também exclui; sempre pede confirmação). "Mostrar arquivados" mostra só as arquivadas.
- A cada atualização, o app pergunta se quer arquivar as compras entregues que ainda estão na lista (com a janela escondida, avisa perto do relógio e pergunta ao abrir).
- Atualiza ao abrir e no intervalo escolhido em "Atualizar a cada" (15 min a 12 h; padrão 1 hora).
- Fica perto do relógio: o X só esconde a janela; botão direito no ícone → Sair fecha de vez.
- Opções "Iniciar com o Windows" e "Iniciar minimizado" (config em %APPDATA%\RastreioEncomendas\config.json).
- Mesma lista no PC e no celular: botão "☁ Conta" no rodapé. Entre com a mesma conta (usuário e senha) aqui e no app do Android: compra adicionada, renomeada, arquivada ou excluída de um lado aparece do outro, com o rastreio mais recente. O "Atualizar a cada" também vale nos dois. Sincroniza ao atualizar, a cada 2 minutos e logo depois de cada mudança. Os logins das lojas continuam separados. Servidor: pasta `servidor`.
- Dados em %APPDATA%\RastreioEncomendas\pacotes.json.

Os logos da Shopee e do Mercado Livre são os ícones oficiais dos sites delas e pertencem a essas empresas.

Compilar:

    dotnet publish RastreioEncomendas/RastreioEncomendas.csproj -c Release -o RastreioEncomendas/bin/publish
