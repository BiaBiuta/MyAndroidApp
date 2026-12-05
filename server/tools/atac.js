'use strict';

/**
 * Demo "password spraying" impotriva serverului PORNIT (npm start / npm run demo):
 * aceeasi parola banala incercata pe multe conturi, cate o data pe fiecare.
 *
 *   npm run atac             (implicit 22 de incercari pe http://127.0.0.1:3000)
 *   npm run atac -- 30       (alt numar de incercari)
 *
 * Rezultat asteptat: 401 (parola gresita) pana la limita, apoi 429 (IP blocat).
 * In aplicatie: Administrare -> IP-uri arata 127.0.0.1 blocat.
 * Atentie: cat timp IP-ul e blocat, nici telefonul conectat prin adb reverse nu se poate loga (tot 127.0.0.1).
 */

const SERVER = process.env.SERVER || `http://127.0.0.1:${process.env.PORT || 3000}`;
const COUNT = Number(process.argv[2] || 22);
const GUESS = 'Parola#12345';

async function main() {
  console.log(`Atac pe ${SERVER}: parola "${GUESS}" pe ${COUNT} conturi diferite\n`);
  for (let i = 1; i <= COUNT; i++) {
    const email = `victima${i}@example.com`;
    const res = await fetch(`${SERVER}/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password: GUESS }),
    });
    const verdict = res.status === 429
      ? `BLOCAT (asteapta ${res.headers.get('retry-after')} s)`
      : res.status === 401 ? 'parola gresita' : '';
    console.log(`incercarea ${String(i).padStart(2)}  ${email.padEnd(24)} -> ${res.status} ${verdict}`);
  }
}

main().catch((error) => {
  console.error(`Serverul nu raspunde la ${SERVER}. E pornit (npm start / npm run demo)? (${error.cause?.code || error.message})`);
  process.exit(1);
});
