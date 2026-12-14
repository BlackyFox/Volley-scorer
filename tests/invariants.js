'use strict';
/*
 * Fuzzer : joue des matchs entiers avec des points, temps morts et
 * remplacements tires au sort, et verifie apres chaque action les regles qui
 * ne doivent JAMAIS etre violees. Les remplacements sont lus dans le HTML que
 * sheetSub() produit reellement : on ne teste que ce qu'un doigt peut taper.
 *
 * Les graines sont deterministes : une execution qui echoue en CI se rejoue
 * a l'identique en local.
 */
const { setupMatch, rng } = require('./harness');

const MATCHES = Number(process.env.VS_FUZZ_MATCHES || 400);

module.exports = function invariants(t) {
  const g = globalThis;
  const seen = {};              // on ne signale chaque type de violation qu'une fois
  let points = 0, undos = 0, tos = 0, subs = 0, libSwaps = 0, roundtrips = 0;

  function bad(tag, info) {
    if (seen[tag]) { seen[tag].n++; return; }
    seen[tag] = { n: 1, first: info };
  }

  function check(m) {
    const d = g.derive();
    const libs = (d.libRules && d.libRules.libs) || [];
    const p = d.positions || [];

    if (p.length === 6) {
      if (new Set(p).size !== 6) bad('deux fois le meme joueur sur le terrain', m);
      // Aucun des liberos declares ne doit passer devant ni servir.
      libs.forEach(lb => {
        if ([1, 2, 3].includes(p.indexOf(lb))) bad('libero en zone avant', m);
        if (d.serve === 'us' && p[0] === lb) bad('libero au service', m);
      });
      const surTerrain = libs.filter(lb => p.indexOf(lb) >= 0);
      if (surTerrain.length > 1) bad('deux liberos sur le terrain a la fois', m);
      if (surTerrain.length === 1 && d.libRules && surTerrain[0] !== d.libRules.lib) {
        bad('le libero de reserve est sur le terrain', m);
      }
      for (const id of p) if (!g.S.cfg.players.some(q => q.id === id)) bad('joueur inconnu sur le terrain', m);
    }
    if (!(d.rot >= 0 && d.rot <= 5)) bad('rotation hors de 0-5', Object.assign({ rot: d.rot }, m));
    if (d.us < 0 || d.them < 0) bad('score negatif', m);
    if (d.setsUs > 3 || d.setsThem > 3) bad('plus de 3 sets gagnes', m);
    if (d.sets.length > 5) bad('plus de 5 sets', m);
    if (d.matchOver && d.setsUs < 3 && d.setsThem < 3) bad('match clos sans 3 sets gagnes', m);

    for (const team of ['us', 'them']) {
      const left = d.toLeft && d.toLeft[team];
      if (left != null && left < 0) bad('temps morts restants negatifs', m);
      const used = d.toUsed && d.toUsed[team];
      if (used != null && used > g.S.cfg.toPerSet) bad('plus de temps morts que permis', m);
    }

    d.sets.forEach((s, i) => {
      const cible = (i === 4) ? 15 : 25;
      const hi = Math.max(s.us, s.them), lo = Math.min(s.us, s.them);
      if (hi < cible) bad('set clos sous le score cible', Object.assign({ set: i + 1, s }, m));
      if (hi - lo < 2) bad('set clos sans 2 points d ecart', Object.assign({ set: i + 1, s }, m));
      if (hi > cible && hi - lo > 2) bad('set prolonge au-dela du +2', Object.assign({ set: i + 1, s }, m));
    });

    g.setRecap(d).forEach(o => {
      if (o.dur != null && o.dur < 0) bad('duree de set negative', Object.assign({ set: o.no }, m));
      if (o.runUs < 0 || o.runThem < 0) bad('serie negative', Object.assign({ set: o.no }, m));
      if (o.runUs > o.us + 50 || o.runThem > o.them + 50) bad('serie plus longue que le score', Object.assign({ set: o.no }, m));
    });
  }

  /* La rotation est le coeur du jeu : on la verifie pas a pas. Elle n'avance
     que d'un cran, et seulement quand on reprend le service a l'adversaire. */
  function checkRotation(m, pt, rotAvant, posAvant) {
    const d = g.derive();
    const rows = d.rows;
    let last = null;
    for (let i = rows.length - 1; i >= 0; i--) if (rows[i].k === 'pt') { last = rows[i]; break; }
    if (!last || posAvant.length !== 6) return;
    const sideOut = (last.team === 'us' && last.served === 'them');
    const attendu = sideOut ? 1 : 0;
    const obtenu = (d.rot - rotAvant + 6) % 6;
    if (obtenu !== attendu) {
      bad(sideOut ? 'side-out sans rotation d un cran' : 'rotation alors qu on servait deja',
          { match: m, point: pt, attendu, obtenu });
      return;
    }
    // last.lib signale une bascule du libero sur ce point : la compo change alors
    // pour une raison legitime autre que la rotation, l'egalite stricte ne tient pas.
    if (!last.lib && d.positions && d.positions.length === 6) {
      const ok = d.positions.every((v, i) => v === posAvant[(i + attendu) % 6]);
      if (!ok) bad('compo incoherente avec la rotation', { match: m, point: pt, sideOut });
    }
  }

  function onePoint(rnd) {
    const d = g.derive();
    if (d.setOver || d.matchOver) return false;
    const r = rnd();
    if (r < 0.47) { g.scorePoint(rnd() < 0.25 ? 'our_error' : 'opp_point', null, Date.now()); return true; }
    if (r < 0.60) { g.scorePoint('opp_error', null, Date.now()); return true; }
    const libsNow = (d.libRules && d.libRules.libs) || [];
    const oc = (d.positions || []).filter(x => x != null && libsNow.indexOf(x) < 0);
    const pid = oc.length ? oc[Math.floor(rnd() * oc.length)] : null;
    if (pid && rnd() < 0.10 && g.canAce(d, pid)) { g.scorePoint('ace', pid, Date.now()); return true; }
    g.scorePoint(rnd() < 0.7 ? 'attack' : 'block', pid, Date.now());
    return true;
  }

  for (let m = 0; m < MATCHES; m++) {
    const rnd = rng(m * 7919 + 13);
    setupMatch({
      liberos: (m % 2 === 0) ? 2 : 1,     // la moitie des matchs avec deux liberos
      firstServe: rnd() < 0.5 ? 'us' : 'them',
      ourSide: rnd() < 0.5 ? 'left' : 'right',
      startServerId: [1, 2, 3, 4, 5, 6][Math.floor(rnd() * 6)]
    });

    let guard = 0;
    while (!g.derive().matchOver && guard++ < 1200) {
      if (g.derive().setOver) { g.nextSet(); continue; }

      if (rnd() < 0.014) {                       // temps mort
        g.startTO(rnd() < 0.5 ? 'us' : 'them');
        if (rnd() < 0.85) g.endTO();
        tos++; check({ match: m, apres: 'temps mort' });
      }

      if (rnd() < 0.010) {                       // bascule de libero, via les boutons reels
        g.S.subOut = null;
        const hl = g.sheetSub(g.derive());
        const sel = [...hl.matchAll(/data-a="libsel" data-id="(\d+)"/g)].map(x => Number(x[1]));
        if (sel.length > 1) {
          g.push({ k: 'lib', id: sel[Math.floor(rnd() * sel.length)] });
          libSwaps++; check({ match: m, apres: 'bascule libero' });
        }
      }

      if (rnd() < 0.014) {                       // remplacement, via les boutons reels
        g.S.subOut = null;
        const h1 = g.sheetSub(g.derive());
        const outs = [...h1.matchAll(/data-a="subout" data-id="(\d+)"([^>]*)/g)]
          .filter(x => !x[2].includes('disabled')).map(x => Number(x[1]));
        if (outs.length) {
          const out = outs[Math.floor(rnd() * outs.length)];
          g.S.subOut = out;
          const ins = [...g.sheetSub(g.derive()).matchAll(/data-a="subin" data-id="(\d+)"/g)].map(x => Number(x[1]));
          g.S.subOut = null;
          if (ins.length) {
            g.push({ k: 'sub', out, in: ins[Math.floor(rnd() * ins.length)] });
            subs++; check({ match: m, apres: 'remplacement' });
          }
        }
      }

      if (rnd() < 0.05) {                        // annulation : l'etat doit revenir a l'identique
        const avant = JSON.stringify(g.derive());
        if (onePoint(rnd)) {
          g.undo();
          if (JSON.stringify(g.derive()) !== avant) bad('annulation non exacte', { match: m, point: points });
          undos++;
        }
        continue;
      }

      const rotAvant = g.derive().rot;
      const posAvant = (g.derive().positions || []).slice();
      if (!onePoint(rnd)) break;
      points++;
      check({ match: m, point: points });
      checkRotation(m, points, rotAvant, posAvant);
    }

    if (m % 40 === 0) {                          // aller-retour JSON
      const avant = JSON.stringify(g.derive());
      const id = g.S.id;
      try {
        g.importJsonText(g.buildJSON(g.derive()));
        if (JSON.stringify(g.derive()) !== avant) bad('aller-retour JSON non identique', { match: m });
        roundtrips++;
      } catch (e) {
        bad('import JSON en erreur', { match: m, err: String(e).slice(0, 90) });
      }
      g.S.id = id;
    }
  }

  const tags = Object.keys(seen);
  t.ok(tags.length === 0, `fuzzer : ${MATCHES} matchs, ${points} points, ${undos} annulations, ` +
       `${tos} temps morts, ${subs} remplacements, ${libSwaps} bascules de libero, ${roundtrips} allers-retours JSON`,
       tags.map(k => `${k} (x${seen[k].n}) ex. ${JSON.stringify(seen[k].first)}`).join('\n      '));
};
