'use strict';

/**
 * Leaga telefonul (conectat prin adb: cablu SAU Wireless debugging) de serverul si trackerul
 * de pe calculator. Dupa asta, in aplicatie "127.0.0.1:3000" si "127.0.0.1:4000" ajung la calculator.
 *
 *   npm run telefon
 *
 * De rulat din nou dupa fiecare reconectare a telefonului.
 */

const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

const PORTS = [Number(process.env.PORT || 3000), Number(process.env.TRACKER_PORT || 4000)];

// adb: din SDK-ul Android Studio (Windows / macOS / Linux) sau din PATH
function findAdb() {
  const exe = process.platform === 'win32' ? 'adb.exe' : 'adb';
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT ||
    (process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'Android', 'Sdk')) ||
    (process.env.HOME && path.join(process.env.HOME, process.platform === 'darwin' ? 'Library/Android/sdk' : 'Android/Sdk'));
  const inSdk = sdk && path.join(sdk, 'platform-tools', exe);
  return inSdk && fs.existsSync(inSdk) ? inSdk : exe;
}

const adb = findAdb();
const run = (...args) => execFileSync(adb, args, { encoding: 'utf8' }).trim();

try {
  const devices = run('devices').split('\n').slice(1).filter((line) => /\tdevice$/.test(line));
  if (devices.length === 0) {
    console.error('Niciun telefon conectat. Verifica: cablul sau Wireless debugging, si "adb devices".');
    process.exit(1);
  }
  console.log(`Telefon: ${devices[0].split('\t')[0]}`);
  for (const port of PORTS) {
    run('reverse', `tcp:${port}`, `tcp:${port}`);
    console.log(`  127.0.0.1:${port} pe telefon -> portul ${port} de pe calculator`);
  }
  console.log('Gata. Serverul: 127.0.0.1:3000, trackerul: 127.0.0.1:4000.');
} catch (error) {
  console.error(`Nu am putut rula adb (${adb}): ${error.message.split('\n')[0]}`);
  console.error('Android Studio -> SDK Manager -> SDK Tools -> "Android SDK Platform-Tools" trebuie sa fie instalat.');
  process.exit(1);
}
