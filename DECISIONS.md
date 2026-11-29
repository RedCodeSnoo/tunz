# Décisions prises pendant le développement

Ce fichier liste les choix faits quand le cahier des charges ne précisait pas un détail.

## Moteur et risque n°1 (moteur JavaScript pour yt-dlp)

- **Solution retenue : QuickJS embarqué par youtubedl-android 0.18.1.** Depuis fin 2025, yt-dlp a besoin d'un moteur JavaScript pour résoudre les défis YouTube (EJS). La version 0.18.1 de youtubedl-android (publiée sur Maven Central sous `io.github.junkfood02.youtubedl-android`) inclut `libqjs.so` (QuickJS) pour chaque architecture. Elle ajoute automatiquement `--js-runtimes quickjs:<chemin>` à chaque commande yt-dlp. Les versions de Seal qui fonctionnent aujourd'hui avec YouTube font pareil : QuickJS en `libqjs.so` passé via `--js-runtimes`. Deno n'est pas embarqué : il est lourd et il n'existe pas de binaire Android officiel.
- **yt-dlp est mis à jour au lancement** (option activée par défaut, au plus toutes les 12 h), car le yt-dlp inclus dans la bibliothèque date de novembre 2025. Un bouton « Mettre à jour yt-dlp » est aussi dans les Paramètres.
- **Initialisation** : `YoutubeDL.init` et `FFmpeg.init` sont lancés depuis `TunzApp.onCreate`, sur un thread d'arrière-plan pour ne pas ralentir le démarrage (la décompression de Python prend quelques secondes au premier lancement). Les téléchargements attendent la fin de l'initialisation.

## Build

