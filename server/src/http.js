'use strict';

/**
 * Codul de eroare masinii, trimis langa mesajul pentru om in orice raspuns de eroare:
 *   { "error": "VALIDATION_FAILED", "message": "Titlul poate avea cel mult 120 de caractere." }
 * Aplicatia afiseaza "message"; "error" e stabil (nu se traduce), bun pentru clienti si teste.
 */
const ERROR_CODES = {
  400: 'VALIDATION_FAILED',
  401: 'UNAUTHENTICATED',
  403: 'FORBIDDEN',
  404: 'NOT_FOUND',
  405: 'METHOD_NOT_ALLOWED',
  409: 'CONFLICT',
  410: 'GONE',
  413: 'PAYLOAD_TOO_LARGE',
  415: 'UNSUPPORTED_MEDIA_TYPE',
  429: 'TOO_MANY_REQUESTS',
  500: 'INTERNAL_ERROR',
};

function errorCode(status) {
  return ERROR_CODES[status] || (status >= 500 ? 'INTERNAL_ERROR' : 'REQUEST_FAILED');
}

/** Eroare cu cod HTTP si mesaj pentru utilizator (afisat ca atare in aplicatie). */
class ApiError extends Error {
  constructor(status, message, extra = {}) {
    super(message);
    this.status = status;
    this.extra = extra;
  }
}

/**
 * Router minimal: rute de forma "GET /post/:id". Fiecare handler primeste
 * { req, params, body, user } si intoarce { status, body } (sau arunca ApiError).
 */
class Router {
  constructor() {
    this.routes = [];
  }

  add(method, pattern, handler, { auth = false, raw = false } = {}) {
    const keys = [];
    const regex = new RegExp(
      '^' +
        pattern.replace(/:([a-zA-Z]+)/g, (_, key) => {
          keys.push(key);
          return '([^/]+)';
        }) +
        '/?$',
    );
    // raw = corpul NU e JSON (ex. o poza); handler-ul il citeste cu readRawBody
    this.routes.push({ method, regex, keys, handler, auth, raw });
  }

  match(method, pathname) {
    let pathMatched = false;
    for (const route of this.routes) {
      const m = route.regex.exec(pathname);
      if (!m) continue;
      pathMatched = true;
      if (route.method !== method) continue;
      const params = {};
      route.keys.forEach((key, i) => (params[key] = decodeURIComponent(m[i + 1])));
      return { route, params };
    }
    return { route: null, pathMatched };
  }
}

/** Citeste corpul cererii ca octeti (ex. o poza JPEG), cu limita de marime. */
function readRawBody(req, maxBytes) {
  return new Promise((resolve, reject) => {
    const tooBig = () => new ApiError(413, 'Poza este prea mare. Alegeți o poză mai mică.');
    // marimea declarata: refuzam imediat, dar citim (si aruncam) restul, ca raspunsul 413 sa ajunga
    if (Number(req.headers['content-length']) > maxBytes) {
      req.resume();
      reject(tooBig());
      return;
    }
    const chunks = [];
    let size = 0;
    let rejected = false;
    req.on('data', (chunk) => {
      if (rejected) return;
      size += chunk.length;
      if (size > maxBytes) {
        rejected = true;
        chunks.length = 0;
        reject(tooBig());
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (!rejected) resolve(Buffer.concat(chunks));
    });
    req.on('error', reject);
  });
}

/** Citeste corpul JSON al cererii, cu limita de marime. */
function readJsonBody(req, maxBytes) {
  return new Promise((resolve, reject) => {
    const tooBig = () => new ApiError(413, 'Datele trimise sunt prea mari (de exemplu, o poză prea mare).');
    // ca la poze: refuzam dupa marimea declarata, dar citim (si aruncam) restul, ca raspunsul
    // 413 structurat sa ajunga la client in loc de o conexiune inchisa brusc
    if (Number(req.headers['content-length']) > maxBytes) {
      req.resume();
      reject(tooBig());
      return;
    }
    const chunks = [];
    let size = 0;
    let rejected = false;
    req.on('data', (chunk) => {
      size += chunk.length;
      if (rejected) {
        // clientul tot trimite mult peste limita: nu mai citim la nesfarsit
        if (size > maxBytes * 2) req.destroy();
        return;
      }
      if (size > maxBytes) {
        rejected = true;
        chunks.length = 0;
        reject(tooBig());
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (rejected) return;
      // corpul exact, ca text: cererile semnate de tracker se verifica peste aceiasi octeti
      req.rawBody = Buffer.concat(chunks);
      if (size === 0) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(new ApiError(400, 'Cererea nu conține un JSON valid.'));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, body, headers = {}) {
  if (status === 204) {
    res.writeHead(204, headers);
    res.end();
    return;
  }
  const payload = JSON.stringify(body);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(payload),
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    ...headers,
  });
  res.end(payload);
}

function bearerToken(req) {
  const header = req.headers.authorization || '';
  const match = /^Bearer\s+(.+)$/i.exec(header);
  return match ? match[1].trim() : null;
}

module.exports = {
  errorCode,
  readRawBody, ApiError, Router, readJsonBody, sendJson, bearerToken };
