# Cahier des charges — Tunz, app musique Android (YouTube → MP3)

Nov 27, 2026 · @Redsnoo

## 1. Présentation du projet

L'app est un lecteur de musique Android perso qui puise dans YouTube : on cherche un son, on l'écoute en ligne pour voir s'il plaît, puis on le télécharge en MP3 en un clic pour l'avoir hors ligne dans ses playlists.

**Objectif :** remplacer une app de streaming musical par une bibliothèque MP3 locale, alimentée depuis YouTube, sans pub et sans abonnement.

**Utilisateur :** une seule personne, le propriétaire du téléphone. Pas de compte, pas de serveur, pas de partage.

**Principes :**

- **Tout en local** : les MP3 sont dans un dossier visible du téléphone, la bibliothèque et les playlists dans une base de données de l'app.
- **Un clic** pour chaque action courante : écouter, télécharger, ajouter à une playlist.
- **Hors ligne d'abord** : tout ce qui est téléchargé marche sans connexion. Seules la recherche et l'écoute en ligne ont besoin d'Internet.
- **Pas de pub** : le flux audio est récupéré directement, sans passer par le lecteur officiel de YouTube.
- **Installation depuis GitHub**, pas de Play Store.

**Nom de travail :** Tunz.

## 2. Recherche et écoute en ligne

On tape n'importe quoi (titre, artiste, « lofi pour bosser ») et on obtient la liste des vidéos YouTube correspondantes, qu'on peut écouter tout de suite sans rien télécharger.

**Recherche**

- Barre de recherche en haut de l'écran, avec suggestions pendant la saisie.
- Historique des dernières recherches, effaçable.
- Résultats en liste : miniature, titre, chaîne, durée.
- Chargement de plus de résultats en faisant défiler vers le bas.
- Filtre optionnel : vidéos seules ou playlists YouTube.
- Coller un lien YouTube dans la barre ouvre directement la vidéo ou la playlist.
- Partager un lien depuis l'app YouTube vers notre app l'ouvre aussi directement.

**Actions sur chaque résultat**

- ▶ **Écouter en ligne** : lecture en streaming, audio seul, sans pub.
- ⬇ **Télécharger** : enregistre le MP3 dans la bibliothèque.
- **Menu « … »** : télécharger et ajouter direct à une playlist, ajouter à la file d'attente, lire ensuite.
- Un badge ✔ indique les morceaux déjà téléchargés, pour éviter les doublons.

**Écoute en ligne**

- Utilise le même lecteur que les morceaux locaux (mêmes contrôles, arrière-plan, notification).
- Démarrage visé en moins de 3 secondes.
- Un bouton ⬇ reste visible dans le lecteur pour télécharger le son en cours s'il plaît.
- Les morceaux en ligne peuvent être mélangés avec des morceaux locaux dans la file d'attente.
- Option SponsorBlock pour sauter automatiquement les passages sans musique (intros, sponsos).

## 3. Téléchargement MP3

Un clic sur ⬇ suffit : l'app récupère l'audio, le convertit en MP3 et le range dans le dossier musique du téléphone.

**Fichier produit**

- Format MP3, qualité par défaut 192 kbit/s, réglable dans les paramètres.
- Dossier : `Musique/Tunz/` sur le téléphone, visible avec n'importe quel gestionnaire de fichiers.
- Nom de fichier : `Artiste - Titre.mp3`, caractères interdits nettoyés.
- Métadonnées intégrées : titre, artiste (la chaîne par défaut), durée, pochette (miniature YouTube recadrée en carré).
- Les MP3 restent lisibles par les autres lecteurs du téléphone.

**File de téléchargement**

- Plusieurs téléchargements possibles d'affilée, traités dans une file (2 en parallèle).
- Progression visible sur le résultat de recherche et dans un écran « Téléchargements ».
- Notification avec la progression, pour que ça continue quand l'app est en arrière-plan.
- Annuler un téléchargement, réessayer en cas d'échec, avec un message d'erreur lisible.
- Télécharger une playlist YouTube entière en un clic, avec création automatique d'une playlist locale du même nom.
- Option « Télécharger seulement en Wi-Fi ».

**Doublons**

- Chaque morceau est identifié par l'identifiant de la vidéo YouTube.
- Un morceau déjà téléchargé n'est pas retéléchargé : l'app propose de l'ajouter à la playlist voulue.