- AGP 9.5.3 (Kotlin intégré à AGP, pas de plugin `kotlin-android`), Kotlin 2.4.21, Gradle 9.9.3, KSP 2.3.14, Hilt 2.60.1.
- **compileSdk 37.2** (Compose 1.13 l'exige) et **targetSdk 37** (Android 17, dernière version stable). minSdk 29.
- **R8 activé en release** (`proguard-rules.pro` conserve NewPipeExtractor, Rhino, nanojson, protobuf, youtubedl-android et Jackson) : l'APK passe d'environ 121 Mo à environ 66 Mo. Testé sur l'émulateur : la recherche, le streaming et le téléchargement fonctionnent en version minifiée.
- `extractNativeLibs="true"` dans le manifeste et `useLegacyPackaging = true` pour les jniLibs, comme le demande youtubedl-android. AGP affiche un avertissement sur l'attribut du manifeste, sans conséquence.
- Un APK par architecture : arm64-v8a, armeabi-v7a, et depuis la v1.1.0 aussi **x86_64** pour les émulateurs (l'APK ARM y tourne par traduction binaire, mais ffmpeg y échoue). La mise à jour intégrée choisit l'APK correspondant à l'appareil. Pour tester sur un émulateur : `gradlew assembleDebug -Ptunz.abis=x86_64`.
- La version de l'app vient du tag Git en CI (`v1.2.3` → versionName 1.2.3, versionCode 10203). Le build debug a le suffixe `.debug` : il s'installe à côté de la version release.
- Le projet est dans le dossier qui contient `CAHIER_DES_CHARGES.md` (et non dans `C:\dev\tunz`, qui n'existait pas).

## Téléchargement

- Qualité MP3 par défaut : **192 kbit/s** (question ouverte du cahier des charges).
- yt-dlp télécharge et convertit dans le cache de l'app. L'app écrit ensuite elle-même les tags ID3, puis copie le MP3 dans `Musique/Tunz/` via MediaStore (`RELATIVE_PATH`, `IS_PENDING`). Aucune permission de stockage n'est nécessaire pour écrire.
- **Tags ID3 écrits par l'app** (classe `Id3`, ID3v2.3 en UTF-16) plutôt qu'avec jaudiotagger, qui dépend d'API Java absentes d'Android. On écrit le titre, l'artiste, la durée (TLEN), la pochette (APIC) et un champ `TXXX:TUNZ_ID` avec l'ID YouTube, qui sert à retrouver le morceau au rescannage.
- **Pochette** : meilleure miniature YouTube disponible (maxres → sd → hq → mq), recadrée en carré au centre. Pour les miniatures 4:3, le recadrage évite les bandes noires. La pochette est aussi gardée dans le stockage interne de l'app, pour l'affichage hors ligne.
- **Artiste par défaut** : nom de la chaîne, sans « - Topic » ni « VEVO ». **Titre** : titre de la vidéo, sans le préfixe « Artiste - » quand il répète l'artiste, et sans les mentions « (Official Video) », « [Lyrics] », « (Clip officiel) »… (sinon on obtenait « Daft Punk - Daft Punk - One More Time (Official Audio).mp3 »). Les deux se corrigent avant ou après le téléchargement.
- Nom de fichier : `Artiste - Titre.mp3`, caractères interdits remplacés par des espaces, 90 caractères maximum par partie. Si le nom existe déjà, on ajoute « (2) », « (3) »…
- File : WorkManager (un travail unique par vidéo) avec service au premier plan de type `dataSync` et notification de progression. Le nombre de téléchargements simultanés (1 à 3, 2 par défaut) est limité par un sémaphore partagé.
- « Wi-Fi seulement » = contrainte WorkManager `UNMETERED`. Si l'option change, les téléchargements en attente sont replanifiés.
- Pas de nouvel essai automatique en cas d'échec : le message d'erreur s'affiche et on réessaie d'un clic (écran Téléchargements ou bouton ⬇ rouge).
- Playlist YouTube : la playlist locale porte le même nom (réutilisée si elle existe) et garde l'ordre d'origine (position enregistrée avec chaque téléchargement). Limite de sécurité : 1000 vidéos.

## Écoute en ligne

- Flux récupéré par NewPipeExtractor (StreamInfo). L'URI `tunz://stream/<id>` est résolue au moment de la lecture par un `ResolvingDataSource` avec cache. L'expiration est lue dans le paramètre `expire` de l'URL, avec une marge de 10 min. Sur une erreur HTTP 403/404/410, un nouveau lien est récupéré automatiquement et la lecture reprend au même endroit.
- Qualité « haute » = meilleur débit (souvent Opus ~160 kbit/s). « Économie de données » = plus petit débit AAC (M4A).
- Un morceau déjà téléchargé est toujours lu depuis le fichier local, même lancé depuis la recherche.
- SponsorBlock (API publique sponsor.ajay.app) : catégories sponsor, intro, outro, autopromo, interaction, passages sans musique, aperçu. Appliqué seulement en écoute en ligne (les MP3 déjà téléchargés ne sont pas recoupés).

## Lecteur

- Les MediaItems envoyés par le MediaController arrivent dans la session sans identifiant ni métadonnées (seule `requestMetadata.mediaUri` est transmise). Comme l'interface et le service tournent dans le même processus, un registre (`PlayableRegistry`) retrouve l'élément complet à partir de son URI.
- Un seul ExoPlayer dans un `MediaSessionService`. Il gère le focus audio : pause pendant un appel puis reprise, volume baissé pendant une notification ou un GPS. Il met aussi en pause quand on débranche les écouteurs (`AUDIO_BECOMING_NOISY`). Les boutons des écouteurs passent par la MediaSession.
- Aléatoire et mode de répétition sont enregistrés dans DataStore. La file (avec les métadonnées) et la position sont enregistrées dans `queue.json` : à chaque changement, toutes les 10 s pendant la lecture, et à la fermeture. La file est restaurée au lancement. `onPlaybackResumption` est aussi implémenté (bouton lecture des écouteurs quand l'app est fermée).
- « Précédent » revient au début si le morceau joue depuis plus de 3 s.
- Minuteur de sommeil : le volume baisse progressivement pendant les 15 dernières secondes. « Fin du morceau » utilise `pauseAtEndOfMediaItems`.
- Compteur d'écoutes : +1 à chaque fois qu'un morceau local démarre.
- Bonus faits : vitesse de lecture (0,5× à 2×, mémorisée), égaliseur (préréglages du système), normalisation (LoudnessEnhancer +4 dB, une approximation simple), reprise auto au branchement des écouteurs, vérification des mises à jour de l'app sur GitHub.
- **Pas fait** : fondu enchaîné (il faudrait deux lecteurs en parallèle), paroles, Android Auto, widget, statistiques d'écoute détaillées.

## Bibliothèque et fichiers

- Au lancement, les morceaux dont le MP3 a disparu sont retirés, mais seulement si le fichier est vraiment absent. S'il est juste inaccessible faute de permission, il est conservé.
- Rescannage : lit les MP3 de `Musique/<dossier>/`. L'ID vient du tag `TUNZ_ID`. Sans ce tag (MP3 venant d'ailleurs), l'ID est `local_<id MediaStore>`. La permission `READ_MEDIA_AUDIO` est demandée à ce moment-là seulement. Sans elle, seuls les fichiers créés par cette installation sont visibles.
- Renommer ou supprimer un fichier créé par une installation précédente : Android demande l'accord de l'utilisateur (`createWriteRequest` / `createDeleteRequest`, ou `RecoverableSecurityException` sur Android 10), géré automatiquement.
- `allowBackup` reste activé (comportement Android par défaut), mais la vraie sauvegarde passe par l'export JSON.
- Le « Dossier de destination » est un sous-dossier de `Musique/` (par défaut `Tunz`).

## Playlists et sauvegarde

- Un même morceau n'apparaît qu'une fois par playlist (clé primaire playlist + morceau).
- Export : un seul format, **JSON** (morceaux avec favoris et nombre d'écoutes, playlists dans l'ordre). L'import fusionne : les playlists de même nom sont complétées. Les morceaux absents du téléphone peuvent être téléchargés automatiquement à la fin de l'import.
- Playlists automatiques : Favoris, Les plus écoutés (100 premiers), Ajouts récents (50 derniers).
- « Enregistrer la file comme playlist » ne garde que les morceaux téléchargés.

## Publication et mises à jour de l'app

- Dépôt **public** `RedCodeSnoo/tunz` (licence GPL-3.0, imposée par NewPipeExtractor).
- Au lancement (option activée par défaut), l'app interroge l'API GitHub `releases/latest`. Si une version plus récente existe : bandeau en haut de la Recherche, plus un message avec le bouton « Mettre à jour ».
- Écran *Paramètres → Mises à jour* : notes de version, bouton « Télécharger et installer ». L'APK de l'architecture du téléphone est téléchargé dans le cache, puis installé via `PackageInstaller` avec `USER_ACTION_NOT_REQUIRED` (Android 12+) et `setRequestUpdateOwnership` (Android 14+). Android peut demander une fois l'autorisation « installer des applis inconnues » et une confirmation. Ensuite, Tunz est l'installateur de référence et les mises à jour se font sans clic (testé sur l'émulateur : v1.0.0 → v1.0.1 installée sans confirmation).
- Après la mise à jour, Android ferme l'app : une notification « Tunz est à jour » permet de la rouvrir.
- La version debug (`app.tunz.debug`) ne s'installe pas de mise à jour : ce n'est pas le même paquet.
- La clé de signature (RSA 4096, validité 100 ans) a été générée une seule fois. Elle est enregistrée dans les secrets GitHub et une copie se trouve dans le dossier `tunz-signing` du profil utilisateur, hors du dépôt.

## Interface

- **Image de fond** (*Paramètres → Apparence*) : choisie dans la galerie via le sélecteur de photos d'Android (aucune permission demandée), recopiée et réduite à 2000 px au maximum dans le stockage interne de l'app. Un voile de la couleur du thème (assombrissement réglable de 20 à 90 %, 60 % par défaut) garde le texte lisible. Les fonds des écrans deviennent transparents ; les menus, dialogues et la barre du bas restent opaques.
- **Ajout groupé dans une playlist** : bouton « Ajouter des morceaux » dans chaque playlist, avec deux onglets. Côté *Bibliothèque*, on coche plusieurs morceaux, avec un filtre et « Tout ». Côté *YouTube*, on cherche ou on colle le lien d'une playlist YouTube (toutes ses vidéos sont alors cochées), puis on coche. Les morceaux locaux sont ajoutés tout de suite ; les vidéos sont téléchargées puis rangées automatiquement dans la playlist. Les morceaux déjà présents sont grisés.

- 4 onglets (Recherche, Bibliothèque, Playlists, Téléchargements) + mini-lecteur. Les Paramètres s'ouvrent depuis l'icône ⚙ en haut des onglets.
- Mini-lecteur : glisser vers la gauche → suivant, vers la droite → précédent, toucher → lecteur plein écran.
- Thème clair / sombre / système, couleurs dynamiques Material You activées par défaut.
- Liens YouTube : collés dans la barre de recherche, partagés depuis l'app YouTube (`ACTION_SEND`) ou ouverts directement (`ACTION_VIEW` sur youtube.com / youtu.be).
