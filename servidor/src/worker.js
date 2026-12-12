// Rastreio de Encomendas: contas (usuário e senha) e a lista de compras de cada uma, compartilhada entre o PC e o celular.
// Quem lê as lojas e as transportadoras são os apps; aqui fica só o que cada um sabe, para o outro receber.

const JANELA = 15 * 60e3, MAX_IP = 5, MAX_CONTA = 10, MAX_NOVAS = 3, MAX_USUARIOS = 20, VOLTAS = 20000, DIA = 864e5;
const MAX_COMPRAS = 3000, MAX_RASTREIO = 100e3;
class Falha extends Error { constructor(status, msg) { super(msg); this.status = status; } }
const json = (dados, status = 200, extra = {}) =>
  new Response(JSON.stringify(dados), { status, headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...extra } });

// ---------- login ----------
const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
async function hmac(env, texto) {
  const k = await crypto.subtle.importKey('raw', new TextEncoder().encode(env.CHAVE), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return b64(await crypto.subtle.sign('HMAC', k, new TextEncoder().encode(texto)));
}
// Compara sem revelar, pelo tempo, quantos caracteres acertaram (os dois lados são resumos de mesmo tamanho).
function igual(a, b) {
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}
// O resumo da senha entra na assinatura: trocar a senha derruba todos os acessos da conta.
const assinar = (env, u, validade) => hmac(env, `acesso|${u.id}|${validade}|${u.hash}`);

// No banco fica só o resumo da senha, embaralhado também com a CHAVE: uma cópia do banco, sozinha, não serve para testar senhas.
async function resumir(env, senha, sal) {
  const k = await crypto.subtle.importKey('raw', new TextEncoder().encode(senha), 'PBKDF2', false, ['deriveBits']);
  return hmac(env, `senha|${b64(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: new TextEncoder().encode(sal), iterations: VOLTAS }, k, 256))}`);
}
const novoSal = () => b64(crypto.getRandomValues(new Uint8Array(16)));
async function guardarSenha(env, u, senha) {
  const sal = novoSal(), hash = await resumir(env, senha, sal);
  await env.DB.prepare('UPDATE usuarios SET hash = ?, sal = ? WHERE id = ?').bind(hash, sal, u.id).run();
  return { ...u, hash, sal };
}
const nomeDeUsuario = (v) => (typeof v === 'string' ? v.trim().toLowerCase() : '');
function senhaNova(v) {
  if (typeof v !== 'string' || v.length < 6 || v.length > 200) throw new Falha(400, 'A senha precisa ter 6 caracteres ou mais.');
  return v;
}

/** Barra quem já errou demais nos últimos 15 minutos. [chaves]: { chave: limite }. */
async function conferirLimite(env, chaves) {
  const { results } = await env.DB.prepare('SELECT ip, COUNT(*) n FROM tentativas WHERE quando > ?1 AND ip IN (SELECT value FROM json_each(?2)) GROUP BY ip')
    .bind(Date.now() - JANELA, JSON.stringify(Object.keys(chaves))).all();
  if (results.some((r) => r.n >= chaves[r.ip])) throw new Falha(429, 'Muitas tentativas. Espere 15 minutos.');
}
const anotar = (env, ...chaves) => env.DB.batch([
  env.DB.prepare('DELETE FROM tentativas WHERE quando < ?').bind(Date.now() - JANELA),
  ...chaves.map((c) => env.DB.prepare('INSERT INTO tentativas VALUES (?, ?)').bind(c, Date.now())),
]);
const deOnde = (req) => req.headers.get('cf-connecting-ip') || '-';

/** Confere a senha e devolve a conta. Sem hash: senha provisória (redefinir-senha). */
async function conferirSenha(req, env, usuario, senha) {
  const ip = `ip:${deOnde(req)}`, conta = `u:${usuario}`;
  await conferirLimite(env, { [ip]: MAX_IP, [conta]: MAX_CONTA });
  senha = typeof senha === 'string' ? senha.slice(0, 200) : '';
  const u = await env.DB.prepare('SELECT * FROM usuarios WHERE usuario = ?').bind(usuario).first();
  const tentada = await resumir(env, senha, u?.sal ?? '-'); // também sem a conta: o tempo não conta se ela existe
  if (u?.hash && igual(tentada, u.hash)) return u;
  if (u && !u.hash) {
    if (u.sal && igual(b64(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(senha))), u.sal)) return guardarSenha(env, u, senha);
  }
  await anotar(env, ip, conta);
  throw new Falha(401, 'Usuário ou senha errados.');
}
async function acesso(req, env, u, app) {
  const dias = app ? 730 : 90, validade = Date.now() + dias * DIA;
  const token = `${u.id}.${validade}.${await assinar(env, u, validade)}`;
  if (app) return json({ token, usuario: u.usuario });
  return json({ ok: true }, 200, { 'set-cookie': cookie(req, token, dias * 86400) });
}
async function entrar(req, env) {
  const { usuario, senha, app } = await corpo(req);
  return acesso(req, env, await conferirSenha(req, env, nomeDeUsuario(usuario).slice(0, 60), senha), app);
}
/** Só o app cria conta (manda o código que vem nele): quem apenas achou o endereço do site não entra. */
async function criarConta(req, env) {
  const d = await corpo(req), usuario = nomeDeUsuario(d.usuario), ip = `nova:${deOnde(req)}`;
  if (!env.CADASTRO || d.cadastro !== env.CADASTRO) throw new Falha(403, 'A conta é criada pelo app.');
  if (!/^[a-z0-9._-]{3,30}$/.test(usuario)) throw new Falha(400, 'Usuário: de 3 a 30 letras sem acento, números, ponto, hífen ou _.');
  const senha = senhaNova(d.senha);
  await conferirLimite(env, { [ip]: MAX_NOVAS });
  const sal = novoSal(), hash = await resumir(env, senha, sal);
  const u = await env.DB.prepare(`INSERT INTO usuarios (usuario, hash, sal, criadoEm) SELECT ?1, ?2, ?3, ?4
    WHERE (SELECT COUNT(*) FROM usuarios) < ?5 ON CONFLICT (usuario) DO NOTHING RETURNING *`).bind(usuario, hash, sal, Date.now(), MAX_USUARIOS).first();
  if (!u) {
    const existe = await env.DB.prepare('SELECT 1 FROM usuarios WHERE usuario = ?').bind(usuario).first();
    throw existe ? new Falha(409, 'Este nome de usuário já existe. Escolha outro.') : new Falha(403, 'O servidor chegou ao limite de contas.');
  }
  await anotar(env, ip);
  return acesso(req, env, u, true);
}
async function trocarSenha(req, env) {
  const d = await corpo(req), nova = senhaNova(d.nova);
  const u = await conferirSenha(req, env, env.eu.usuario, d.atual);
  return acesso(req, env, await guardarSenha(env, u, nova), true);
}
const cookie = (req, v, idade) =>
  `acesso=${v}; Path=/; Max-Age=${idade}; HttpOnly; SameSite=Strict${new URL(req.url).protocol === 'https:' ? '; Secure' : ''}`;

