'use strict';
/* Tests cibles : chaque cas verifie une regle precise, avec une valeur attendue
   calculee a la main. Complementaires du fuzzer, qui lui cherche des violations
   d'invariants sur des parties aleatoires. */
const { setupMatch } = require('./harness');

module.exports = function units(t) {
  const g = globalThis;

  // ---------- formatage ----------
  t.eq(g.fmtDur(0), '<1 min', 'fmtDur : duree nulle');
  t.eq(g.fmtDur(34 * 60000), '34 min', 'fmtDur : 34 minutes');
  t.eq(g.fmtDur(64 * 60000), '1 h 04', 'fmtDur : passage en heures');
  t.eq(g.fmtDur(null), null, 'fmtDur : null');

  t.eq(g.fmtBytes(512), '512 o', 'fmtBytes : octets');
  t.eq(g.fmtBytes(1024), '1 Ko', 'fmtBytes : kilo-octets');
  t.eq(g.fmtBytes(2411724), '2,3 Mo', 'fmtBytes : mega-octets');
  // isFinite(null) vaut true en JS : le garde-fou doit tester le type
  t.eq(g.fmtBytes(null), null, 'fmtBytes : null ne doit pas donner "null o"');
  t.eq(g.fmtBytes(NaN), null, 'fmtBytes : NaN');
  t.eq(g.fmtBytes(-5), null, 'fmtBytes : valeur negative');

  // ---------- numeros de maillot ----------
  setupMatch();
  g.S.cfg.players[0].num = '7';
  g.S.cfg.players[1].num = '7';
  t.eq(Object.keys(g.dupNums()).sort(), ['7'], 'dupNums : un doublon detecte');
  g.S.cfg.players[2].num = '7';
  t.eq(Object.keys(g.dupNums()).sort(), ['7'], 'dupNums : triple compte une fois');
  setupMatch();
  g.S.cfg.players[0].num = '';
  g.S.cfg.players[1].num = '';
  t.eq(Object.keys(g.dupNums()).length, 0, 'dupNums : deux numeros vides ne sont pas un doublon');
  setupMatch();
  g.S.cfg.players[0].num = ' 7';
  g.S.cfg.players[1].num = '7 ';
  t.eq(Object.keys(g.dupNums()), ['7'], 'dupNums : les espaces sont ignores');

  // ---------- trim a la normalisation ----------
  setupMatch();
  g.S.cfg.players[0].num = '  4  ';
  g.S.cfg.players[0].name = '  Jean Dupont  ';
  g.S.cfg.team = '  Les Aigles  ';
  g.normalizeCfg();
  t.eq(g.S.cfg.players[0].num, '4', 'normalizeCfg : numero trimme');
  t.eq(g.S.cfg.players[0].name, 'Jean Dupont', 'normalizeCfg : nom trimme, espace interne garde');
  t.eq(g.S.cfg.team, 'Les Aigles', 'normalizeCfg : nom d equipe trimme');

  // ---------- le libero ne peut pas entrer comme joueur de champ ----------
  setupMatch();
  let guard = 0;
  while ((g.derive().positions || []).includes(7) && guard++ < 40) {
    g.scorePoint('opp_point', null, Date.now());
  }
  t.ok(!(g.derive().positions || []).includes(7), 'libero : hors du terrain pour le test');
  g.S.subOut = 3;
  const entrants = [...g.sheetSub(g.derive()).matchAll(/data-a="subin" data-id="(\d+)"/g)].map(m => Number(m[1]));
  g.S.subOut = null;
  t.ok(!entrants.includes(7), 'libero : absent de la liste "qui entre"');
  t.ok(entrants.includes(8) || entrants.includes(9), 'libero : les vrais remplacants restent proposes');

  // ---------- second libero ----------
  setupMatch({ liberos: 2 });
  t.eq(g.liberoIds(), [7, 10], 'liberos : les deux sont retenus');
  t.eq(g.derive().libRules.lib, 7, 'liberos : le premier est en jeu par defaut');
  // un troisieme est retrograde plutot que refuse
  g.S.cfg.players.push({ id: 11, num: '15', name: 'Libero3', role: 'L' });
  g.normalizeCfg();
  t.eq(g.liberoIds(), [7, 10], 'liberos : un troisieme est retrograde');
  t.eq(g.pl(11).role, '', 'liberos : le troisieme perd son poste');

  setupMatch({ liberos: 2 });
  let gl = 0;
  while (!(g.derive().positions || []).includes(7) && gl++ < 40) g.scorePoint('opp_point', null, Date.now());
  const posAvantLib = g.derive().positions.slice();
  const slotLib = posAvantLib.indexOf(7);
  const couvert = g.derive().liberoFor;
  g.push({ k: 'lib', id: 10 });
  const posApresLib = g.derive().positions;
  t.eq(posApresLib.indexOf(10), slotLib, 'liberos : le remplacant prend exactement la place');
  t.ok(!posApresLib.includes(7), 'liberos : le sortant quitte le terrain');
  t.ok(posApresLib.every((v, i) => i === slotLib || v === posAvantLib[i]), 'liberos : le reste du terrain ne bouge pas');
  t.eq(g.derive().liberoFor, couvert, 'liberos : le central couvert est preserve');

  // aucun des deux ne doit pouvoir entrer comme joueur de champ
  g.S.subOut = 3;
  const insLib = [...g.sheetSub(g.derive()).matchAll(/data-a="subin" data-id="(\d+)"/g)].map(m => Number(m[1]));
  g.S.subOut = null;
  t.ok(!insLib.includes(7) && !insLib.includes(10), 'liberos : aucun des deux n est proposable a l entree');

  // le selecteur n apparait qu a partir de deux
  g.S.subOut = null;
  const swap2 = [...g.sheetSub(g.derive()).matchAll(/data-a="libsel" data-id="(\d+)"/g)].map(m => Number(m[1]));
  t.eq(swap2, [7, 10], 'liberos : le selecteur propose les deux');
  setupMatch({ liberos: 1 });
  g.S.subOut = null;
  const swap1 = [...g.sheetSub(g.derive()).matchAll(/data-a="libsel"/g)];
  t.eq(swap1.length, 0, 'liberos : pas de selecteur avec un seul libero');

  // le choix survit au changement de set
  setupMatch({ liberos: 2 });
  g.push({ k: 'lib', id: 10 });
  let gs = 0;
  while (!g.derive().setOver && gs++ < 400) g.scorePoint(gs % 3 ? 'attack' : 'opp_point', g.derive().positions[2], Date.now());
  g.nextSet();
  t.eq(g.derive().libRules.lib, 10, 'liberos : le choix persiste au set suivant');

  // ---------- ace reserve au joueur en P1 quand on sert ----------
  setupMatch();
  const d0 = g.derive();
  t.ok(g.canAce(d0, d0.positions[0]), 'ace : autorise pour le joueur en P1 au service');
  t.ok(!g.canAce(d0, d0.positions[3]), 'ace : refuse pour un joueur qui ne sert pas');

  // ---------- compteur de remplacements ----------
  setupMatch();
  t.eq(g.derive().subUsed, 0, 'remplacements : compteur a zero au depart');
  g.push({ k: 'sub', out: 3, in: 8 });
  g.push({ k: 'sub', out: 8, in: 9 });
  t.eq(g.derive().subUsed, 2, 'remplacements : deux comptes');
  t.eq(g.derive().subLeft, g.S.cfg.subPerSet - 2, 'remplacements : restants coherents');
  // la bascule automatique du libero n'est pas un remplacement au sens de la regle
  setupMatch();
  const before = g.derive().subUsed;
  for (let i = 0; i < 40; i++) g.scorePoint(i % 2 ? 'attack' : 'opp_point', i % 2 ? g.derive().positions[2] : null, Date.now());
  t.eq(g.derive().subUsed, before, 'remplacements : la bascule du libero ne consomme rien');

  // ---------- series et duree ----------
  setupMatch({ t0: Date.parse('2026-01-01T20:00:00Z') });
  let t1 = Date.parse('2026-01-01T20:00:00Z');
  // sequence choisie a la main : 3 nous, 4 eux, 1 nous, 2 eux, 6 nous, 3 eux, 7 nous
  const seq = 'UUUTTTTUTTUUUUUUTTTUUUUUUU';
  for (const ch of seq) {
    t1 += 30000;
    if (ch === 'U') g.scorePoint('attack', g.derive().positions[2], t1);
    else g.scorePoint('opp_point', null, t1);
  }
  const rec = g.setRecap(g.derive())[0];
  t.eq(rec.runUs, 7, 'series : plus longue suite pour nous');
  t.eq(rec.runThem, 4, 'series : plus longue suite pour eux');
  t.eq(g.fmtDur(rec.dur), '13 min', 'duree : 26 points a 30 s');
  t.eq(rec.done, false, 'duree : set encore en cours');

  // ---------- rotation : exactement un cran, et seulement au side-out ----------
  setupMatch({ firstServe: 'them' });
  let avantPos = g.derive().positions.slice(), avantRot = g.derive().rot;
  g.scorePoint('attack', g.derive().positions[2], Date.now());   // on gagne alors qu'ils servaient
  let apresPos = g.derive().positions;
  t.eq((g.derive().rot - avantRot + 6) % 6, 1, 'rotation : +1 au side-out');
  t.ok(apresPos.every((v, i) => v === avantPos[(i + 1) % 6]),
       'rotation : la compo avance d un seul cran dans le sens horaire');
  avantPos = g.derive().positions.slice(); avantRot = g.derive().rot;
  g.scorePoint('attack', g.derive().positions[2], Date.now());   // on gagne en servant
  t.eq((g.derive().rot - avantRot + 6) % 6, 0, 'rotation : aucune quand on servait deja');
  t.ok(g.derive().positions.every((v, i) => v === avantPos[i]),
       'rotation : compo inchangee quand on servait deja');

  // ---------- service alterne a chaque set, independamment du vainqueur ----------
  setupMatch({ firstServe: 'us' });
  t.eq(g.serveForSet(1), 'us', 'service : set 1');
  t.eq(g.serveForSet(2), 'them', 'service : set 2 alterne');
  t.eq(g.serveForSet(3), 'us', 'service : set 3 alterne');

  // ---------- changement de cote a chaque set ----------
  setupMatch({ ourSide: 'left' });
  t.eq(g.sideForSet(1), 'left', 'cote : set 1');
  t.eq(g.sideForSet(2), 'right', 'cote : set 2 inverse');
  t.eq(g.sideForSet(3), 'left', 'cote : set 3 inverse');

  // ---------- aller-retour JSON ----------
  setupMatch();
  for (let i = 0; i < 25; i++) g.scorePoint(i % 3 ? 'attack' : 'opp_point', i % 3 ? g.derive().positions[2] : null, Date.now());
  const avant = JSON.stringify(g.derive());
  g.importJsonText(g.buildJSON(g.derive()));
  t.eq(JSON.stringify(g.derive()), avant, 'JSON : reimport identique au point pres');
};
