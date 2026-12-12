// Teste do servidor no PC: npx wrangler dev --port 8798 e depois node teste.mjs (cria contas de teste no banco local).
import { readFileSync } from 'node:fs';
const BASE = process.env.BASE ?? 'http://127.0.0.1:8798';
const CAD = readFileSync(new URL('./wrangler.jsonc', import.meta.url), 'utf8').match(/"CADASTRO": "([^"]+)"/)[1];
const post = async (rota, corpo, token) => {
  const r = await fetch(BASE + rota, { method: 'POST', headers: { 'content-type': 'application/json', ...(token && { authorization: `Bearer ${token}` }) }, body: JSON.stringify(corpo) });
  return { status: r.status, ...(await r.json()) };
};
const ok = (cond, msg) => { if (!cond) { console.error('FALHOU:', msg); process.exitCode = 1; } else console.log('ok', msg); };
const nome = 't' + Date.now().toString(36), senha = crypto.randomUUID();

ok((await post('/api/conta', { usuario: nome, senha })).status === 403, 'sem o código do app não cria conta');
const c = await post('/api/conta', { usuario: nome, senha, cadastro: CAD, app: true });
ok(c.token, 'cria conta');
ok((await post('/api/conta', { usuario: nome, senha, cadastro: CAD, app: true })).status === 409, 'nome repetido');
ok((await post('/api/entrar', { usuario: nome, senha: 'errada', app: true })).status === 401, 'senha errada');
const pc = (await post('/api/entrar', { usuario: nome.toUpperCase(), senha, app: true })).token;
ok(pc, 'entra (usuário sem diferença de maiúsculas)');
ok((await post('/api/sync', { compras: [] }, 'x.1.y')).status === 401, 'sem acesso não sincroniza');

let r = await post('/api/sync', { desde: 0, compras: [
  { chave: 'Correios|AA1BR', apelido: 'Livro', editadoEm: 100, rastreio: { eventos: [{ quando: 1, descricao: 'Postado' }] }, rastreadoEm: 100 },
  { chave: 'Shopee|BR2', apelido: '', editadoEm: 100, rastreio: null, rastreadoEm: 0 },
] }, pc);
ok(r.compras.length === 2, 'grava duas');
const desde = r.agora;
// Celular: rastreio mais novo, nome mais velho.
r = await post('/api/sync', { desde: 0, compras: [
  { chave: 'Correios|AA1BR', apelido: 'Velho', editadoEm: 50, rastreio: { eventos: [{ quando: 2, descricao: 'Em trânsito' }, { quando: 1, descricao: 'Postado' }] }, rastreadoEm: 200 },
] }, c.token);
const aa = r.compras.find((x) => x.chave === 'Correios|AA1BR');
ok(aa.apelido === 'Livro' && aa.rastreio.eventos.length === 2 && aa.rastreadoEm === 200, 'cada bloco fica com o mais novo');
r = await post('/api/sync', { desde, compras: [{ chave: 'Shopee|BR2', apagado: true, editadoEm: 300 }] }, pc);
ok(r.compras.length === 2 && r.compras.find((x) => x.chave === 'Shopee|BR2').apagado, 'só o que mudou desde a última vez, com a excluída');
r = await post('/api/sync', { desde: 0, compras: [{ chave: 'Shopee|BR2', apelido: '', editadoEm: 250, rastreio: { eventos: [] }, rastreadoEm: 400 }] }, c.token);
const br = r.compras.find((x) => x.chave === 'Shopee|BR2');
ok(br.apagado && br.rastreio === null, 'aparelho desatualizado não traz a excluída de volta');
r = await post('/api/sync', { desde: 0, compras: [{ chave: 'Shopee|BR2', apelido: 'De novo', editadoEm: 500 }] }, c.token);
ok(!r.compras.find((x) => x.chave === 'Shopee|BR2').apagado, 'adicionada de novo depois volta');
r = await post('/api/sync', { desde: 0, compras: [{ chave: 'X|1', editadoEm: Date.now() + 9e9 }] }, pc);
ok(r.compras.find((x) => x.chave === 'X|1').editadoEm <= r.agora, 'relógio adiantado não ganha sempre');
// Outra conta não vê nada disso.
const outra = await post('/api/conta', { usuario: nome + 'b', senha, cadastro: CAD, app: true });
r = await post('/api/sync', { desde: 0, compras: [] }, outra.token);
ok(r.compras.length === 0, 'cada conta vê só a sua lista');
const t = await post('/api/senha', { atual: senha, nova: senha + '2' }, pc);
ok(t.token && (await post('/api/sync', { compras: [] }, pc)).status === 401, 'trocar a senha derruba os acessos antigos');
const pc2 = t.token;
r = await post('/api/sync', { desde: Date.now() + 1e6, compras: [{ chave: 'Correios|AA1BR', apelido: 'Perdeu', editadoEm: 1 }] }, pc2);
ok(r.compras.length === 1 && r.compras[0].apelido === 'Livro', 'devolve como ficou a que perdeu para outra mudança');
// Configurações: vale a mudança mais recente; valor inválido é ignorado.
r = await post('/api/sync', { compras: [], ajustes: [{ nome: 'intervalo', valor: '30', editadoEm: 1000 }] }, pc2);
ok(r.ajustes.length === 1 && r.ajustes[0].valor === '30', 'grava o intervalo');
r = await post('/api/sync', { compras: [], ajustes: [{ nome: 'intervalo', valor: '120', editadoEm: 900 }, { nome: 'outro', valor: 'x', editadoEm: 2000 }] }, pc2);
ok(r.ajustes.length === 1 && r.ajustes[0].valor === '30', 'o intervalo mais velho perde, nome desconhecido não entra');
r = await post('/api/sync', { compras: [], ajustes: [{ nome: 'intervalo', valor: '2', editadoEm: 3000 }] }, pc2);
ok(r.ajustes[0].valor === '30', 'intervalo inválido não entra');
r = await post('/api/sync', { compras: [] }, outra.token);
ok(r.ajustes.length === 0, 'cada conta tem as suas configurações');
