# Volley Scorer

Application Android de comptage de points de volley-ball, pensée pour la
marque de table : saisie en un ou deux appuis, rotations et libéro suivis
automatiquement, et exports horodatés pour poser un overlay de score sur la
vidéo du match en post-production.

Entièrement **hors ligne**. Une seule permission (`VIBRATE`), aucun accès
réseau, aucune télémétrie : rien ne quitte le téléphone tant que tu n'appuies
pas toi-même sur « Partager ».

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

## Installer

Pas encore sur le Play Store. En attendant, compile le projet ou récupère un
APK dans les *Releases* du dépôt.

### Compiler

**Prérequis** : Android Studio récent et un JDK 17+ (Android Studio embarque le
sien, rien d'autre à installer).

1. Android Studio → **Open** → choisir le dossier du projet
2. Laisser la synchronisation Gradle se terminer — elle télécharge Gradle 9.6.0,
   le plugin Android 9.5.3 et le SDK 36 au premier lancement
3. **Run ▶** téléphone branché, ou **Build → Build APK(s)**

En ligne de commande :

```bash
./gradlew assembleDebug      # APK de debug, signé avec la clé de debug
./gradlew installDebug       # compile et installe sur l'appareil branché
```

Le SDK Android doit être trouvable : variable `ANDROID_HOME`, ou un fichier
`local.properties` à la racine contenant `sdk.dir=/chemin/vers/Sdk`.

### Build de release signé

Créer une clé, **en dehors du dépôt** :

```bash
keytool -genkey -v -keystore ~/volley-upload.jks -keyalg RSA -keysize 2048 \
        -validity 10000 -alias UPLOAD
```

Puis renseigner `local.properties` — fichier ignoré par Git. **Ne jamais écrire
de mot de passe dans `build.gradle.kts`.**

```properties
volley.keystore.file=/chemin/vers/volley-upload.jks
volley.keystore.password=...
volley.key.alias=UPLOAD
volley.key.password=...
```

Les variables d'environnement `VOLLEY_KEYSTORE_FILE`, `VOLLEY_KEYSTORE_PASSWORD`,
`VOLLEY_KEY_ALIAS` et `VOLLEY_KEY_PASSWORD` fonctionnent aussi, et prennent le
relais si `local.properties` est absent — pratique en CI.

```bash
./gradlew assembleRelease    # APK signé
./gradlew bundleRelease      # AAB pour le Play Store
```

Sans clé configurée, le build de release se fait quand même mais n'est pas
signé. R8 et la réduction des ressources sont actifs en release.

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
