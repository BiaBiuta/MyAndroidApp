'use strict';

// Limita de login pe adresa IP (protectie impotriva "password spraying").
// Rulare: node --test --test-reporter=spec test/login-ip.test.js
//
// Atacul: aceeasi parola banala incercata pe MULTE conturi, cate o data pe fiecare.
// Limita pe cont nu il opreste (fiecare cont vede o singura greseala),
// limita pe IP il opreste, fiindca toate incercarile vin de la acelasi calculator.

const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createApp } = require('../src/app');

const STRONG = 'Calatorie#2026!';
const GUESS = 'Parola#12345'; // parola "ghicita" de atacator
const IP_LIMIT = 5; // in test limita e mica, ca sa nu facem 20 de cereri

let app;
let base;
let dataDir;

before(async () => {
  dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'wanderlog-ip-'));
  app = createApp({
    dataDir,
    quiet: true,
    login: { maxAttempts: 5, baseLockMs: 30_000, maxLockMs: 60_000 },
    loginIp: { maxAttempts: IP_LIMIT, baseLockMs: 30_000, maxLockMs: 60_000, windowMs: 60_000 },
  });
  await new Promise((resolve) => app.server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${app.server.address().port}`;
});

after(async () => {
  await app.close();
  fs.rmSync(dataDir, { recursive: true, force: true });
});

async function post(route, body, headers = {}) {
  const res = await fetch(base + route, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(body),
  });
  return { status: res.status, retryAfter: Number(res.headers.get('retry-after')), body: await res.json() };
}

test('password spraying: aceeasi parola pe multe conturi este oprita de limita pe IP', async () => {
  // 10 conturi reale, cu parole puternice
  const victims = [];
  for (let i = 1; i <= 10; i++) {
    const email = `victima${i}@example.com`;
    assert.equal((await post('/signup', { email, password: STRONG, name: `Victima ${i}` })).status, 201);
    victims.push(email);
  }

  // atacatorul incearca o singura parola pe fiecare cont
  const statuses = [];
  for (const email of victims) statuses.push((await post('/login', { email, password: GUESS })).status);

  // primele IP_LIMIT - 1 incercari sunt doar "parola gresita"; apoi IP-ul e blocat
  assert.deepEqual(statuses.slice(0, IP_LIMIT - 1), Array(IP_LIMIT - 1).fill(401));
  assert.deepEqual(statuses.slice(IP_LIMIT - 1), Array(victims.length - IP_LIMIT + 1).fill(429));
});

test('cat timp IP-ul e blocat, nici parola corecta nu merge (atacatorul nu afla daca a ghicit)', async () => {
  const res = await post('/login', { email: 'victima10@example.com', password: STRONG });
  assert.equal(res.status, 429);
  assert.equal(res.body.error, 'TOO_MANY_REQUESTS');
  assert.ok(res.retryAfter > 0, 'Retry-After spune cat sa astepte');
});

test('antetul X-Forwarded-For falsificat NU ocoleste blocarea', async () => {
  const res = await post('/login', { email: 'victima1@example.com', password: GUESS }, { 'X-Forwarded-For': '10.9.8.7' });
  assert.equal(res.status, 429);
});

async function get(route, token) {
  const res = await fetch(base + route, { headers: { Authorization: `Bearer ${token}` } });
  return { status: res.status, body: await res.json() };
}

test('administratorul vede IP-ul blocat si il poate debloca; un utilizator obisnuit nu', async () => {
  // token-urile se obtin la inregistrare (signup nu e limitat), deci merg si cu IP-ul blocat
  const admin = await post('/signup', { email: 'admin@wanderlog.ro', password: STRONG, name: 'Admin' });
  const user = await post('/signup', { email: 'simplu@example.com', password: STRONG, name: 'Simplu' });

  assert.equal((await get('/login-attempts', user.body.token)).status, 403);

  const list = await get('/login-attempts', admin.body.token);
  assert.equal(list.status, 200);
  const entry = list.body.ips.find((e) => e.ip.endsWith('127.0.0.1'));
  assert.ok(entry, 'IP-ul atacatorului apare in lista');
  assert.ok(entry.lockedSeconds > 0, 'si e marcat ca blocat');

  const notAdmin = await post('/login-attempts/unblock', { ip: entry.ip }, { Authorization: `Bearer ${user.body.token}` });
  assert.equal(notAdmin.status, 403);
  const unblock = await post('/login-attempts/unblock', { ip: entry.ip }, { Authorization: `Bearer ${admin.body.token}` });
  assert.equal(unblock.status, 200);

  // dupa deblocare, proprietarul se poate loga din nou
  assert.equal((await post('/login', { email: 'victima10@example.com', password: STRONG })).status, 200);
});

test('fara limita pe IP, limita pe cont singura NU ar fi oprit atacul', async () => {
  // acelasi atac pe un server cu limita pe IP foarte mare: fiecare cont primeste doar 401
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wanderlog-ip2-'));
  const other = createApp({
    dataDir: dir,
    quiet: true,
    loginIp: { maxAttempts: 1000, baseLockMs: 1000, maxLockMs: 1000, windowMs: 60_000 },
  });
  await new Promise((resolve) => other.server.listen(0, '127.0.0.1', resolve));
  const url = `http://127.0.0.1:${other.server.address().port}`;
  const send = async (route, body) => (await fetch(url + route, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })).status;
  try {
    for (let i = 1; i <= 10; i++) await send('/signup', { email: `u${i}@example.com`, password: STRONG, name: `U ${i}` });
    const statuses = [];
    for (let i = 1; i <= 10; i++) statuses.push(await send('/login', { email: `u${i}@example.com`, password: GUESS }));
    assert.deepEqual(statuses, Array(10).fill(401), 'toate cele 10 ghiciri au fost permise');
  } finally {
    await other.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
