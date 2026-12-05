# Rastreio de Encomendas

App para Windows que acompanha suas encomendas.

- v0.1: Shopee (SPX Brasil). Cole o código, dê um apelido e veja o histórico completo.
- Atualiza ao abrir e a cada 1 hora.
- Fica perto do relógio: o X só esconde a janela; botão direito no ícone → Sair fecha de vez.
- Opções "Iniciar com o Windows" e "Iniciar minimizado" (config em %APPDATA%RastreioEncomendasnfig.json).
- Dados em %APPDATA%\RastreioEncomendas\pacotes.json.

Compilar:

    dotnet publish RastreioEncomendas/RastreioEncomendas.csproj -c Release -o RastreioEncomendas/bin/publish
