# Tunz

Lecteur de musique Android perso qui puise dans YouTube : on cherche un son, on l'écoute en ligne, puis on le télécharge en MP3 d'un clic pour l'avoir hors ligne dans ses playlists. Pas de pub, pas de compte, pas de serveur.

- Les MP3 vont dans `Musique/Tunz/` : n'importe quel gestionnaire de fichiers ou lecteur les voit.
- Recherche et streaming : NewPipeExtractor. Téléchargement : yt-dlp + ffmpeg + QuickJS, embarqués via youtubedl-android.
- Kotlin, Jetpack Compose, Material 3, Media3, Room, WorkManager, Hilt.

> ⚠️ Télécharger depuis YouTube est contraire à ses conditions d'utilisation, et les morceaux restent soumis au droit d'auteur. Outil à usage strictement privé : ne redistribue pas les MP3.

Le détail des choix techniques est dans [DECISIONS.md](DECISIONS.md), et le cahier des charges dans [CAHIER_DES_CHARGES.md](CAHIER_DES_CHARGES.md).

---

## 1. Installer l'APK sur le téléphone

1. Sur le téléphone, ouvre la page **Releases** du dépôt GitHub (onglet « Releases » à droite de la page du dépôt).
2. Télécharge le bon fichier :
   - `tunz-X.Y.Z-arm64-v8a.apk` : presque tous les téléphones depuis 2017. **Prends celui-là en premier.**
   - `tunz-X.Y.Z-armeabi-v7a.apk` : seulement pour les vieux téléphones 32 bits (si l'autre refuse de s'installer).
3. Ouvre le fichier téléchargé. La première fois, Android demande d'autoriser l'installation d'apps depuis le navigateur ou le gestionnaire de fichiers : accepte (« sources inconnues »).
4. Lance Tunz et accepte les notifications : elles servent au lecteur et à la progression des téléchargements.

Au premier lancement, l'app prépare son moteur (Python + yt-dlp) et le met à jour : compte quelques secondes avant le premier téléchargement.

