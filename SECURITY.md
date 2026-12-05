# WanderLog – Securitate

Măsuri din lista „Bonus Security Feature Ideas”: **Secure logging** (App Hardening) și **teste automate de securitate + validare pe server** (Security Testing, Network Security). Pentru fiecare: atacul, apărarea, unde e în cod și cum se demonstrează.

## Secure logging

### Atacul
Logcat-ul se poate citi cu `adb logcat` de pe orice PC la care e conectat telefonul. Apare și în rapoartele de eroare (bug reports), iar pe telefoanele vechi sau cu root îl pot citi alte aplicații. Înainte, WanderLog scria acolo:

| Ce | Unde |
|---|---|
| coordonatele GPS ale utilizatorului | `maps/LocationMonitor.kt`, `maps/MyLocation.kt`, `maps/MyLocationViewModel.kt` |
| postări întregi (titlu, text, loc, coordonate) primite pe WebSocket | `todo/data/remote/PostWsClient.kt`, `todo/data/PostRepository.kt` |
| e-mailurile utilizatorilor, la administrare | `auth/data/RoleRepository.kt` |

### Apărarea
- **`core/logging/LogRedactor.kt`** curăță fiecare mesaj înainte să ajungă în logcat. Ascunde tokenurile JWT și `Bearer …`, tokenurile locale `local-…`, parolele și hash-urile, cheile de asociere, conținutul postărilor (titlu, text, loc, poze), coordonatele și pozele Base64. Din e-mail rămân doar prima literă și domeniul: `b***@gmail.com`.
- **`core/logging/SafeLog.kt`** e singurul loc din aplicație care scrie în logcat. Toate cele 109 apeluri `Log.d` / `Log.w` din 33 de fișiere au fost înlocuite cu `SafeLog`.
  - În **release**, mesajele de depanare (`d`, `i`) nu se mai scriu deloc. La erori apare doar tipul excepției, nu și mesajul ei.
  - Tag-urile au prefixul `WL/`, ca logurile aplicației să se filtreze ușor.
- Cele două loguri care scriau postări întregi (`PostWsClient`, `PostRepository`) scriu acum doar tipul evenimentului, id-ul și dimensiunea.

### Dovada
- Testul unitar `app/src/test/.../core/logging/LogRedactorTest.kt` (8 teste) folosește exact mesajele de mai sus: JWT, parole, e-mail, GPS, WebSocket, Base64.
- **Demo** (build de debug, telefonul conectat prin cablu): Android Studio → fereastra **Logcat** → filtrul `tag:WL/Demo`. În aplicație: **Profil → cardul „Demo securitate: loguri”** (există doar în debug).
  1. **Atacul:** comutatorul „Ascunde datele sensibile” **oprit** → „Scrie în log date de test”. În Logcat apar e-mailul, tokenul de sesiune, coordonatele, textul unei postări și parolele.
  2. **Apărarea:** comutatorul **pornit** → același buton. Apar `b***@gmail.com`, `Bearer [token ascuns]`, `[locație ascunsă]`, `"title":[ascuns]`, `"newPassword":[ascuns]`.
  3. În release cardul nu există, iar curățarea nu poate fi oprită (`SafeLog.redactionEnabled`).

## Secure backup export (seiful)

### Atacul
Postările private stau doar pe telefon. Dacă telefonul se pierde sau se strică, se pierd și ele. Un backup obișnuit (o copie a pozelor sau un fișier text) ar putea fi însă citit de oricine îl găsește: în Downloads, pe Drive, pe un stick.

### Apărarea
În seif, două butoane sus: **Exportă** și **Importă**.
- **Export:** alegi o parolă (de două ori) și locul unde salvezi. Postările private, cu tot cu poze, devin un fișier `.wlbackup` **criptat**.
- **Import:** alegi fișierul și scrii parola. Postările revin în seif, criptate din nou cu cheia acestui telefon.

Cum e criptat (`todo/data/backup/VaultBackup.kt`):
1. din parolă se obține o cheie **AES-256** cu **PBKDF2** (310.000 de repetări, salt aleator), deci ghicirea parolei e foarte lentă;
2. datele se criptează cu **AES-GCM**, care adaugă o etichetă de verificare: **parola greșită** sau **un singur octet modificat** în fișier sunt refuzate, și nu se importă nimic;
3. antetul fișierului (salt, IV, număr de repetări) e și el verificat, iar un antet falsificat cu repetări uriașe e refuzat înainte să blocheze telefonul;
4. salt și IV noi la fiecare export: același seif exportat de două ori dă două fișiere complet diferite.

Unde e în cod:
- `PostRepository.exportVault()` / `importVault()`: postările private → JSON → criptat, și invers;
- `PrivatePostsViewModel.exportVault()` / `importVault()`: scrierea și citirea fișierului ales;
- `PrivatePostsScreen.kt` + `VaultBackupViews.kt`: butoanele și dialogul de parolă.

