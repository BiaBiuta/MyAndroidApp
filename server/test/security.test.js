'use strict';

// Teste automate de SECURITATE (bonus "Security Testing" + "Server-side input validation"):
//
//  1. Matricea de autorizare: fiecare rol incearca fiecare operatie importanta
//     (fara token, vizitator anonim, autorul postarii, alt utilizator, admin, cont blocat)
//     si primeste exact codul asteptat (200 / 201 / 204 sau 401 / 403 / 404).
//  2. Token-uri: expirat, semnat cu alta cheie, modificat (rol schimbat), "alg: none", revocat.
//  3. Validare si atacuri: mass assignment (campuri protejate trimise de client), injectii,
//     prototype pollution, path traversal, tipuri gresite, XSS (iesirea ramane JSON inert).
//  4. Erorile sunt structurate: { error: "<COD>", message: "<text pentru om>" }.
//
// Rulare (din folderul server): node --test test/security.test.js

const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createApp } = require('../src/app');
const security = require('../src/security');

const STRONG = 'Calatorie#2026!';
const ACTORS = ['none', 'guest', 'author', 'other', 'admin', 'blocked'];
const LABEL = {
  none: 'fără token',
  guest: 'vizitator',
  author: 'autorul',
  other: 'alt user',
  admin: 'admin',
  blocked: 'blocat',
};

let app;
let base;
let dataDir;
const tok = {}; // token per actor
const ids = {}; // id-ul contului per actor
const fx = {}; // datele de test create de autor
const report = []; // randurile tabelului afisat la final

