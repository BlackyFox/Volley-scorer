<p align="center">
  <img src="docs/banner.png" width="100%" alt="Volley Scorer — le score, les rotations et le libéro, suivis tout seuls">
</p>

<p align="center">
  <a href="LICENSE"><img alt="Licence GPL-3.0-or-later" src="https://img.shields.io/badge/licence-GPL--3.0--or--later-2fbf71?style=flat-square"></a>
  <img alt="Android 7.0 et plus" src="https://img.shields.io/badge/Android-7.0%2B-4a9eff?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin 2.2.10" src="https://img.shields.io/badge/Kotlin-2.2.10-c084fc?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Fonctionne hors ligne" src="https://img.shields.io/badge/hors%20ligne-100%25-f5a524?style=flat-square">
</p>

<p align="center">
  Comptage de points de volley-ball pensé pour la marque de table : saisie en un ou deux appuis,<br>
  rotations et libéro suivis automatiquement, et exports horodatés pour poser un overlay<br>
  de score sur la vidéo du match en post-production.
</p>

<p align="center">
  <img src="docs/screenshots/match.png"     width="30%" alt="Écran de match : terrain, rotation et saisie du point">
  <img src="docs/screenshots/rotations.png" width="30%" alt="Bilan par rotation, au service et en réception">
  <img src="docs/screenshots/timeline.png"  width="30%" alt="Chronologie horodatée du match">
</p>
<p align="center"><sub>Écran de match · bilan par rotation · chronologie</sub></p>

---

## Ce que ça fait

**Pendant le match**

- Un appui sur un joueur pour lui attribuer le point, deux si tu veux préciser
  attaque / bloc / ace. Erreur adverse et point adverse en un seul appui.
- L'ace n'est proposé que pour le joueur réellement en P1 quand l'équipe sert.
- Rotation horaire suivie automatiquement, au gain du service uniquement.
- Libéro automatique : il entre pour le central dès que celui-ci passe en zone
  arrière et perd le service, il ressort quand la rotation le ramènerait devant.
- Temps morts : démarrage, fin, et décompte de ce qui reste par équipe.
- Compteur de remplacements par set, affiché sur le bouton et rappelé dans la
  feuille. Il alerte au-delà du quota mais ne bloque jamais.
- Changement de côté à chaque set, rappel du changement à 8 points au set décisif.
- Annulation protégée : un bandeau rappelle ce qui va être défait avant de le faire.
- Bouton **moment fort** pour poser un marqueur horodaté sans quitter la saisie.

**Après le match**

- Chronologie complète, point par point.
- Bilan par rotation : points gagnés et perdus pour chacune des six rotations,
  au service comme en réception.
- Historique de tous les matchs sur le téléphone, réimportables.
- Export CSV / SRT / JSON partagé d'un coup via la feuille Android.

---

## Installation

**Bientôt sur le Google Play Store.** La publication est en cours ; cette
section portera le lien dès que l'application sera en ligne.

---

## Architecture

Le moteur de scoring est une page web autonome, affichée en plein écran dans
une `WebView`. Ce choix garde toute la logique de jeu dans un seul fichier, et
laisse à Android ce qu'il fait mieux : stockage, partage, vibration, écran allumé.

```
app/src/main/
├── assets/app.html            tout le moteur : UI, règles, exports
├── java/fr/volley/scorer/
│   ├── MainActivity.kt        WebView plein écran, marges système, retour, SAF
│   ├── Bridge.kt              interface JS « Android » : matchs, partage, vibration
│   └── Storage.kt             un fichier JSON par match dans filesDir/matches/
└── res/                       thème sombre, icône adaptative
```

Les assets sont servis par `WebViewAssetLoader` sur
`https://appassets.androidplatform.net/`, donc dans une origine sécurisée — pas
de `file://`.

### Événements plutôt qu'état

L'état d'un match se **déduit** entièrement de sa liste d'événements, rejouée
par `derive()` à chaque rendu. Un point, un remplacement, un temps mort, un
début de set, un moment fort sont des événements ; le score, la rotation, la
position du libéro et les temps morts restants n'en sont que des conséquences
recalculées. C'est ce qui rend l'annulation exacte et le suivi des rotations
fiable.

### Stockage

Chaque match est écrit dans `filesDir/matches/` :

| fichier | contenu |
|---|---|
| `<id>.json` | le match complet : config, joueurs, événements, synchro vidéo |
| `<id>.meta.json` | un résumé léger, seul lu pour afficher la liste |

Deux fichiers plutôt qu'un index central : aucun état global à resynchroniser,
et un fichier abîmé n'emporte que son match. L'écriture est atomique (fichier
temporaire puis renommage) et se déclenche à chaque point, plus une fois de plus
quand l'application passe en arrière-plan.

Les matchs sont inclus dans le transfert direct d'appareil à appareil lors d'un
changement de téléphone, mais exclus de la sauvegarde cloud automatique.

### Pont JavaScript

La page détecte l'hôte via `window.Android.isNative()`. Hors de l'application
— ouverte dans un navigateur, pour développer — elle bascule seule sur
`localStorage` avec exactement la même API.