**Mises à jour (directement dans l'app)** : au lancement, Tunz vérifie s'il existe une nouvelle version sur GitHub et affiche un bandeau « Tunz X est disponible ». L'écran *Paramètres → Mises à jour* montre les nouveautés et un bouton **Télécharger et installer** : l'app télécharge le bon APK et l'installe elle-même.
- La première fois, Android demande d'autoriser Tunz à installer des applications, puis de confirmer l'installation.
- Ensuite (Android 12 et plus), Tunz devient l'installateur de l'app et les mises à jour suivantes s'installent sans confirmation.
- La bibliothèque et les playlists sont conservées, à condition que l'APK soit signé avec **la même clé** (voir plus bas).

**Si YouTube ne marche plus** (erreurs 403, « confirme que tu n'es pas un robot »…) : *Paramètres → Moteur → Mettre à jour yt-dlp*.

---

## 2. Générer la clé de signature (une seule fois)

Android refuse d'installer une mise à jour signée avec une autre clé que la version installée. On crée donc **une** clé, une seule fois, et on la garde précieusement.

Il faut `keytool`, fourni avec Java. Android Studio en inclut un : `C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe`.

### a) Créer la clé

Dans PowerShell, en dehors du dossier du projet (la clé ne doit **jamais** être commitée) :

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore "$HOME\tunz-release.jks" -alias tunz -keyalg RSA -keysize 4096 -validity 36500
```

`keytool` demande un mot de passe pour le fichier (*keystore password*) et quelques infos (nom, ville… mets ce que tu veux). Note bien :

| Information | Exemple |
| --- | --- |
| Fichier | `C:\Users\toi\tunz-release.jks` |
| Mot de passe du keystore | celui saisi |
| Alias de la clé | `tunz` |
| Mot de passe de la clé | le même que celui du keystore (keytool le propose par défaut) |

👉 **Sauvegarde `tunz-release.jks` et les mots de passe** (gestionnaire de mots de passe, clé USB…). Sans eux, il faudra désinstaller l'app pour la mettre à jour et tu perdras la bibliothèque.

### b) Encoder la clé en base64

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\tunz-release.jks")) | Set-Content -NoNewline -Encoding ascii "$HOME\tunz-release.b64.txt"
```

### c) Ajouter les 4 secrets sur GitHub

Sur la page du dépôt : **Settings → Secrets and variables → Actions → New repository secret**, puis crée :

| Nom du secret | Valeur |
| --- | --- |
| `KEYSTORE_BASE64` | tout le contenu de `tunz-release.b64.txt` |
| `KEYSTORE_PASSWORD` | le mot de passe du keystore |
| `KEY_ALIAS` | `tunz` |
| `KEY_PASSWORD` | le mot de passe de la clé |

Supprime ensuite `tunz-release.b64.txt` (garde le `.jks`).

Avec le GitHub CLI, ça donne :

```powershell
gh secret set KEYSTORE_BASE64 < "$HOME\tunz-release.b64.txt"
```

```powershell
gh secret set KEYSTORE_PASSWORD
```

```powershell
gh secret set KEY_ALIAS --body tunz
```

```powershell
gh secret set KEY_PASSWORD
```

### (Optionnel) Signer en local

Pour compiler un APK release signé sur ton PC, crée un fichier `keystore.properties` à la racine du projet (il est ignoré par Git) :

```properties
storeFile=C:/Users/toi/tunz-release.jks
storePassword=ton-mot-de-passe
keyAlias=tunz
keyPassword=ton-mot-de-passe
githubRepo=ton-pseudo/tunz
```

Puis lance `.\gradlew.bat assembleRelease`. Les APK sont dans `app\build\outputs\apk\release\`.

---

## 3. Publier une nouvelle version

1. Commite et pousse tes changements sur GitHub.
2. Crée un tag de version qui commence par `v`, avec les nouveautés en message (elles s'affichent dans la Release et dans l'écran *Mises à jour* de l'app), puis pousse-le :

```powershell
git tag -a v1.0.0 -m "Nouveautés : …"
```

```powershell
git push origin v1.0.0
```

3. GitHub Actions (workflow `.github/workflows/release.yml`) compile l'app, la signe avec ta clé et publie une Release `Tunz v1.0.0` avec trois APK : `arm64-v8a`, `armeabi-v7a` et `x86_64` (émulateurs). Suis l'avancement dans l'onglet **Actions** (10 à 15 minutes).
4. Pour la version suivante, augmente le numéro (`v1.0.1`, `v1.1.0`…) : le numéro de version Android est calculé à partir du tag, une mise à jour doit donc toujours avoir un tag plus grand.

En cas d'échec « Le secret … est manquant », vérifie l'étape 2.c.

---

## Développement

- Ouvre le dossier dans Android Studio, ou en ligne de commande :

```powershell
.\gradlew.bat assembleDebug
```

```powershell
.\gradlew.bat installDebug
```

- La version debug s'appelle `app.tunz.debug` : elle s'installe à côté de la version release.
- Sur un émulateur x86_64 : `.\gradlew.bat installDebug -Ptunz.abis=x86_64`.
- Logs utiles : `adb logcat -s TunzPlayer TunzDownload TunzYtDlp Tunz AndroidRuntime`.

### Structure

```
app/src/main/java/app/tunz/
├── TunzApp.kt, MainActivity.kt   Application (init yt-dlp/FFmpeg, NewPipe, Coil) et activité unique
├── core/                         utilitaires, messages d'erreur en français, liens YouTube
├── data/
│   ├── db/                       Room : morceaux, playlists, liens ordonnés, historique, téléchargements
│   ├── youtube/                  NewPipeExtractor : recherche, suggestions, playlists, flux audio
│   ├── download/                 yt-dlp, file WorkManager, limite de téléchargements simultanés
│   ├── library/                  MediaStore (Musique/Tunz), tags ID3, pochettes, renommage, rescannage
│   ├── playlist/, backup/, sponsorblock/, update/, settings/
├── player/                       MediaSessionService (ExoPlayer), MediaController, file sauvegardée, minuteur
└── ui/                           écrans Compose (recherche, bibliothèque, playlists, téléchargements, lecteur, file, paramètres)
```

## Licences

Tunz utilise NewPipeExtractor (GPL-3.0), youtubedl-android (GPL-3.0), yt-dlp (Unlicense), FFmpeg (LGPL/GPL), QuickJS (MIT) et des bibliothèques Apache-2.0 (AndroidX, Media3, Coil, OkHttp…). Comme NewPipeExtractor est sous GPL, le code de Tunz doit rester sous une licence compatible GPL-3.0 si tu le publies.
