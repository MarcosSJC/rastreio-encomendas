-- Contas. Sem hash: "sal" guarda o resumo de uma senha provisória (redefinir-senha.cmd).
CREATE TABLE IF NOT EXISTS usuarios (id INTEGER PRIMARY KEY, usuario TEXT NOT NULL UNIQUE, hash TEXT, sal TEXT, criadoEm INTEGER NOT NULL);
-- Uma compra por conta e chave (transportadora|código). Dois blocos, cada um com a sua hora; em cada um vale o mais recente:
-- o que a pessoa muda (nome, arquivada, excluída: editadoEm) e o que a leitura da loja traz (rastreio: rastreadoEm).
-- "em": hora do servidor da última mudança, para mandar a cada aparelho só o que mudou.
CREATE TABLE IF NOT EXISTS compras (
  usuario INTEGER NOT NULL, chave TEXT NOT NULL,
  apelido TEXT NOT NULL DEFAULT '', arquivado INTEGER NOT NULL DEFAULT 0, apagado INTEGER NOT NULL DEFAULT 0, editadoEm INTEGER NOT NULL,
  rastreio TEXT, rastreadoEm INTEGER NOT NULL DEFAULT 0,
  em INTEGER NOT NULL,
  PRIMARY KEY (usuario, chave)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS compras_em ON compras (usuario, em);
CREATE TABLE IF NOT EXISTS tentativas (ip TEXT NOT NULL, quando INTEGER NOT NULL);
-- Configurações que valem nos dois aparelhos (por enquanto só "intervalo", em minutos). Vale a mudança mais recente.
CREATE TABLE IF NOT EXISTS ajustes (
  usuario INTEGER NOT NULL, nome TEXT NOT NULL, valor TEXT NOT NULL, editadoEm INTEGER NOT NULL, em INTEGER NOT NULL,
  PRIMARY KEY (usuario, nome)
) WITHOUT ROWID;