| méthode | rôle |
|---|---|
| `listMatches()` / `loadMatch(id)` / `saveMatch(id, json, meta)` / `deleteMatch(id)` | persistance |
| `saveFile(name, content, mime)` / `pickJsonFile()` / `consumePickedJson()` | enregistrement et import via le sélecteur Android (SAF) |
| `shareFiles(payload, subject)` | écrit les fichiers dans le cache et ouvre le sélecteur |
| `vibrate(ms)`, `keepAwake(on)`, `setCanGoBack(on)`, `toast(msg)` | confort et geste retour prédictif |

Dans l'autre sens, l'hôte appelle `window.vsBack()` (ferme une feuille, puis
revient au match, puis à l'historique, puis quitte), `window.vsFlush()` pour
forcer une sauvegarde, et `window.vsOnJsonPicked()` à la sélection d'un JSON.

### Modifier l'interface

Tout est dans `app/src/main/assets/app.html`. Pas de build web, pas de npm :
tu édites, tu relances. Ouvre même le fichier directement dans Chrome pour
tester une modification sans recompiler — le mode `localStorage` prend le relais.

---

## Exports

Trois fichiers, partagés ensemble via la feuille Android. Tous portent l'epoch
en millisecondes, pour pouvoir recaler quoi qu'il arrive.

- **CSV** — une ligne par événement : `epoch_ms`, date locale, timecode vidéo,
  score, composition sur le terrain, côté. Pour un overlay de score, filtrer
  `evenement=point`.
- **SRT** — piste de sous-titres prête à glisser dans DaVinci, Premiere ou
  Final Cut : le score s'affiche au bon timecode. Le premier bloc, long d'une
  milliseconde et donc invisible, porte l'epoch de référence.
- **JSON** — tout, événements bruts compris. C'est ce fichier qui se réimporte
  dans l'application.

La référence temps est posée par le bouton **Top vidéo** au moment où
l'enregistrement démarre. Si tu l'oublies, les timecodes partent du premier
point et le champ « décalage » (secondes, négatif accepté) recale l'ensemble
après coup.

---

## Règles implémentées

- Rotation horaire au gain du service uniquement (side-out)
- Libéro automatique, entrée et sortie selon la rotation du central couvert
- Ace réservé au joueur effectivement en P1 quand l'équipe sert
- Service alterné à chaque set indépendamment du vainqueur, avec inversion
  manuelle pour le tirage au sort du set décisif
- Changement de côté à chaque set, rappel à 8 points au set décisif
- Sets à 25 points avec 2 d'écart, set décisif à 15
- Temps morts limités par set et par équipe, début et fin horodatés

Les postes (passeur, pointu, R4, central, libéro) sont des **étiquettes** : ils
n'imposent aucune contrainte de composition ni de remplacement, parce qu'un
pointu peut très bien jouer en R4 sur un set entier. Seuls « C » et « L »
déclenchent la bascule automatique du libéro.

---

## À venir

- [ ] **Second libéro.** La règle en autorise deux sur la feuille de match, un
      seul en jeu. Aujourd'hui `normalizeCfg()` ne retient que le premier rôle
      `L` et retire silencieusement celui du second, et `liberoId()` n'en
      connaît qu'un : la bascule automatique ne couvrirait que lui.
- [ ] **Séries de points.** « 6 d'affilée » se déduit des événements déjà
      enregistrés, sans un appui de plus pendant le match.
- [ ] **Durée des sets**, à partir des horodatages déjà présents.
- [ ] **Export global** de tous les matchs depuis l'historique, pour une
      sauvegarde en un fichier.

---

## Vie privée

- Aucune permission réseau n'est déclarée : l'application ne *peut pas* émettre
  de trafic.
- Télémétrie WebView et Safe Browsing désactivées dans le manifeste.
- Les données restent dans le stockage privé de l'application. Les exports ne
  sortent que par une action explicite, via la feuille de partage Android.
- Pas de compte, pas d'identifiant, pas d'analytics.

---

## Pile technique

Kotlin 2.2.10 · AGP 9.5.3 · Gradle 9.6.0 · Java 17
compileSdk / targetSdk 36 · minSdk 24 (Android 7.0)

Trois dépendances seulement : `androidx.core:core-ktx`,
`androidx.activity:activity-ktx`, `androidx.webkit:webkit`.

---

## Licence

**GNU General Public License v3.0 ou ultérieure** — texte intégral dans
[LICENSE](LICENSE).

En clair : tu peux utiliser, étudier, modifier et redistribuer ce code, y
compris dans un cadre commercial, à condition que tout travail dérivé reste
sous la même licence et que son code source soit mis à disposition.

```
Copyright (C) 2026 BlackyFox

Ce programme est un logiciel libre : vous pouvez le redistribuer et/ou le
modifier selon les termes de la GNU General Public License telle que publiée
par la Free Software Foundation, soit la version 3 de la licence, soit (à
votre choix) toute version ultérieure.

Ce programme est distribué dans l'espoir qu'il sera utile, mais SANS AUCUNE
GARANTIE, ni explicite ni implicite, y compris les garanties de
commercialisation ou d'adaptation dans un but spécifique. Consultez la GNU
General Public License pour plus de détails.

Vous devriez avoir reçu une copie de la GNU General Public License avec ce
programme. Si ce n'est pas le cas, voir <https://www.gnu.org/licenses/>.
```
