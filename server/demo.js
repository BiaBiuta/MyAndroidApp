'use strict';

/**
 * Pornire usoara pentru demo: SERVERUL si TRACKERUL intr-un singur terminal.
 *
 *   npm run demo
 *
 * Fata de varianta cu 2 terminale (npm start + node device/tracker.js):
 *  - trackerul intra SINGUR in modul de asociere si il redeschide cat timp nu e asociat
 *    (nu mai trebuie apasat "p" la momentul potrivit);
 *  - codul de 6 cifre apare aici, intr-un chenar, cand aplicatia incepe asocierea.
 *
 * Comenzi (scrii litera + Enter):  p = asociere din nou   s = stare   r = resetare tracker   q = iesire
 *
 * Telefon conectat prin adb (cablu sau Wi-Fi): o singura data dupa fiecare conectare
 *   adb reverse tcp:3000 tcp:3000
 *   adb reverse tcp:4000 tcp:4000
 * apoi in aplicatie, la "Asociaza un tracker", adresa 127.0.0.1:4000 (e pusa implicit).
 */

const readline = require('node:readline');
const config = require('./src/config');
const { createApp } = require('./src/app');
const { createTracker } = require('./device/tracker');

const TRACKER_PORT = Number(process.env.TRACKER_PORT || 4000);
const REOPEN_EVERY_MS = 60 * 1000;

async function main() {
  // 1. serverul
  const app = createApp();
  await new Promise((resolve) => app.server.listen(config.port, config.host, resolve));
  console.log(`Serverul WanderLog ruleaza pe portul ${config.port}`);

  // 2. trackerul, legat de acest server
  const tracker = createTracker({
    port: TRACKER_PORT,
    serverUrl: `http://localhost:${config.port}`,
    log: (...args) => console.log('[tracker]', ...args),
  });
  await tracker.start();

  // 3. modul de asociere pornit automat (si redeschis cat timp trackerul nu e asociat)
  // redeschis doar cand s-a inchis (o asociere in curs nu e intrerupta) si fara mesaje repetate
  const keepPairingOpen = () => {
    if (!tracker.state.pairing && !tracker.pairingOpen) tracker.openPairing({ quiet: true });
  };
  tracker.openPairing();
  const timer = setInterval(keepPairingOpen, REOPEN_EVERY_MS);

  console.log('');
  console.log('  Pe telefon (adb prin cablu sau Wi-Fi), o singura data dupa conectare:');
  console.log(`    adb reverse tcp:${config.port} tcp:${config.port}`);
  console.log(`    adb reverse tcp:${TRACKER_PORT} tcp:${TRACKER_PORT}`);
  console.log(`  In aplicatie: Trackere -> Asociaza un tracker -> adresa 127.0.0.1:${TRACKER_PORT}`);
  console.log(`  (pe emulator: 10.0.2.2:${TRACKER_PORT})`);
  console.log('  Comenzi: p = asociere din nou, s = stare, r = resetare tracker, q = iesire');
  console.log('');

  const stop = async () => {
    clearInterval(timer);
    await tracker.stop().catch(() => {});
    await app.close().catch(() => {});
    process.exit(0);
  };

  const rl = readline.createInterface({ input: process.stdin });
  rl.on('line', (line) => {
    const command = line.trim().toLowerCase();
    if (command === 'p') tracker.openPairing();
    else if (command === 's') {
      console.log(`[tracker] id ${tracker.deviceId}, firmware ${tracker.state.firmware}, ` +
        `${tracker.state.pairing ? 'ASOCIAT' : 'neasociat'}${tracker.state.revoked ? ', REVOCAT' : ''}`);
    } else if (command === 'r') {
      tracker.reset();
      tracker.openPairing();
    } else if (command === 'q') stop();
    else if (command) console.log('Comenzi: p = asociere, s = stare, r = resetare, q = iesire');
  });

  for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, stop);
}

main().catch((error) => {
  if (error.code === 'EADDRINUSE') {
    console.error(`Portul ${error.port} e deja ocupat: opreste serverul / trackerul pornit inainte (Ctrl+C in fereastra lui).`);
  } else {
    console.error(error);
  }
  process.exit(1);
});
