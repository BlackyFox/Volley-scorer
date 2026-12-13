'use strict';
/* Lanceur : node tests/run.js  — aucune dependance, aucun npm install.
   Sort en code 1 des qu'un test echoue, pour que la CI le voie. */
const { loadEngine, APP_HTML } = require('./harness');

function makeT() {
  const fails = [];
  let count = 0;
  const same = (a, b) => Object.is(a, b) || JSON.stringify(a) === JSON.stringify(b);
  return {
    get count() { return count; },
    get fails() { return fails; },
    ok(cond, label, detail) { count++; if (!cond) fails.push({ label, detail }); },
    eq(actual, expected, label) {
      count++;
      if (!same(actual, expected)) {
        fails.push({ label, detail: `attendu ${JSON.stringify(expected)}, obtenu ${JSON.stringify(actual)}` });
      }
    }
  };
}

const suites = [
  ['Tests cibles', require('./units')],
  ['Invariants (fuzzer)', require('./invariants')]
];

console.log('Moteur : ' + APP_HTML);
loadEngine();
console.log('');

let total = 0, failed = 0;
for (const [name, fn] of suites) {
  const t = makeT();
  const started = Date.now();
  fn(t);
  total += t.count; failed += t.fails.length;
  const ms = Date.now() - started;
  const mark = t.fails.length ? 'ECHEC' : 'ok   ';
  console.log(`${mark}  ${name}  —  ${t.count - t.fails.length}/${t.count} en ${ms} ms`);
  for (const f of t.fails) {
    console.log(`         ${f.label}`);
    if (f.detail) console.log(`      ${f.detail}`);
  }
}

console.log('');
if (failed) { console.log(`${failed} echec(s) sur ${total} verifications.`); process.exit(1); }
console.log(`Tout passe : ${total} verifications.`);