## 4. Bibliothèque locale

L'onglet Bibliothèque montre tous les morceaux téléchargés, qu'on peut écouter directement ou répartir dans des playlists.

**Affichage**

- Liste de tous les morceaux : pochette, titre, artiste, durée.
- Tri : date d'ajout (par défaut), titre, artiste, durée, nombre d'écoutes.
- Recherche dans la bibliothèque (titre ou artiste), fonctionne hors ligne.
- Vues secondaires : par artiste, morceaux favoris, les plus écoutés, ajouts récents.
- Compteur en haut : nombre de morceaux, durée totale, espace occupé.

**Actions**

- Toucher un morceau le lance, et la suite de la liste devient la file d'attente.
- Boutons « Tout lire » et « Aléatoire » en haut de la liste.
- Menu par morceau : ajouter à une ou plusieurs playlists, lire ensuite, ajouter à la file, favori ♥, renommer, ouvrir la vidéo sur YouTube, supprimer.
- Sélection multiple (appui long) pour ajouter ou supprimer plusieurs morceaux d'un coup.
- Supprimer un morceau efface le fichier MP3 et le retire de toutes les playlists, après confirmation.

**Renommer un morceau**

- Depuis le menu du morceau ou le lecteur : on modifie le titre et l'artiste dans un petit formulaire.
- Le fichier MP3 est renommé sur le téléphone (`Artiste - Titre.mp3`), et ses métadonnées sont mises à jour aussi, pour que les autres lecteurs affichent le bon nom.
- Les playlists suivent automatiquement, rien à refaire.
- On peut aussi corriger le nom avant le téléchargement, depuis le menu « … » du résultat de recherche.

**Synchronisation avec le dossier**

- Si un MP3 est supprimé du dossier en dehors de l'app, il disparaît de la bibliothèque au prochain lancement.
- Bouton « Rescanner le dossier » pour retrouver ses morceaux après une réinstallation de l'app.

## 5. Playlists

On crée autant de playlists qu'on veut et on y met n'importe quels morceaux de la bibliothèque ; un même morceau peut être dans plusieurs playlists sans être dupliqué sur le téléphone.

**Gestion**

- Créer, renommer, supprimer une playlist (supprimer une playlist ne supprime pas les MP3).
- Pochette automatique : mosaïque des 4 premières pochettes, ou image choisie.
- Description optionnelle.
- Dupliquer une playlist.
- Playlists automatiques en plus : Favoris, Les plus écoutés, Ajouts récents.

**Contenu**

- Ajouter des morceaux depuis la bibliothèque, la recherche (téléchargement auto) ou le lecteur.
- Réordonner par glisser-déposer.
- Retirer un morceau de la playlist sans le supprimer de la bibliothèque.
- Affichage du nombre de morceaux et de la durée totale.

**Lecture**

- Boutons « Lire » et « Aléatoire » en haut de chaque playlist.
- Les options du lecteur s'appliquent (une fois, en boucle, aléatoire, voir section 6).

**Sauvegarde**

- Exporter toutes les playlists dans un fichier (JSON ou M3U) et les réimporter, pour ne rien perdre en changeant de téléphone.

## 6. Lecteur et options d'écoute

Un seul lecteur sert pour tout (local, en ligne, playlists) et continue de jouer écran éteint ou dans une autre app.

**Modes de lecture**

| Option | Comportement |
| --- | --- |
| Répétition désactivée | La file est lue une fois puis la lecture s'arrête |
| Répéter tout | La file recommence au début, à l'infini |
| Répéter un morceau | Le morceau en cours tourne en boucle |
| Aléatoire | Ordre mélangé, combinable avec les 3 modes ci-dessus |

Le bouton répétition passe d'un mode à l'autre à chaque appui. Les réglages sont mémorisés d'une session à l'autre.

**Contrôles**

- Lecture/pause, précédent, suivant, barre de progression déplaçable.
- « Précédent » revient au début du morceau s'il joue depuis plus de 3 secondes.
- Mini-lecteur en bas de tous les écrans, qui s'ouvre en plein écran (grande pochette, titre, artiste).
- Gestes : glisser sur le mini-lecteur pour passer au suivant.

**File d'attente**