/** A conta de quem pede, ou null. */
async function quem(req, env) {
  const t = req.headers.get('authorization')?.match(/^Bearer (.+)$/)?.[1] ?? req.headers.get('cookie')?.match(/(?:^|;\s*)acesso=([^;]+)/)?.[1];
  const [id, validade, marca] = (t ?? '').split('.');
  if (!marca || !/^\d+$/.test(id) || !(Number(validade) > Date.now())) return null;
  const u = await env.DB.prepare('SELECT * FROM usuarios WHERE id = ?').bind(Number(id)).first();
  return u?.hash && igual(marca, await assinar(env, u, validade)) ? u : null;
}

// ---------- dados recebidos ----------
async function corpo(req) {
  if (!req.headers.get('content-type')?.startsWith('application/json')) throw new Falha(415, 'Formato inválido.');
  const t = await req.text();
  if (t.length > 2e6) throw new Falha(413, 'Dados demais.');
  try { const o = JSON.parse(t); if (o && typeof o === 'object') return o; } catch { /* cai no erro abaixo */ }
  throw new Falha(400, 'Dados inválidos.');
}
const texto = (v, max) => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : null);
const numero = (v) => (typeof v === 'number' && Number.isFinite(v) && v >= 0 ? v : null);
const hora = (v, agora) => Math.min(Math.trunc(numero(v) ?? 0), agora); // relógio adiantado não ganha de todos

// ---------- compras ----------
function chaveDe(v) {
  const t = texto(v, 300);
  if (!t || !t.includes('|')) throw new Falha(400, 'Compra sem chave.');
  return t;
}
function compra(c, agora) {
  let rastreio = null;
  if (c.rastreio && typeof c.rastreio === 'object' && !c.apagado) {
    rastreio = JSON.stringify(c.rastreio);
    if (rastreio.length > MAX_RASTREIO) rastreio = null;
  }
  return {
    chave: chaveDe(c.chave), apelido: texto(c.apelido, 300) ?? '', arquivado: c.arquivado === true ? 1 : 0, apagado: c.apagado === true ? 1 : 0,
    editadoEm: hora(c.editadoEm, agora), rastreio, rastreadoEm: rastreio ? hora(c.rastreadoEm, agora) : 0,
  };
}
/** Configurações que os apps compartilham: nome → validação do valor. */
const AJUSTES = { intervalo: (v) => /^\d{1,4}$/.test(v) && +v >= 5 };
function ajustes(lista, agora) {
  if (lista === undefined) return [];
  if (!Array.isArray(lista) || lista.length > 20) throw new Falha(400, 'Dados inválidos.');
  return lista.filter((a) => a && AJUSTES[a.nome] && typeof a.valor === 'string' && AJUSTES[a.nome](a.valor))
    .map((a) => ({ nome: a.nome, valor: a.valor, editadoEm: hora(a.editadoEm, agora) }));
}

