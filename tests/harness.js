'use strict';
/*
 * Charge le moteur de jeu de app.html dans Node, avec juste assez de DOM
 * pour qu'il s'execute. Aucune dependance : `node tests/run.js` suffit.
 *
 * Le moteur n'est pas recopie ici : il est extrait du fichier reel a chaque
 * execution. Un test ne peut donc pas passer sur une copie perimee.
 */
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const APP_HTML = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'app.html');

function el() {
  return {
    value: '', innerHTML: '', textContent: '', hidden: false,
    dataset: {}, style: { setProperty() {} },
    classList: { contains: () => false, add() {}, remove() {}, toggle() {} },
    addEventListener() {}, removeEventListener() {}, click() {}, focus() {},
    appendChild() {}, remove() {}, scrollIntoView() {},
    closest: () => null, querySelector: () => null, querySelectorAll: () => [],
    getBoundingClientRect: () => ({ top: 0, left: 0, width: 0, height: 0 })
  };
}

function installDom() {
  const store = Object.create(null);
  globalThis.localStorage = {
    getItem: k => (k in store ? store[k] : null),
    setItem: (k, v) => { store[k] = String(v); },
    removeItem: k => { delete store[k]; },
    clear: () => { for (const k of Object.keys(store)) delete store[k]; },
    key: i => Object.keys(store)[i] ?? null,
    get length() { return Object.keys(store).length; }
  };

  const app = el();
  globalThis.document = {
    getElementById: id => (id === 'app' ? app : el()),
    createElement: el,
    querySelector: () => null,
    querySelectorAll: () => [],
    addEventListener() {},
    body: { appendChild() {}, classList: { add() {}, remove() {} } },
    documentElement: { style: { setProperty() {} } }
  };
  globalThis.window = {};
  globalThis.setInterval = () => 0;
  globalThis.clearInterval = () => {};
  globalThis.setTimeout = () => 0;
  globalThis.clearTimeout = () => {};
  globalThis.requestAnimationFrame = () => 0;
  globalThis.alert = () => {};
  // navigator est non inscriptible dans Node : il faut le redefinir
  Object.defineProperty(globalThis, 'navigator', {
    value: {}, writable: true, configurable: true
  });
  return app;
}

function loadEngine() {
  const html = fs.readFileSync(APP_HTML, 'utf8');
  const blocks = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(m => m[1]);
  if (!blocks.length) throw new Error('Aucun bloc <script> dans ' + APP_HTML);
  const appEl = installDom();
  vm.runInThisContext(blocks.join('\n;\n'), { filename: 'app.html' });
  return { g: globalThis, appEl, blocks: blocks.length };
}

/* Une equipe de depart utilisable par tous les tests.
   7 titulaires + libero + 2 remplacants, pour pouvoir tester les changements. */
function setupMatch(opts) {
  const o = opts || {};
  const g = globalThis;
  g.newMatch(null);
  g.S.cfg.team = o.team || 'Nous';
  g.S.cfg.opp = o.opp || 'Eux';
  g.S.cfg.players = [
    { id: 1, num: '4',  name: 'Central1', role: 'C' },
    { id: 2, num: '7',  name: 'Pointu',   role: 'PO' },
    { id: 3, num: '1',  name: 'Passeur',  role: 'P' },
    { id: 4, num: '9',  name: 'Central2', role: 'C' },
    { id: 5, num: '11', name: 'Recept1',  role: 'R4' },
    { id: 6, num: '5',  name: 'Recept2',  role: 'R4' },
    { id: 7, num: '12', name: 'Libero',   role: 'L' },
    { id: 8, num: '3',  name: 'Banc1',    role: 'R4' },
    { id: 9, num: '2',  name: 'Banc2',    role: 'R4' }
  ];
  // La regle autorise deux liberos sur la feuille, un seul en jeu.
  if (o.liberos === 2) g.S.cfg.players.push({ id: 10, num: '14', name: 'Libero2', role: 'L' });
  g.S.cfg.firstServe = o.firstServe || 'us';
  g.S.cfg.ourSide = o.ourSide || 'left';
  g.S.cfg.startServerId = o.startServerId || 1;
  g.S.cfg.liberoAuto = o.liberoAuto !== false;
  g.S.nextId = 11;
  g.normalizeCfg();
  g.S.events = [];
  g.push(g.makeSetEvent(o.t0 || Date.parse('2026-01-01T20:00:00Z'), g.S.cfg.firstServe, false));
}

/* Generateur reproductible : une execution qui echoue en CI se rejoue a l'identique. */
function rng(seed) {
  let s = seed >>> 0;
  return () => { s = (s * 1103515245 + 12345) & 0x7fffffff; return s / 0x7fffffff; };
}

module.exports = { loadEngine, setupMatch, rng, APP_HTML };