- Voir la file, réordonner, retirer un morceau, la vider.
- « Lire ensuite » et « Ajouter à la file » depuis n'importe quel écran.
- Enregistrer la file actuelle comme playlist.
- Reprise au même morceau et à la même position après fermeture de l'app.

**Options avancées**

- Minuteur de sommeil : arrêt après 15, 30, 45, 60 min ou à la fin du morceau, avec baisse progressive du volume.
- Vitesse de lecture de 0,5× à 2×.
- Fondu enchaîné entre les morceaux (crossfade), réglable de 0 à 10 secondes.
- Normalisation du volume, pour que tous les morceaux sonnent à peu près aussi fort.
- Égaliseur.

**Intégration Android**

- Notification avec pochette et contrôles, et contrôles sur l'écran de verrouillage.
- Boutons des écouteurs filaires et Bluetooth (pause, suivant, précédent).
- Pause automatique quand on débranche les écouteurs ou qu'un appel arrive, reprise après l'appel.
- Le volume baisse un instant pendant une notification ou un GPS, puis remonte.
- Compatible Android Auto (plus tard).

## 7. Paramètres

| Rubrique | Réglages |
| --- | --- |
| Téléchargement | Qualité MP3 (128, 192, 320 kbit/s), Wi-Fi seulement, téléchargements simultanés (1 à 3), intégrer la pochette |
| Stockage | Dossier de destination, espace utilisé, rescanner le dossier, vider le cache |
| Écoute en ligne | Qualité du streaming (économie de données ou haute), SponsorBlock activé ou non |
| Lecteur | Fondu enchaîné, normalisation du volume, égaliseur, reprise auto au branchement des écouteurs |
| Apparence | Thème clair, sombre ou système, couleurs dynamiques Material You |
| Moteur | Version de yt-dlp, bouton « Mettre à jour yt-dlp », mise à jour auto au lancement |
| Données | Exporter et importer bibliothèque et playlists, effacer l'historique de recherche |
| Mise à jour de l'app | Vérifier s'il existe une nouvelle version sur GitHub et la télécharger |
| À propos | Version de l'app, licences des bibliothèques utilisées |

## 8. Exigences techniques et architecture

L'app est entièrement native Android (Kotlin + Jetpack Compose) et ne dépend d'aucun serveur : elle parle directement à YouTube depuis le téléphone.

&#91;embedded content: trajet du son · en ligne ou téléchargé\]

Un son écouté en ligne va directement au lecteur ; un son téléchargé passe par yt-dlp et finit en MP3 dans le dossier, que le lecteur lit ensuite hors ligne.

| Composant | Technologie | Rôle |
| --- | --- | --- |
| Interface | Kotlin, Jetpack Compose, Material 3 | 4 onglets : Recherche, Bibliothèque, Playlists, Téléchargements + mini-lecteur |
| Recherche et flux en ligne | NewPipeExtractor | Résultats YouTube rapides, lien du flux audio, sans clé d'API |
| Téléchargement | youtubedl-android (yt-dlp + ffmpeg embarqués) | Extraction audio, conversion MP3, métadonnées, pochette |
| Tâches de fond | WorkManager + service au premier plan | File de téléchargement qui survit à la fermeture de l'app |
| Lecteur | Media3 ExoPlayer + MediaSessionService | Lecture locale et en ligne, aléatoire, répétition, notification, écouteurs |
| Données | Room (SQLite) | Morceaux, playlists, ordre, compteurs d'écoute, historique |
| Fichiers | MediaStore, dossier `Musique/Tunz/` | MP3 visibles et lisibles par les autres apps |
| Images | Coil | Affichage des miniatures et pochettes |
| Build | Gradle, GitHub Actions | Compilation, signature et publication de l'APK |

**Permissions Android :** Internet, notifications, service au premier plan (lecture et téléchargement), accès aux fichiers audio pour le rescannage. Rien d'autre.

## 9. Distribution via GitHub

Le code vit dans un dépôt GitHub, et chaque nouvelle version produit automatiquement un APK téléchargeable dans l'onglet Releases.

1. On pousse le code et on crée un tag de version (ex. `v1.0.0`).
2. GitHub Actions compile l'app, la signe et publie l'APK dans une Release.
3. Sur le téléphone, on télécharge l'APK depuis la page Releases et on l'installe (autoriser « sources inconnues » une fois).
4. Les versions suivantes s'installent par-dessus, sans perdre la bibliothèque ni les playlists.

