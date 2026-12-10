# Migrer la signature des APK Lielu

## Inventorier les APK déjà distribués

1. Télécharger au moins le dernier APK de production et le plus ancien encore utilisé. Conserver
   le tag, le SHA-256 du fichier et le résultat de `apksigner verify --verbose --print-certs <apk>`.
2. Comparer les lignes `certificate SHA-256 digest` entre les APK et avec le certificat du keystore
   public, obtenu par `keytool -exportcert -keystore app/debug.keystore -storepass android -alias androiddebugkey | sha256sum`.
   Relever également l’application ID et le versionCode avec `apkanalyzer` ou `aapt2 dump badging <apk>`.
3. LieluTodo `v1.0.38` et LieluInit `v1.0.5` utilisent le certificat public
   `3f7f9e9efcaac70a9c247395214393c1ace868afd36e2fe42d6693d2205c3075`.
   LieluTodo `v1.0.158` et `v1.0.361` utilisent le certificat de publication
   `1e5940fa4fead72d6e507b47a97b9bb65c57c899b203883bd6013d0b5e182a6d`.

## Préparer puis publier

- **Clé privée existante**. Réutiliser le même fichier et le même alias. Confirmer l’empreinte du
  nouvel APK avec `apksigner`. Garder l’application ID et un versionCode strictement supérieur.
- **Nouvelle application**. Générer une clé propre à l’application dans un emplacement privé.
  Archiver le keystore, l’alias et les mots de passe dans le gestionnaire de secrets avec une
  sauvegarde récupérable. Configurer les secrets GitHub Actions `KEYSTORE_BASE64`,
  `KEYSTORE_PASSWORD`, `KEY_ALIAS` et `KEY_PASSWORD` et la variable publique
  `ANDROID_PRODUCTION_CERT_SHA256`. LieluTodo épingle son empreinte dans `gradle.properties`.
- **Application déjà signée avec la clé publique**. Arrêter la publication en production et
  faire valider la migration avant de générer ou d’installer une nouvelle clé. Une lignée
  Android de rotation exige une matrice de compatibilité OS et de signataires. Une clé
  publiquement connue ne fournit aucune garantie d’autorisation de la lignée. Le programme
  de mise à jour actuel exige l’égalité des signataires courants.
- **Migration par export et restauration**. Vérifier la file de synchronisation, exporter
  les données, puis tester la restauration de cet export sur un appareil de test avant
  toute désinstallation. Recenser les réglages hors export, dont les widgets et autorisations.
  Après validation, installer l’APK privé et restaurer l’export dans la nouvelle installation.
  Pour les utilisateurs déjà au certificat de publication de LieluTodo, garder ce certificat
  et effectuer une mise à jour sur place.

Le staging conserve son application ID distinct. Garder la convention de signature actuelle
du staging pour les appareils qui doivent être mis à jour sur place.

## Vérifier la mise à jour et identifier un écran de sécurité

1. Sur un appareil de test, installer un APK déjà distribué, créer une donnée locale
   reconnaissable et noter l’application ID, le versionCode et l’origine d’installation.
   Mettre à jour sans désinstaller. Vérifier la version, la donnée et les réglages.
2. La première mise à jour depuis la bibliothèque 1.0.0 utilise encore son ancien installateur.
   Tester ensuite une mise à jour démarrée depuis un APK qui embarque la nouvelle bibliothèque.
   Tester aussi le retour après octroi ou refus de l’autorisation d’installer depuis cette source,
   et la confirmation système lorsqu’elle se présente.
3. Noter le modèle, la version Android, One UI, le texte exact de l’écran et l’étape à laquelle
   il apparaît. Tester avec les protections de l’appareil actives.

Android peut installer une auto-mise à jour sans action si la source est autorisée,
`USER_ACTION_NOT_REQUIRED` est demandé, les permissions et conditions d’installateur sont
satisfaites et l’APK cible le niveau d’API requis. Android 17 (API 37) exige au moins une cible
35 pour cette voie. LieluTodo cible 35. `STATUS_PENDING_USER_ACTION` reste possible.
[Référence Android PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int))

Le code actuel d’Ente Photos ouvre le lien de téléchargement avec `LaunchMode.externalApplication`.
Le canal de distribution et l’étape où apparaît l’écran comptent pour comparer les deux parcours.
[Écran Ente Photos](https://github.com/ente/ente/blob/main/mobile/apps/photos/lib/ui/settings/app_update_sheet.dart) · [Composant Ente partagé](https://github.com/ente/ente/blob/main/mobile/packages/ui/lib/components/app_update_sheet.dart)

Samsung documente le blocage des sources non autorisées par Auto Blocker. Play Protect
analyse aussi les applications provenant d’autres sources et peut avertir ou bloquer.
Ces mécanismes sont distincts et leur présence sur un téléphone ne suffit pas à identifier
l’origine d’une invitation biométrique.
[Samsung Auto Blocker](https://www.samsung.com/uk/support/mobile-devices/protect-your-galaxy-device-with-the-new-auto-blocker-feature/) · [Google Play Protect](https://support.google.com/googleplay/answer/2812853)

Android Developer Verification est déployé selon la région, les appareils certifiés et le
canal. Google décrit une authentification par biométrie ou PIN dans le parcours avancé
d’autorisation des applications de développeurs non vérifiés. Cela documente une cause
possible à cette étape, sans identifier l’écran observé sur un appareil particulier.
Vérifier l’état d’enregistrement de l’application ID et de son certificat dans la console
Android Developer avant de généraliser la distribution.
[Calendrier Android Developer Verification](https://developer.android.com/developer-verification) · [Parcours avancé officiel](https://android-developers.googleblog.com/2026/03/android-developer-verification.html)