Teste: `app/src/test/.../todo/data/backup/VaultBackupTest.kt` (9 teste): parolă corectă, nimic în clar, parolă greșită, octet modificat în date și în antet, fișier tăiat, fișier care nu e backup, antet cu repetări uriașe.

### Demo
1. Seif → **Exportă** → parolă → salvezi în Downloads.
2. Deschizi fișierul cu un editor de text (sau îl trimiți pe calculator): doar caractere fără sens, niciun titlu.
3. **Importă** cu o parolă greșită: „Parolă greșită sau fișier modificat. Nu s-a importat nimic.”
4. Modifici un caracter din fișier (de exemplu cu un editor hex pe calculator) și îl imporți cu parola corectă: același refuz.
5. Ștergi o postare privată, imporți fișierul original cu parola corectă: postarea revine.

## Limită de login pe adresa IP (password spraying)

**Atacul:** atacatorul nu insistă pe un singur cont, ci încearcă **aceeași parolă banală pe multe conturi**,
câte o dată pe fiecare. Limita pe cont (5 greșeli → blocare) nu îl oprește, pentru că fiecare cont vede o singură greșeală.

**Apărarea:** pe lângă limita pe cont, serverul numără greșelile **pe adresa IP, pentru toate conturile**:

| | Limita pe cont | Limita pe IP |
|---|---|---|
| Cheie | e-mailul | adresa IP a conexiunii |
| Prag | 5 greșeli | 20 de greșeli în 15 minute |
| Blocare | 30 s, apoi dublată (max 15 min) | 60 s, apoi dublată (max 30 min) |
| Login reușit | resetează contorul | **nu** resetează contorul (altfel atacatorul l-ar reseta intrând în propriul cont) |

- IP-ul e luat din conexiune (`req.socket.remoteAddress`), **nu** din antetul `X-Forwarded-For`, pe care îl poate scrie oricine.
- Cât timp IP-ul e blocat, nici parola corectă nu merge (429), deci atacatorul nu află dacă a ghicit.
- Cod: `server/src/security.js` (`LoginLimiter`, opțiunea `windowMs`), `server/src/app.js` (`POST /login`, `ipLimiter`), `server/src/config.js` (`loginIp`).
- Vizual: consola serverului afișează fiecare greșeală (`[securitate] login gresit de la IP 127.0.0.1: 3/20 greseli`) și blocarea.
  În aplicație, **Administrare → IP-uri** listează adresele, cu bara până la blocare, timpul rămas (actualizat la 3 s) și butonul **Deblochează**
  (`GET /login-attempts`, `POST /login-attempts/unblock`, doar ADMIN; cod: `todo/ui/myposts/LoginAttemptsTab.kt`).
- Demo: `npm run test:ip` (în `server/`) arată atacul pe 10 conturi: primele 4 primesc 401, restul 429. Arată și că fără limita pe IP toate cele 10 ghiciri ar fi permise.

## Teste automate de securitate și validare pe server

Fișierul `server/test/security.test.js` (33 de teste) rulează la fiecare `node --test` și verifică trei lucruri.

### 1. Matricea de autorizare (rol × operație)
Pentru fiecare operație importantă, șase „actori” o încearcă pe rând: fără token, vizitator anonim, autorul postării, alt utilizator, admin, cont blocat. Fiecare trebuie să primească exact codul așteptat:

| Operație | fără token | vizitator | autorul | alt user | admin | blocat |
|---|---|---|---|---|---|---|
| Citește feed-ul | 401 | ✓ | ✓ | ✓ | ✓ | 403 |
| Deschide ciorna altcuiva | 401 | 404 | ✓ | 404 | 404 | 403 |
| Publică o postare | 401 | 403 | ✓ | ✓ | 403 | 403 |
| Editează postarea autorului | 401 | 403 | ✓ | 403 | 403 | 403 |
| Șterge postarea autorului | 401 | 403 | ✓ | 403 | ✓ | 403 |
| Ascunde o postare (moderare) | 401 | 403 | 403 | 403 | ✓ | 403 |
| Apreciază / comentează | 401 | 403 | ✓ | ✓ | 403 | 403 |
| Editează comentariul altcuiva | 401 | 403 | 403 | ✓ (al lui) | 403 | 403 |
| Modifică călătoria altcuiva | 401 | 403 | ✓ | 404 | 403 | 403 |
| Asociază un tracker IoT | 401 | 403 | ✓* | ✓* | 403 | 403 |
| Statistici / utilizatori / roluri | 401 | 403 | 403 | 403 | ✓ | 403 |

\* trece de autorizare și ajunge la validarea cheii. 404 în loc de 403 la resursele altcuiva: serverul nu dezvăluie că ele există. Rulat cu `node --test test/security.test.js`, testul „raport” afișează tabelul obținut efectiv.