before(async () => {
  dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'wanderlog-security-'));
  app = createApp({ dataDir, quiet: true, adminEmails: ['admin@wanderlog.ro'] });
  await new Promise((resolve) => app.server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${app.server.address().port}`;

  for (const [actor, email] of [
    ['author', 'ana@gmail.com'],
    ['other', 'ion@gmail.com'],
    ['admin', 'admin@wanderlog.ro'],
    ['blocked', 'blocat@gmail.com'],
  ]) {
    const res = await api('POST', '/signup', { body: { email, password: STRONG } });
    assert.equal(res.status, 201, JSON.stringify(res.body));
    tok[actor] = res.body.token;
    ids[actor] = res.body.user.id;
  }
  const guest = await api('POST', '/auth/anonymous', { body: { guestId: 'guest-1234' } });
  tok.guest = guest.body.token;
  ids.guest = guest.body.user.id;
  tok.none = undefined;

  // contul "blocat": blocat de admin; tokenul lui ramane semnat corect, dar nu mai trebuie sa mearga
  const blocked = await api('PATCH', `/users/${ids.blocked}`, { token: tok.admin, body: { blocked: true } });
  assert.equal(blocked.status, 200);

  // datele autorului: o postare publica, o ciorna, un comentariu al altcuiva, o calatorie
  fx.post = await newPost();
  fx.draft = await newPost({ status: 'DRAFT', title: 'Ciorna mea' });
  fx.comment = await newComment(fx.post);
  fx.trip = crypto.randomUUID();
  assert.ok([200, 201].includes((await api('PUT', `/trips/${fx.trip}`, { token: tok.author, body: { title: 'Apuseni' } })).status));
});

after(async () => {
  await app.close();
  fs.rmSync(dataDir, { recursive: true, force: true });
});

async function api(method, route, { token, body, raw, headers = {} } = {}) {
  const res = await fetch(base + route, {
    method,
    headers: {
      ...(body !== undefined || raw !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: raw !== undefined ? raw : body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let parsed = null;
  try {
    parsed = text ? JSON.parse(text) : null;
  } catch {
    parsed = text;
  }
  return { status: res.status, body: parsed, headers: res.headers };
}

/** O postare noua a autorului (pentru operatiile distructive: fiecare actor primeste una proaspata). */
async function newPost(extra = {}) {
  const id = crypto.randomUUID();
  const res = await api('PUT', `/post/${id}`, {
    token: tok.author,
    body: { title: 'Cheile Turzii', description: 'Traseu frumos', rating: 5, updated_at: new Date().toISOString(), ...extra },
  });
  assert.equal(res.status, 201, JSON.stringify(res.body));
  return id;
}

/** Un comentariu scris de "alt user" la postarea autorului. */
async function newComment(postId) {
  const res = await api('POST', `/post/${postId}/comments`, { token: tok.other, body: { text: 'Superb!' } });
  assert.equal(res.status, 201, JSON.stringify(res.body));
  return res.body.id;
}

function assertStructuredError(res, code) {
  assert.ok(res.body && typeof res.body === 'object', `raspunsul trebuie sa fie JSON: ${res.body}`);
  if (code) assert.equal(res.body.error, code, JSON.stringify(res.body));
  assert.equal(typeof res.body.error, 'string', JSON.stringify(res.body));
  assert.equal(typeof res.body.message, 'string', JSON.stringify(res.body));
  assert.ok(res.body.message.length > 0);
  assert.match(res.headers.get('content-type'), /^application\/json/);
}

// ===========================================================================
// 1. Matricea de autorizare
// ===========================================================================

const now = () => new Date().toISOString();

const MATRIX = [
  {
    op: 'Citește feed-ul (GET /posts)',
    run: (t) => api('GET', '/posts', { token: t }),
    expect: { none: 401, guest: 200, author: 200, other: 200, admin: 200, blocked: 403 },
  },
  {
    op: 'Deschide o postare publică',
    run: (t) => api('GET', `/post/${fx.post}`, { token: t }),
    expect: { none: 401, guest: 200, author: 200, other: 200, admin: 200, blocked: 403 },
  },
  {
    op: 'Deschide ciorna altcuiva',
    run: (t) => api('GET', `/post/${fx.draft}`, { token: t }),
    expect: { none: 401, guest: 404, author: 200, other: 404, admin: 404, blocked: 403 },
  },
  {
    op: 'Publică o postare (POST /post)',
    run: (t) => api('POST', '/post', { token: t, body: { title: 'Nou', updated_at: now() } }),
    expect: { none: 401, guest: 403, author: 201, other: 201, admin: 403, blocked: 403 },
  },
  {
    op: 'Editează postarea autorului',
    run: (t) => api('PUT', `/post/${fx.post}`, { token: t, body: { title: 'Editat', updated_at: now() } }),
    expect: { none: 401, guest: 403, author: 200, other: 403, admin: 403, blocked: 403 },
  },
  {
    op: 'Șterge postarea autorului',
    setup: () => newPost(),
    run: (t, id) => api('DELETE', `/post/${id}`, { token: t }),
    expect: { none: 401, guest: 403, author: 204, other: 403, admin: 204, blocked: 403 },
  },
  {
    op: 'Ascunde o postare (moderare)',
    run: (t) => api('PATCH', `/post/${fx.post}/visibility`, { token: t, body: { hidden: false } }),
    expect: { none: 401, guest: 403, author: 403, other: 403, admin: 200, blocked: 403 },
  },
  {
    op: 'Apreciază o postare',
    run: (t) => api('PUT', `/post/${fx.post}/like`, { token: t }),
    expect: { none: 401, guest: 403, author: 200, other: 200, admin: 403, blocked: 403 },
  },
  {
    op: 'Comentează',
    run: (t) => api('POST', `/post/${fx.post}/comments`, { token: t, body: { text: 'Test' } }),
    expect: { none: 401, guest: 403, author: 201, other: 201, admin: 403, blocked: 403 },
  },
  {
    op: 'Editează comentariul lui „alt user”',
    run: (t) => api('PATCH', `/comments/${fx.comment}`, { token: t, body: { text: 'Modificat' } }),
    expect: { none: 401, guest: 403, author: 403, other: 200, admin: 403, blocked: 403 },
  },
  {
    op: 'Șterge comentariul lui „alt user”',
    setup: () => newComment(fx.post),
    run: (t, id) => api('DELETE', `/comments/${id}`, { token: t }),
    // autorul postarii isi poate curata postarea; adminul modereaza
    expect: { none: 401, guest: 403, author: 204, other: 204, admin: 204, blocked: 403 },
  },
  {
    op: 'Creează o călătorie',
    run: (t) => api('PUT', `/trips/${crypto.randomUUID()}`, { token: t, body: { title: 'Delta' } }),
    expect: { none: 401, guest: 403, author: 201, other: 201, admin: 403, blocked: 403 },
  },
  {
    op: 'Modifică călătoria autorului',
    run: (t) => api('PUT', `/trips/${fx.trip}`, { token: t, body: { title: 'Furat' } }),
    // 404 (nu 403) pentru cei care nu o detin: nu dezvaluim ca exista
    expect: { none: 401, guest: 403, author: 200, other: 404, admin: 403, blocked: 403 },
  },
  {
    op: 'Asociază un tracker IoT',
    run: (t) => api('POST', '/devices', { token: t, body: { id: 'x', publicKey: 'nu-e-cheie', name: 'T' } }),
    // rolul se verifica INAINTE de date: 400 = a trecut de autorizare, dar cheia e invalida
    expect: { none: 401, guest: 403, author: 400, other: 400, admin: 403, blocked: 403 },
  },
  {
    op: 'Statistici (GET /stats)',
    run: (t) => api('GET', '/stats', { token: t }),
    expect: { none: 401, guest: 403, author: 403, other: 403, admin: 200, blocked: 403 },
  },
  {
    op: 'Lista utilizatorilor (GET /users)',
    run: (t) => api('GET', '/users', { token: t }),
    expect: { none: 401, guest: 403, author: 403, other: 403, admin: 200, blocked: 403 },
  },
  {
    op: 'Schimbă rolul / blochează un cont',
    run: (t) => api('PATCH', `/users/${ids.other}`, { token: t, body: { blocked: false } }),
    expect: { none: 401, guest: 403, author: 403, other: 403, admin: 200, blocked: 403 },
  },
];

for (const row of MATRIX) {
  test(`autorizare: ${row.op}`, async () => {
    const got = {};
    for (const actor of ACTORS) {
      const ctx = row.setup ? await row.setup() : undefined;
      const res = await row.run(tok[actor], ctx);
      got[actor] = res.status;
      assert.equal(
        res.status,
        row.expect[actor],
        `${LABEL[actor]} -> "${row.op}": ${res.status} ${JSON.stringify(res.body)}`,
      );
      if (res.status >= 400) assertStructuredError(res);
    }
    report.push({ op: row.op, got });
  });
}

test('autorizare: raport (tabelul rol x operatie)', (t) => {
  const short = (s) => (s < 300 ? `✓ ${s}` : `✗ ${s}`);
  t.diagnostic(`| Operație | ${ACTORS.map((a) => LABEL[a]).join(' | ')} |`);
  for (const { op, got } of report) t.diagnostic(`| ${op} | ${ACTORS.map((a) => short(got[a])).join(' | ')} |`);
  assert.equal(report.length, MATRIX.length);
});

// ===========================================================================
// 2. Token-uri
// ===========================================================================

test('token: expirat -> 401, chiar daca semnatura e corecta', async () => {
  const expired = security.signToken({ sub: ids.author, role: 'USER' }, app.store.secret, -60);
  const res = await api('GET', '/me', { token: expired });
  assert.equal(res.status, 401);
  assertStructuredError(res, 'UNAUTHENTICATED');
  // acelasi cont, token valid -> merge
  assert.equal((await api('GET', '/me', { token: tok.author })).status, 200);
});

test('token: expira exact la momentul din "exp"', async () => {
  const shortLived = security.signToken({ sub: ids.author, role: 'USER' }, app.store.secret, 1);
  assert.equal((await api('GET', '/me', { token: shortLived })).status, 200);
  await new Promise((resolve) => setTimeout(resolve, 1100));
  assert.equal((await api('GET', '/me', { token: shortLived })).status, 401);
});

test('token: semnat cu alta cheie, rol schimbat in payload, "alg: none" -> 401', async () => {
  const otherKey = security.signToken({ sub: ids.admin, role: 'ADMIN' }, crypto.randomBytes(32), 3600);
  assert.equal((await api('GET', '/stats', { token: otherKey })).status, 401);

  // atacatorul isi schimba rolul in ADMIN in tokenul lui, pastrand semnatura veche
  const [header, , signature] = tok.author.split('.');
  const payload = Buffer.from(JSON.stringify({ sub: ids.author, role: 'ADMIN', exp: 9999999999 })).toString('base64url');
  assert.equal((await api('GET', '/stats', { token: `${header}.${payload}.${signature}` })).status, 401);

  const none = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  assert.equal((await api('GET', '/stats', { token: `${none}.${payload}.` })).status, 401);

  assert.equal((await api('GET', '/me', { token: 'nu-e-un-token' })).status, 401);
});

test('token: rolul vine din baza de date, nu din token', async () => {
  // "alt user" primeste rol de admin: tokenul lui VECHI (emis ca USER) are imediat drepturile noi...
  assert.equal((await api('GET', '/stats', { token: tok.other })).status, 403);
  assert.equal((await api('PATCH', `/users/${ids.other}`, { token: tok.admin, body: { role: 'ADMIN' } })).status, 200);
  assert.equal((await api('GET', '/stats', { token: tok.other })).status, 200);
  // ...si le pierde imediat cand rolul ii e retras
  assert.equal((await api('PATCH', `/users/${ids.other}`, { token: tok.admin, body: { role: 'USER' } })).status, 200);
  assert.equal((await api('GET', '/stats', { token: tok.other })).status, 403);
});

test('token: dupa logout tokenul copiat nu mai merge', async () => {
  const login = await api('POST', '/login', { body: { email: 'ana@gmail.com', password: STRONG } });
  const copy = login.body.token;
  assert.equal((await api('POST', '/logout', { token: copy })).status, 204);
  const res = await api('GET', '/me', { token: copy });
  assert.equal(res.status, 401);
  assertStructuredError(res, 'UNAUTHENTICATED');
});

// ===========================================================================
// 3. Validare: mass assignment, injectii, tipuri gresite
// ===========================================================================

test('mass assignment: inregistrarea ignora "role", "blocked", "id" trimise de client', async () => {
  const res = await api('POST', '/signup', {
    body: { email: 'hacker@gmail.com', password: STRONG, role: 'ADMIN', blocked: false, id: 1, provider: 'GOOGLE' },
  });
  assert.equal(res.status, 201);
  assert.equal(res.body.role, 'USER');
  assert.equal(res.body.provider, 'EMAIL');
  assert.notEqual(res.body.user.id, 1);
  assert.equal((await api('GET', '/stats', { token: res.body.token })).status, 403);
});

test('mass assignment: o postare nu poate fi "mutata" la alt autor, reafisata sau umflata', async () => {
  const id = await newPost();
  // adminul o ascunde
  assert.equal((await api('PATCH', `/post/${id}/visibility`, { token: tok.admin, body: { hidden: true } })).status, 200);
  const res = await api('PUT', `/post/${id}`, {
    token: tok.author,
    body: {
      title: 'Editata',
      user_id: String(ids.other), // alt autor
      hidden: false, // incercare de a se reafisa singur
      like_count: 9999,
      comment_count: 9999,
      created_at: '2000-01-01T00:00:00.000Z',
      updated_at: now(),
    },
  });
  assert.equal(res.status, 200);
  assert.equal(res.body.title, 'Editata');
  assert.equal(res.body.user_id, String(ids.author));
  assert.equal(res.body.hidden, true);
  assert.equal(res.body.like_count, 0);
  assert.equal(res.body.comment_count, 0);
  assert.notEqual(res.body.created_at, '2000-01-01T00:00:00.000Z');
  // si "alt user" tot nu o vede
  assert.equal((await api('GET', `/post/${id}`, { token: tok.other })).status, 404);
});

test('mass assignment: postarea noua primeste autorul din token, nu din corp', async () => {
  const res = await api('POST', '/post', {
    token: tok.other,
    body: { title: 'In numele altcuiva', user_id: String(ids.author), hidden: true, updated_at: now() },
  });
  assert.equal(res.status, 201);
  assert.equal(res.body.user_id, String(ids.other));
  assert.equal(res.body.hidden, false);
});

test('prototype pollution: "__proto__" in JSON nu da drepturi si nu strica serverul', async () => {
  const raw = `{"email":"proto@gmail.com","password":"${STRONG}","__proto__":{"role":"ADMIN","isAdmin":true}}`;
  const res = await api('POST', '/signup', { raw });
  assert.equal(res.status, 201);
  assert.equal(res.body.role, 'USER');
  assert.equal(({}).role, undefined); // prototipul global nu a fost modificat
  assert.equal(({}).isAdmin, undefined);
  assert.equal((await api('GET', '/stats', { token: res.body.token })).status, 403);

  const post = await api('PUT', `/post/${fx.post}`, {
    token: tok.author,
    raw: `{"title":"Ok","updated_at":"${now()}","__proto__":{"user_id":"${ids.other}","hidden":true}}`,
  });
  assert.equal(post.status, 200);
  assert.equal(post.body.user_id, String(ids.author));
});

test('injectii: e-mail cu SQL / operatori NoSQL in login si inregistrare -> 400 / 401', async () => {
  for (const email of ["ana@gmail.com' OR '1'='1", 'ana@gmail.com"; DROP TABLE users; --', '<script>@x.ro']) {
    const res = await api('POST', '/signup', { body: { email, password: STRONG } });
    assert.equal(res.status, 400, email);
    assertStructuredError(res, 'VALIDATION_FAILED');
  }
  // obiecte in loc de text (atac tipic NoSQL: {"$ne": null} = "orice parola") -> refuzat, nu "logat"
  const res = await api('POST', '/login', { body: { email: { $ne: null }, password: { $ne: null } } });
  assert.equal(res.status, 400);
  assertStructuredError(res, 'VALIDATION_FAILED');
  assert.equal(res.body.token, undefined);
  // si combinatia e-mail real + parola obiect
  const mixed = await api('POST', '/login', { body: { email: 'ana@gmail.com', password: { $ne: null } } });
  assert.equal(mixed.status, 400);
  assert.equal(mixed.body.token, undefined);
});

test('path traversal: id-uri cu "../" nu ajung la fisiere de pe server', async () => {
  for (const route of ['/photos/..%2F..%2Fdb.json', '/photos/..%2Fjwt-secret.key', '/post/..%2F..%2Fetc%2Fpasswd']) {
    const res = await api('GET', route, { token: tok.author });
    assert.ok([400, 404].includes(res.status), `${route} -> ${res.status}`);
    assertStructuredError(res);
    assert.ok(!JSON.stringify(res.body).includes('passwordHash'));
  }
  const put = await api('PUT', '/post/..%2F..%2Fdb.json', { token: tok.author, body: { title: 'x', updated_at: now() } });
  assert.equal(put.status, 400);
  assertStructuredError(put, 'VALIDATION_FAILED');
  // adresa pozei din postare trebuie sa fie o poza urcata, nu o cale oarecare
  const bad = await api('PUT', `/post/${crypto.randomUUID()}`, {
    token: tok.author,
    body: { title: 'x', photo_url: '/photos/../../db.json', gallery: ['http://evil.example/x.jpg'], updated_at: now() },
  });
  assert.equal(bad.status, 400);
  assertStructuredError(bad, 'VALIDATION_FAILED');
});

test('tipuri gresite si valori in afara limitelor -> 400 cu mesaj clar', async () => {
  const cases = [
    { rating: 9 },
    { rating: 'abc' },
    { rating: 2.5 },
    { status: 'PUBLISHED' },
    { visit_date: -1 },
    { title: 'x'.repeat(121) },
    { description: 'x'.repeat(2001) },
    { place: 'x'.repeat(161) },
    { gallery: ['/photos/aaaaaaaa', '/photos/bbbbbbbb', '/photos/cccccccc', '/photos/dddddddd', '/photos/eeeeeeee', '/photos/ffffffff'] },
    { trip_id: '"; rm -rf /' },
    { title: { $gt: '' }, description: ['nu', 'text'] }, // nu sunt texte -> postare goala
  ];
  for (const extra of cases) {
    const res = await api('PUT', `/post/${crypto.randomUUID()}`, {
      token: tok.author,
      body: { title: 'Valid', ...extra, updated_at: now() },
    });
    assert.equal(res.status, 400, `${JSON.stringify(extra).slice(0, 60)} -> ${res.status}`);
    assertStructuredError(res, 'VALIDATION_FAILED');
  }
});

test('XSS / output encoding: textul cu HTML se pastreaza ca text si iese doar ca JSON inert', async () => {
  const evil = '<script>alert(document.cookie)</script><img src=x onerror=alert(1)>';
  const created = await api('PUT', `/post/${crypto.randomUUID()}`, {
    token: tok.author,
    body: { title: evil, description: evil, updated_at: now() },
  });
  assert.equal(created.status, 201);
  const read = await api('GET', `/post/${created.body.id}`, { token: tok.other });
  // datele nu sunt modificate (nu "curatam" textul utilizatorului)...
  assert.equal(read.body.title, evil);
  // ...dar raspunsul e JSON, cu "nosniff": niciun browser nu il interpreteaza ca HTML
  assert.match(read.headers.get('content-type'), /^application\/json; charset=utf-8/);
  assert.equal(read.headers.get('x-content-type-options'), 'nosniff');
  // aplicatia afiseaza titlul cu Text() din Compose, care nu executa HTML
});

test('corp invalid: JSON stricat, corp prea mare, metoda gresita, ruta inexistenta -> erori structurate', async () => {
  const broken = await api('POST', '/login', { raw: '{"email": "ana@gmail.com", ' });
  assert.equal(broken.status, 400);
  assertStructuredError(broken, 'VALIDATION_FAILED');

  const huge = await api('POST', '/login', { raw: JSON.stringify({ email: 'x'.repeat(13 * 1024 * 1024) }) });
  assert.equal(huge.status, 413);
  assertStructuredError(huge, 'PAYLOAD_TOO_LARGE');

  const method = await api('PATCH', '/posts', { token: tok.author, body: {} });
  assert.equal(method.status, 405);
  assertStructuredError(method, 'METHOD_NOT_ALLOWED');

  const missing = await api('GET', '/admin/backdoor', { token: tok.admin });
  assert.equal(missing.status, 404);
  assertStructuredError(missing, 'NOT_FOUND');
});

test('raspunsurile nu scot niciodata hash-ul parolei sau secretul tokenurilor', async () => {
  const responses = [
    await api('GET', '/me', { token: tok.author }),
    await api('GET', '/users', { token: tok.admin }),
    await api('GET', `/users/${ids.author}/profile`, { token: tok.other }),
    await api('POST', '/login', { body: { email: 'ana@gmail.com', password: STRONG } }),
  ];
  for (const res of responses) {
    const text = JSON.stringify(res.body);
    assert.ok(!text.includes('passwordHash'), text.slice(0, 120));
    assert.ok(!text.includes('scrypt'), text.slice(0, 120));
    assert.ok(!text.includes(app.store.secret.toString('hex')));
  }
  // profilul public nu contine nici e-mailul
  assert.ok(!JSON.stringify(responses[2].body).includes('ana@gmail.com'));
});
