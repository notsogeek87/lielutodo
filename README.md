# LieluTodo

Client **Vikunja « façon Todoist »** (Android natif Kotlin/Compose + version web) pour le serveur
`https://task.lielu.eu`. Local d'abord : tout reste lisible et modifiable hors ligne, les écritures sont mises en
file puis renvoyées. Ajout rapide en langage naturel, rappels, widget, sauvegarde automatique, mise à jour depuis
GitHub.

## Afficher les tâches terminées

Sur Android et sur le web, cette option affiche d’abord les tâches ouvertes, puis les tâches terminées.
Les échéances sont triées de la plus ancienne à la plus récente pour les tâches ouvertes, et de la plus récente
à la plus ancienne pour les terminées. À échéance identique, la date de création la plus récente passe en premier.
Dans chaque groupe, les tâches sans échéance sont affichées à la fin, par date de création décroissante.

## Filtrer les notes par catégorie

Dans l’onglet Notes, le bouton **Catégories** (icône de filtre sur Android) affiche les préfixes des titres
au format `Catégorie · Titre`, par exemple `Contact · Anne`. Le filtre est fermé par défaut, ne modifie
aucune note et se combine avec le carnet et la recherche en cours. **Sans préfixe** regroupe les autres notes.

## Ouvrir un lien

Sur Android et sur le web, les adresses web du titre et de la description d’une tâche apparaissent sous la
description. Les adresses des commentaires sont aussi cliquables. Dans une note, ouvrez l’aperçu pour suivre
une adresse web collée directement ou un lien Markdown.

## Documentation

Toute la documentation est dans [`docs/`](docs/README.md) : architecture, API/syntaxes, guides, legacy.
Version web : [`web/README.md`](web/README.md).

> Le dépôt est issu du modèle `lieluinit`. Le reste de ce README décrit l'outillage hérité de ce modèle
> (CI, releases, signature, sauvegarde). L'ancienne version complète est dans
> [`docs/legacy/readme-modele-lieluinit.md`](docs/legacy/readme-modele-lieluinit.md).

## Ce que le modèle fournit

| Besoin | Mise en œuvre |
| --- | --- |
| **APK release automatique** | `.github/workflows/build.yml` : ktlint → tests unitaires → `assembleRelease` sur **toute** branche ; sur `main`/`staging`, l'APK signé est publié dans une **release GitHub** par build. |
| **Mise à jour automatique (git)** | Bibliothèque `lielugit-updater` : au lancement, l'app compare sa version à la dernière release GitHub **de son propre dépôt** et propose de l'installer. |
| **Sauvegarde automatique** | Une copie JSON datée par jour (WorkManager) dans un dossier au choix — Drive, Fichiers… — avec rotation des N plus récentes. |
| **Export / import manuel** | Paramètres → *Exporter…* / *Importer…* (sélecteur de fichiers Android). |
| **Restauration automatique** | Sauvegarde Android (Auto Backup) activée pour la base et le DataStore ; invitation « Restaurer un fichier » au premier lancement ; *Restaurer la dernière sauvegarde* en un geste. |
| **Garde-fous** | `scripts/verify.sh` + hook `pre-push` (ktlint, conflits, version catalog, Gradle), `scripts/ci-status.sh` pour attendre la CI. |

## Créer une nouvelle app depuis le modèle

1. Créer le dépôt depuis ce modèle (sur GitHub : **Use this template**, ou copier les fichiers).
2. Dans le nouveau dépôt :
   ```
   scripts/new-app.sh "Mon App" com.exemple.monapp            # owner/repo déduit du remote origin
   scripts/new-app.sh "Mon App" com.exemple.monapp owner/repo # ou explicite
   ```
   Le script renomme le package Kotlin, l'`applicationId`, le nom affiché, le nom de projet Gradle et le dépôt
   cible des mises à jour.
3. `scripts/verify.sh`, committer, pousser sur une branche : la CI construit l'APK.
4. Fusionner dans `main` : la CI publie la release `v1.0.<n>` avec l'APK, que l'app installée détectera.
5. Remplacer l'icône (`app/src/main/res/drawable/ic_launcher_foreground.xml`) et le contenu de
   `ui/init/InitScreen.kt`.

## Où récupérer les APK

Onglet **Releases** du dépôt :
- `v<version>` (release) : APK de production, nommé `<NomApp>-<version>.apk` — celui que l'app installée va chercher.
- `staging-v<version>` (pre-release) : APK `staging`, installable à côté de la production.

`<version>` = `<appVersionBase>.<numéro de run CI>` (ex. `1.0.25`, base dans `gradle.properties`). Le numéro de
run est aussi le `versionCode`, donc strictement croissant.

**Première installation :** télécharger l'APK depuis la release, l'ouvrir, autoriser « Installer depuis cette
source » si Android le demande. **Ensuite :** rien à faire, l'app propose elle-même les mises à jour.

## Signature des APK

Les APK release publiés par la CI sont signés avec la **clé de publication de LieluTodo** (`CN=LieluTodo, O=Lielu,
C=FR`, SHA-256 `1E:59:40:FA:4F:EA:D7:2D:6E:50:7B:47:A9:7B:9B:B6:5C:57:C8:99:B2:03:88:3B:D6:01:3D:0B:5E:18:2A:6D`),
fournie par les secrets du dépôt `KEYSTORE_BASE64` (le `.jks` encodé en base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`. La clé et son mot de passe sont archivés hors du dépôt : les perdre obligerait à désinstaller l'app
à la mise à jour suivante. En local, un `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) permet de signer de la même façon.

Sans ces secrets (copie du modèle, build local), c'est le keystore **versionné** `app/debug.keystore` (mots de passe
publics `android`) qui signe : pratique pour tester, mais n'importe qui peut signer avec, il ne doit donc jamais
signer une app distribuée. **Changer de clé impose de désinstaller l'app une fois.**

## Build

```
./gradlew ktlintCheck                  # lint Kotlin
./gradlew test                         # tests unitaires (staging + production)
./gradlew assembleDebug                # APK debug
./gradlew assembleRelease              # APK release (staging + production)
```

Sans Android Studio (conteneur, session web) : `scripts/setup-android-sdk.sh` installe le SDK nécessaire.

## Structure

- `app/src/main/java/com/lielu/todo/backup` — format de sauvegarde, sections, export/import, sauvegarde auto.
- `app/src/main/java/com/lielu/todo/data/settings` — réglages (DataStore).
- `app/src/main/java/com/lielu/todo/work` — travail périodique WorkManager.
- `app/src/main/java/com/lielu/todo/ui` — écrans Compose : `init/` (page INIT), `settings/`, `update/`, thème, navigation.
- `libs/lielugit-maven` — dépôt Maven local de `lielugit-updater` (aucun jeton nécessaire).

Compatibilité : `minSdk` 26 (Android 8.0), `targetSdk`/`compileSdk` 35.

## Permissions

| Permission | Usage |
| --- | --- |
| `INTERNET` | Interroger l'API publique des releases GitHub du dépôt et télécharger l'APK de mise à jour. Aucun autre appel réseau. |
| `REQUEST_INSTALL_PACKAGES` (déclarée par `lielugit-updater`) | Lancer l'installation de l'APK téléchargé. |

## Licence

GNU General Public License v3.0 (GPL-3.0) — voir [`LICENSE`](LICENSE).