### 2. Tokenuri
- **expirat** (semnătură corectă, dar `exp` în trecut) → 401; un token valid 1 secundă merge, iar după 1,1 s nu mai merge;
- semnat cu **altă cheie**, **rol schimbat** în ADMIN în payload, **`alg: none`**, text oarecare → 401;
- **rolul se citește din baza de date**, nu din token: un utilizator promovat sau retrogradat are drepturile noi imediat, cu același token;
- după **logout**, o copie a tokenului nu mai funcționează.

### 3. Validare și atacuri (`server/src/app.js` → `validatePostInput`, rutele de autentificare)
| Atac | Ce face serverul |
|---|---|
| **Mass assignment**: `role:"ADMIN"`, `id`, `provider` la înregistrare; `user_id`, `hidden:false`, `like_count`, `created_at` la editare | Câmpurile protejate sunt ignorate: rolul rămâne USER, autorul se ia din token, postarea ascunsă rămâne ascunsă, contoarele sunt calculate de server |
| **Prototype pollution**: `"__proto__": {"role":"ADMIN"}` | Nu dă drepturi și nu modifică obiectele serverului |
| **Injecții**: e-mail cu `' OR '1'='1`, `"; DROP TABLE`, operatori NoSQL `{"$ne": null}` în loc de parolă | 400 `VALIDATION_FAILED`, niciun token |
| **Path traversal**: `/photos/..%2F..%2Fdb.json`, `photo_url: "/photos/../../db.json"`, galerie cu adrese externe | 400 / 404, niciun fișier de pe server |
| **Tipuri greșite / limite**: rating 9, `"abc"`, 2.5; stare necunoscută; dată negativă; texte prea lungi; obiecte în loc de text; prea multe poze | 400 cu mesaj clar pentru fiecare |
| **XSS**: titlu `<script>…</script>` | Textul se păstrează exact, dar iese doar ca JSON (`application/json; charset=utf-8` + `X-Content-Type-Options: nosniff`); aplicația îl afișează cu `Text()`, care nu execută HTML |
| **Corp invalid**: JSON stricat, corp de 13 MB, metodă greșită, rută inexistentă | 400 / 413 / 405 / 404 structurate |
| **Scurgeri de date** | Niciun răspuns nu conține `passwordHash` sau secretul tokenurilor; profilul public nu conține e-mailul |

### Testul din aplicație (Administrare → Teste)
Același test, rulat **de pe telefon împotriva serverului real**: `security/selftest/SecuritySelfTest.kt` (motorul) și `SecuritySelfTestPanel.kt` (ecranul). Doar adminul are acces.

Butonul „Rulează testele” face, în ~2 secunde:
1. creează conturi de test (autor, alt user, cont blocat, vizitator) și date de test;
2. încearcă 16 operații cu fiecare dintre cele 6 roluri și compară fiecare răspuns cu ce e corect;
3. trimite tokenuri falsificate (rol schimbat, `alg: none`, copiat după logout), verifică că rolul vine din baza de date și lansează atacurile de validare de mai jos;
4. face curat: șterge postările de test și blochează conturile de test (rămân în Utilizatori ca `selftest-…@wanderlog.test`).

Folosește un client HTTP separat, fără sesiunea adminului: fiecare cerere poartă exact tokenul actorului care o face. Rezultatul apare ca tabel colorat (verde = permis, gri = refuzat, roșu = altceva decât e corect) și ca listă de verificări. Tokenul expirat nu poate fi creat de pe telefon, pentru că cere cheia serverului; el e verificat în testele de pe server.

### 4. Erori structurate (`server/src/http.js` → `errorCode`)
Orice eroare are aceeași formă: un cod stabil pentru programe și un mesaj pentru om (cel afișat în aplicație):
```json
{ "error": "VALIDATION_FAILED", "message": "Titlul poate avea cel mult 120 de caractere." }
```
Coduri: `VALIDATION_FAILED` (400), `UNAUTHENTICATED` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `METHOD_NOT_ALLOWED` (405), `CONFLICT` (409), `GONE` (410), `PAYLOAD_TOO_LARGE` (413), `TOO_MANY_REQUESTS` (429), `INTERNAL_ERROR` (500).

**Problemă găsită de teste și reparată:** un corp JSON prea mare închidea brusc conexiunea (`req.destroy()`), iar clientul vedea doar „fetch failed”. Acum serverul răspunde cu `413 PAYLOAD_TOO_LARGE`, ca la poze.

### Demo
Raport vizual (HTML), cu tabelul colorat și toate testele serverului:
```
cd server
npm run test:report
```
Comanda afișează testele în terminal (✔ / ✖) și scrie `server/test-report.html`. Îl deschizi cu dublu-click, în browser. Doar testele de securitate, în terminal: `npm run test:security`.
Arăți tabelul din testul „raport” și testele de atac. Ca dovadă că testele chiar prind greșeli: în `server/src/app.js`, în `requireAdmin`, comentezi linia cu `throw`, rulezi din nou și testele de autorizare pentru statistici și utilizatori pică. Apoi readuci linia.