**Points à respecter**

- **Toujours la même clé de signature** : une clé générée une fois et stockée dans les secrets GitHub. Sans ça, Android refuse la mise à jour et il faut désinstaller (et perdre ses données).
- **Un APK par architecture** : l'app embarque Python et ffmpeg, donc l'APK fait plusieurs dizaines de Mo. On publie un APK `arm64-v8a` (presque tous les téléphones récents) et un `armeabi-v7a` pour les vieux.
- **Dépôt privé ou public** : à choisir. En public, ne pas mettre de nom ou logo qui imite YouTube.
- **Pas de Play Store** : Google y refuse les apps qui téléchargent depuis YouTube.

## 10. Contraintes, risques et limites

Le plus gros risque est que YouTube change son fonctionnement et casse la recherche ou le téléchargement ; l'app doit donc pouvoir mettre à jour son moteur sans nouvelle version.

| Risque | Impact | Parade |
| --- | --- | --- |
| YouTube modifie son site | Recherche ou téléchargement en panne | Mise à jour de yt-dlp depuis l'app ; NewPipeExtractor mis à jour dans une nouvelle version de l'app |
| yt-dlp demande un moteur JavaScript (Deno) pour YouTube depuis fin 2025 | Formats manquants, erreurs « Sign in to confirm you're not a bot » | À valider en premier : embarquer un moteur JS compatible Android ou suivre la solution adoptée par Seal |
| Blocage anti-robot par YouTube | Échecs ponctuels | Message clair, bouton réessayer, option d'import de cookies plus tard |
| Taille de l'APK (Python + ffmpeg) | APK lourd, environ 60 à 100 Mo | Un APK par architecture |
| Liens de streaming qui expirent (quelques heures) | Lecture en ligne qui coupe après une longue pause | Récupérer un nouveau lien automatiquement |
| Android tue l'app en arrière-plan | Téléchargement interrompu | Service au premier plan avec notification |
| Perte des données à la désinstallation | Playlists perdues | Export/import et rescannage du dossier |

**Cadre légal**

- Télécharger ou lire YouTube hors du lecteur officiel est contraire aux conditions d'utilisation de YouTube.
- Les morceaux restent soumis aux droits d'auteur : usage privé uniquement, pas de redistribution des MP3.
- L'app est un outil perso, pas destinée à être publiée ou monétisée.

**Exigences de qualité**

- Android 10 minimum.
- Interface en français.
- Lancement de l'app en moins de 2 secondes, défilement fluide avec 2 000 morceaux.
- Aucune collecte de données, aucun compte, aucun tracker.

Sources : [annonce yt-dlp sur les moteurs JavaScript](https://github.com/yt-dlp/yt-dlp/issues/15012), [exemple d'erreur dans Seal](https://github.com/JunkFood02/Seal/issues/2543).

## 11. Priorisation

On construit en trois étapes : une V1 utilisable au quotidien, puis le confort, puis les extras.

| Étape | Contenu | Prêt quand |
| --- | --- | --- |
| **V1 — utilisable** | Recherche, écoute en ligne, téléchargement MP3 avec pochette, bibliothèque avec renommage des MP3, playlists (créer, ajouter, retirer, réordonner), lecteur avec aléatoire et les 3 modes de répétition, arrière-plan et notification, mise à jour de yt-dlp, build GitHub | On peut remplacer son app de musique au quotidien |
| **V2 — confort** | File d'attente complète, favoris et playlists auto, minuteur de sommeil, téléchargement de playlists YouTube, sélection multiple, export/import, rescannage, SponsorBlock, Wi-Fi seulement | L'app est agréable sur la durée |
| **Plus tard** | Fondu enchaîné, normalisation, égaliseur, vitesse de lecture, statistiques d'écoute, paroles, Android Auto, widget d'écran d'accueil, vérification des mises à jour de l'app | Selon les envies |

**Questions ouvertes**

- Nom de l'app : Tunz (décidé).
- Dépôt GitHub public ou privé ?
- Qualité MP3 par défaut : 192 ou 320 kbit/s ?
- Faut-il les paroles (lyrics) en V2 ?