const saida = ({ usuario, rastreio, ...c }) =>
  ({ ...c, arquivado: c.arquivado === 1, apagado: c.apagado === 1, rastreio: rastreio ? JSON.parse(rastreio) : null });

/**
 * O app manda o que mudou do lado dele e recebe o que mudou no servidor desde a última vez ("desde": o "agora" da resposta anterior).
 * Em cada bloco vale o mais recente; excluída fica marcada (sem o rastreio) para não voltar de um aparelho desatualizado.
 */
async function sincronizar(req, env) {
  const d = await corpo(req), agora = Date.now();
  if (!Array.isArray(d.compras) || d.compras.length > MAX_COMPRAS) throw new Falha(400, 'Dados inválidos.');
  const lista = d.compras.map((c) => compra(c, agora));
  const config = ajustes(d.ajustes, agora);
  const campo = (c) => `json_extract(value, '$.${c}')`;
  const ganha = (marca, c) => `CASE WHEN excluded.${marca} > compras.${marca} THEN excluded.${c} ELSE compras.${c} END`;
  const r = await env.DB.batch([
    env.DB.prepare(`INSERT INTO compras (usuario, chave, apelido, arquivado, apagado, editadoEm, rastreio, rastreadoEm, em)
      SELECT ?2, ${['chave', 'apelido', 'arquivado', 'apagado', 'editadoEm', 'rastreio', 'rastreadoEm'].map(campo)}, ?3 FROM json_each(?1) WHERE true
      ON CONFLICT (usuario, chave) DO UPDATE SET
        apelido = ${ganha('editadoEm', 'apelido')}, arquivado = ${ganha('editadoEm', 'arquivado')}, apagado = ${ganha('editadoEm', 'apagado')},
        rastreio = CASE WHEN ${ganha('editadoEm', 'apagado')} = 1 THEN NULL ELSE ${ganha('rastreadoEm', 'rastreio')} END,
        rastreadoEm = CASE WHEN ${ganha('editadoEm', 'apagado')} = 1 THEN 0 ELSE MAX(excluded.rastreadoEm, compras.rastreadoEm) END,
        em = CASE WHEN excluded.editadoEm > compras.editadoEm OR excluded.rastreadoEm > compras.rastreadoEm THEN excluded.em ELSE compras.em END,
        editadoEm = MAX(excluded.editadoEm, compras.editadoEm)`).bind(JSON.stringify(lista), env.eu.id, agora),
    // Também as que vieram agora, mesmo sem mudar nada: o app fica sabendo como estão (o que mandou pode ter perdido para outra mudança).
    env.DB.prepare(`SELECT * FROM compras WHERE usuario = ?1 AND (em >= ?2 OR chave IN (SELECT json_extract(value, '$.chave') FROM json_each(?3)))`)
      .bind(env.eu.id, numero(d.desde) ?? 0, JSON.stringify(lista)),
    env.DB.prepare(`INSERT INTO ajustes (usuario, nome, valor, editadoEm, em)
      SELECT ?2, json_extract(value, '$.nome'), json_extract(value, '$.valor'), json_extract(value, '$.editadoEm'), ?3 FROM json_each(?1) WHERE true
      ON CONFLICT (usuario, nome) DO UPDATE SET
        valor = CASE WHEN excluded.editadoEm > ajustes.editadoEm THEN excluded.valor ELSE ajustes.valor END,
        em = CASE WHEN excluded.editadoEm > ajustes.editadoEm THEN excluded.em ELSE ajustes.em END,
        editadoEm = MAX(excluded.editadoEm, ajustes.editadoEm)`).bind(JSON.stringify(config), env.eu.id, agora),
    // São poucas: vão sempre todas.
    env.DB.prepare('SELECT nome, valor, editadoEm FROM ajustes WHERE usuario = ?1').bind(env.eu.id),
  ]);
  return json({ agora, compras: r[1].results.map(saida), ajustes: r[3].results });
}

const ROTAS = { 'POST /api/senha': trocarSenha, 'POST /api/sync': sincronizar };
export default {
  async fetch(req, env) {
    try {
      if (!env.CHAVE) throw new Falha(503, 'Falta a CHAVE do servidor.');
      const rota = `${req.method} ${new URL(req.url).pathname}`;
      if (rota === 'POST /api/entrar') return await entrar(req, env);
      if (rota === 'POST /api/conta') return await criarConta(req, env);
      const eu = await quem(req, env);
      if (!eu) throw new Falha(401, 'Entre de novo com usuário e senha.');
      if (!ROTAS[rota]) throw new Falha(404, 'Não existe.');
      return await ROTAS[rota](req, { DB: env.DB, CHAVE: env.CHAVE, eu });
    } catch (e) {
      if (e instanceof Falha) return json({ erro: e.message }, e.status);
      console.error(e);
      return json({ erro: 'Erro no servidor.' }, 500);
    }
  },
};
