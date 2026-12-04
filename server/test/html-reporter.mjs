// Reporter pentru `node --test` care scrie un raport HTML (fara dependinte):
//   - sus: cate teste au trecut / au picat;
//   - tabelul rol x operatie din security.test.js (verde = permis, gri = refuzat corect);
//   - lista tuturor testelor, cu eroarea pentru cele care au picat.
//
// Folosire (din folderul server):
//   npm run test:report        -> scrie test-report.html si afiseaza testele si in terminal

const LABELS = ['Operație', 'fără token', 'vizitator', 'autorul', 'alt user', 'admin', 'blocat'];

const escape = (text) =>
  String(text).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);

function fileOf(data) {
  const file = data.file || '';
  return file.split(/[\\/]/).pop() || 'alte teste';
}

function cell(text) {
  const status = Number(String(text).replace(/[^\d]/g, ''));
  if (!status) return `<td>${escape(text)}</td>`;
  const allowed = status < 300;
  return `<td class="${allowed ? 'allow' : 'deny'}" title="HTTP ${status}">${allowed ? 'permis' : 'refuzat'}<small>${status}</small></td>`;
}

function render({ tests, matrix, startedAt }) {
  const failed = tests.filter((t) => !t.ok);
  const byFile = new Map();
  for (const t of tests) {
    if (!byFile.has(t.file)) byFile.set(t.file, []);
    byFile.get(t.file).push(t);
  }
  const duration = ((Date.now() - startedAt) / 1000).toFixed(1);

  const matrixHtml = matrix.length
    ? `<section>
  <h2>Autorizare: fiecare rol încearcă fiecare operație</h2>
  <p class="hint">Fiecare celulă e rezultatul real al serverului. <b>Permis</b> sau <b>refuzat</b>, ambele sunt conforme cu regulile (altfel testul ar fi picat, mai jos).</p>
  <div class="scroll"><table class="matrix">
    <thead><tr>${LABELS.map((l) => `<th>${escape(l)}</th>`).join('')}</tr></thead>
    <tbody>${matrix
      .map((row) => `<tr><th>${escape(row[0])}</th>${row.slice(1).map(cell).join('')}</tr>`)
      .join('')}</tbody>
  </table></div>
</section>`
    : '';

  const listHtml = [...byFile.entries()]
    .map(
      ([file, list]) => `<section>
  <h2>${escape(file)} <span class="count">${list.filter((t) => t.ok).length}/${list.length}</span></h2>
  <ul class="tests">${list
    .map(
      (t) => `<li class="${t.ok ? 'pass' : 'fail'}"><span class="mark">${t.ok ? '✓' : '✗'}</span>
      <span class="name">${escape(t.name)}</span><span class="ms">${t.ms} ms</span>
      ${t.ok ? '' : `<pre>${escape(t.error)}</pre>`}</li>`,
    )
    .join('')}</ul>
</section>`,
    )
    .join('');

  return `<!doctype html>
<html lang="ro"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>WanderLog – raport teste</title>
<style>
  :root { --bg:#f6f7f9; --card:#fff; --ink:#1b1f24; --muted:#5d6670; --ok:#1a7f37; --okbg:#e6f4ea; --bad:#c62828; --badbg:#fdecea; --deny:#eef0f3; --line:#dfe3e8; }
  @media (prefers-color-scheme: dark) { :root { --bg:#14171a; --card:#1d2125; --ink:#e8eaed; --muted:#9aa3ad; --ok:#5fcf80; --okbg:#173322; --bad:#ff8a80; --badbg:#3a1c1c; --deny:#262b30; --line:#30363d; } }
  * { box-sizing:border-box } body { margin:0; font:15px/1.5 system-ui, -apple-system, "Segoe UI", sans-serif; background:var(--bg); color:var(--ink); }
  main { max-width:1100px; margin:0 auto; padding:24px 16px 48px; }
  h1 { margin:0 0 4px; font-size:24px } .sub { color:var(--muted); margin:0 0 20px }
  .summary { display:flex; gap:12px; flex-wrap:wrap; margin-bottom:24px }
  .pill { background:var(--card); border:1px solid var(--line); border-radius:12px; padding:12px 16px; min-width:120px }
  .pill b { display:block; font-size:26px } .pill.ok b { color:var(--ok) } .pill.bad b { color:var(--bad) }
  section { background:var(--card); border:1px solid var(--line); border-radius:14px; padding:16px; margin-bottom:16px }
  h2 { font-size:17px; margin:0 0 10px } .count { color:var(--muted); font-weight:400; font-size:14px }
  .hint { color:var(--muted); margin:0 0 12px; font-size:14px }
  .scroll { overflow-x:auto } table { border-collapse:collapse; width:100%; min-width:640px }
  th, td { border-bottom:1px solid var(--line); padding:8px 10px; text-align:center; font-size:14px }
  tbody th { text-align:left; font-weight:500 } thead th { color:var(--muted); font-weight:600 }
  td.allow { background:var(--okbg); color:var(--ok); font-weight:600 } td.deny { background:var(--deny); color:var(--muted) }
  td small { display:block; font-size:11px; opacity:.8; font-weight:400 }
  ul.tests { list-style:none; margin:0; padding:0 } ul.tests li { padding:7px 4px; border-bottom:1px solid var(--line); display:flex; flex-wrap:wrap; gap:8px; align-items:baseline }
  .mark { font-weight:700; width:18px } li.pass .mark { color:var(--ok) } li.fail { background:var(--badbg) } li.fail .mark { color:var(--bad) }
  .name { flex:1; min-width:200px } .ms { color:var(--muted); font-size:12px }
  pre { flex-basis:100%; margin:4px 0 0 26px; white-space:pre-wrap; font-size:12px; color:var(--bad) }
</style></head>
<body><main>
  <h1>WanderLog – raport teste server</h1>
  <p class="sub">${new Date(startedAt).toLocaleString('ro-RO')} · ${duration} s</p>
  <div class="summary">
    <div class="pill"><b>${tests.length}</b>teste</div>
    <div class="pill ok"><b>${tests.length - failed.length}</b>au trecut</div>
    <div class="pill ${failed.length ? 'bad' : ''}"><b>${failed.length}</b>au picat</div>
  </div>
  ${matrixHtml}
  ${listHtml}
</main></body></html>
`;
}

export default async function* htmlReporter(source) {
  const tests = [];
  const matrix = [];
  const startedAt = Date.now();
  for await (const event of source) {
    const { type, data } = event;
    if ((type === 'test:pass' || type === 'test:fail') && data.nesting === 0 && data.details?.type !== 'suite') {
      const error = data.details?.error;
      tests.push({
        file: fileOf(data),
        name: data.name,
        ok: type === 'test:pass',
        ms: Math.round(data.details?.duration_ms ?? 0),
        error: error ? String(error.cause?.message || error.message || error) : '',
      });
    } else if (type === 'test:diagnostic' && /^\|/.test(data.message) && !/^\| Operație/.test(data.message)) {
      // randurile tabelului din testul "raport" (security.test.js)
      matrix.push(data.message.split('|').slice(1, -1).map((s) => s.trim()));
    }
  }
  yield render({ tests, matrix, startedAt });
}
