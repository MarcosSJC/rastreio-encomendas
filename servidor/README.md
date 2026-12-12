# Servidor da conta (Rastreio de Encomendas)

https://rastreio.avioes.workers.dev — Worker `rastreio` com o banco D1 `rastreio`, no Cloudflare. Não tem página: só
as rotas `/api/*` que os apps usam para a lista de compras ficar igual no PC e no celular.

- `src/worker.js`: login (o mesmo do Monitor de Preços) e a sincronização. `schema.sql`: o banco.
- Contas: usuário e senha; criadas só pelos apps (`CADASTRO`, igual em `wrangler.jsonc`, `Sincronia.cs` e `Sincronia.kt`).
  Cada conta vê só a sua lista. Senha guardada embaralhada (PBKDF2 + a `CHAVE` secreta).
- Cada compra (chave = `transportadora|código`, ou a chave da loja quando o código muda) tem dois blocos, cada um com a
  sua hora, e em cada um vale o mais recente: o que a pessoa muda (nome, arquivada, excluída) e a última leitura que deu
  certo (rastreio). Excluídas ficam marcadas para não voltarem de um aparelho desatualizado. Os logins das lojas não vão.
- Publicar: `npx wrangler deploy`. Mudou o banco: `npx wrangler d1 execute rastreio --remote --file schema.sql`.
- Testar no PC: crie `.dev.vars` com `CHAVE=` (qualquer texto), rode o schema com `--local`,
  `npx wrangler dev --port 8798` e `node teste.mjs`. Os apps testam contra ele com `RASTREIO_SERVIDOR=http://127.0.0.1:8798` (PC).
