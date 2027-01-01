# Feuille de route

**But : une release candidate complète (V1 à V9) avant la visite d'installation.** Les lunettes étant indisponibles d'ici là, aucun lot n'attend un test matériel.

Une case cochée signifie « implémenté **et** compilé avec tests automatiques réussis ». Elle ne dit rien du fonctionnement sur les lunettes : voir [TESTING.md](TESTING.md).

Priorités : **P0** indispensable à la visite, **P1** attendu dans la RC, **P2** seulement si le temps le permet. Un P2 ne retarde jamais la RC.

## Plan d'exécution

Branche `dev/rc1`, créée depuis `docs/cadrage-projet`. Boucle autonome : petit commit, push sur le fork, CI, correction, suite. Fusion dans `main` uniquement pour publier.

| Lot | Contenu | Versions | Dépend de toi ? |
|---|---|---|---|
| A | CI, APK release, simulation, SDK paramétrable | V1 | Non. La signature permanente s'active dès que les secrets existent |
| B | Journal, machine à états, intention, arbitre | socle de V4, V5, V6 | Non |
| C | Français, commandes, Vosk | V2 | Non |
| D | Mode simplifié, notifications, redémarrage | V3, V4, V5 | Non |
| — | **Session POCO n° 1** | | Oui : APK Simulation et casque Bluetooth |
| E | Reconnexion, signaux sonores et vocaux | V6, V7 | Non |
| F | Gemini, appels, réseau, énergie | V8, V9 | Non |
| G | Diagnostic complet, RC1, kit de visite | V9 | Non |
| — | **Session POCO n° 2**, puis visite | | Oui |

Les lots E à G continuent sans attendre la session POCO n° 1. Ses résultats sont intégrés à leur arrivée.

**Règles anti-dérive**
- Si une fonction de MockDeviceKit résiste à deux tentatives sérieuses, la remplacer par un fake simple.
- Pas de module Gradle supplémentaire, pas d'injection de dépendances, pas de base de données.
- Extraire de `Engine.kt` uniquement ce qui doit être testé.

---

## Lot A — V1 : livraison fiable

### Coexistence avec Tupo Vision (P0, premier commit)
- [ ] `applicationId` = `fr.mvfr.assistant`, schéma de retour `mvfr`, `namespace` inchangé
- [ ] Nom et icône distincts de Tupo Vision
- [ ] La CI vérifie l'identifiant et le schéma dans l'APK produit
- [ ] Premier APK téléchargeable dès ce commit, sans attendre la suite du lot

### CI (P0)
- [ ] `build.yml` se déclenche sur `main` **et** `dev/rc1`, en gardant son nom et son compteur
- [ ] Sur `dev/rc1` : tests, compilation, APK en artifacts, aucune release, aucune écriture dans le dépôt
- [ ] Sur `main` seulement : job de publication séparé, seul à disposer de `contents: write`
- [ ] Une exécution sur `dev/rc1` n'annule jamais celle de `main` (groupe de concurrence par branche)
- [ ] `versionCode = GITHUB_RUN_NUMBER × 10 + indice de variante`, vérifié dans l'APK produit
- [ ] Noms explicites `MVFR-<versionCode>-<variante>-<sdk>.apk` ; variante et commit affichés dans l'application
- [ ] `assembleRelease` pour l'utilisatrice, à la place du build debug
- [ ] Échec sur `main` si l'empreinte diffère de `SIGNING_CERT_SHA256` ; `CLE-JETABLE` dans le nom si les secrets manquent
- [ ] Actions figées par SHA, empreinte de la distribution Gradle vérifiée (P1)
- [ ] `conversation-memory-build.yml` laissé intact ; suppression proposée dans [CLAUDE.md](CLAUDE.md)

### Simulation (P0)
- [ ] Variante `debug` avec suffixe `.sim`, nom et icône distincts, schéma de retour distinct
- [ ] MockDeviceKit en `debugImplementation` ; la CI vérifie son **absence** de l'APK release
- [ ] Panneau « Simulation » : mettre et retirer, plier et déplier, allumer et éteindre, double-tap, bouton de capture, appui long
- [ ] Caméra du téléphone et micro du téléphone utilisables avec Gemini Live
- [ ] Un casque Bluetooth ordinaire accepté à la place des lunettes pour l'audio, **en simulation uniquement** (`RemoteControl.glassesName` filtre aujourd'hui par nom)

### SDK Meta (P0)
- [ ] Commit 1 : version unique paramétrable pour les modules `mwdat`, `mwdat-inputs` compris, sans changer de version
- [ ] Commit 2, isolé : 1.2.0 compilé à chaque exécution en variante ; **1.0.1 reste la version par défaut**, car éprouvée par Tupo Vision sur les lunettes cibles
- [ ] Étiquette `base-v1` : comportement d'origine, signé, avant tout changement fonctionnel. Source de l'APK `ORIGINE`

**Terminé quand** : un push sur `dev/rc1` fournit un APK release et un APK Simulation téléchargeables, sans release publiée.

---

## Lot B — Socle

### Journal (P0, en premier)
- [ ] Événements typés, sans texte libre ; fichier borné, conservé après un arrêt du processus
- [ ] Dernière raison de fermeture donnée par Android (`ApplicationExitInfo`)
- [ ] Partage Android du journal ; test automatique prouvant qu'une clé ou une transcription n'y entre pas

### Machine à états (P0)
- [ ] `Standby.kt` : états, événements et effets purs ; tests de toutes les transitions
- [ ] Intention de veille persistée, distincte de l'état
- [ ] `Engine.arm`, `disarm`, `deviceLost`, `serviceLost` et `waitForStart` branchés dessus
- [ ] Interrupteur « Mode de compatibilité » : comportement d'origine

### Déclencheurs (P0)
- [ ] `Triggers.kt` : arbitre pur étendant `RemoteControl.Gate`, avec tests de doublons et de concurrence
- [ ] Statut par déclencheur : désactivé, indisponible et pourquoi, à confirmer, opérationnel, dernier événement
- [ ] Double-tap Meta : essais non limités à trois, délais croissants, pause traitée comme une attente, rattachement quand `donState` change
- [ ] Touche média « Suivant » séparée du double-tap Meta
- [ ] Spotify exclusif du double-tap Meta, avec explication dans les réglages
- [ ] Bouton de capture, désactivé par défaut (P1)
- [ ] Règle de disponibilité réelle de [CLAUDE.md](CLAUDE.md), testée pour chaque combinaison

### Tests (P0)
- [ ] `kotlinx-coroutines-test` et `mockwebserver`, en dépendances de test uniquement
- [ ] Annulation et concurrence : départ pendant un arrêt, double départ, déconnexion pendant la connexion

**Terminé quand** : le test « connecté, conversation, étui, retour » passe sur JVM, sans relance de conversation.

---

## Lot C — V2 : français

- [ ] P0 — Textes dans `values` (français) et `values-en`, sans texte en dur restant
- [ ] P0 — Défauts : `fr-FR`, Gemini, Gemini Live, vidéo continue, micro des lunettes, double-tap actifs ; commande vocale de veille, micro du téléphone en veille et Spotify inactifs
- [ ] P0 — Les défauts ne s'appliquent qu'à une installation neuve ; un choix enregistré n'est jamais écrasé
- [ ] P0 — Commandes françaises avec accents, apostrophes droites et typographiques, formes de politesse : démarrer, arrêter, photo, « qu'est-ce qu'il y a devant moi », « lis ce texte »
- [ ] P0 — Modèle `vosk-model-small-fr-0.22` vérifié par SHA-256, grammaire française, choix selon la langue
- [ ] P1 — Phrases à rejeter testées : négations, questions, phrases voisines
- [ ] P1 — Modèle anglais conservé si la taille de l'APK reste raisonnable, sinon anglais par la reconnaissance Android
- [ ] P1 — Voix française choisie, avec message clair si elle manque

Le modèle Vosk français est annoncé à environ 24 % d'erreurs de mots en usage général. Une grammaire courte réduit ce problème, mais seul un essai réel le dira.

---

## Lot D — V3, V4, V5 : usage quotidien

### V3 Mode simplifié (P0)
- [ ] Un écran : un état en très grand, un seul bouton Parler / Arrêter
- [ ] Contraste élevé, grandes polices respectant le réglage système, compatible TalkBack
- [ ] Réglages regroupés derrière « Réglages avancés », sans accès accidentel
- [ ] Aucun message technique affiché ou prononcé à l'utilisatrice
- [ ] Historique des conversations désactivé par défaut

### V4 Notification (P0)

| État | Texte | Action |
|---|---|---|
| En attente | « En attente de connexion aux lunettes » | Désactiver |
| Désactivé | « Appuyez ici pour réactiver votre assistant » | Activer |
| Prêt | « Double-tapez la branche pour parler » | Parler, Désactiver |
| Conversation | « Gemini vous écoute et reçoit les images des lunettes » | Arrêter |
| Erreur | Cause en français simple | Réessayer |

- [ ] Le texte « Prêt » suit le déclencheur opérationnel : sans geste disponible, il invite à toucher « Parler »
- [ ] « Conversation » n'apparaît que lorsque Gemini écoute réellement
- [ ] « Activer » et « Parler » fonctionnent sans ouvrir l'application
- [ ] Démarrage et arrêt rapprochés du service sans plantage

### V5 Redémarrage (P0)
- [ ] Récepteur `BOOT_COMPLETED` : si la veille était voulue, notification « Votre téléphone a redémarré. Appuyez ici pour réactiver votre assistant. »
- [ ] Même chemin après une mise à jour de l'application (`MY_PACKAGE_REPLACED`)
- [ ] Aucun micro ni caméra sans appui

**Session POCO n° 1** : séries P et U de [TESTING.md](TESTING.md).

---

## Lot E — V6, V7 : étui et retours

### V6 Reconnexion (P0)
- [ ] Écoute de `Wearables.devicesMetadata` : lien, port, charnière, batterie
- [ ] À la déconnexion : tout s'arrête sauf le service et la notification
- [ ] Au retour : nouvelle session, déclencheurs rattachés, annonce selon la disponibilité réelle
- [ ] Recours unique `reset()` + `initialize()` par épisode, puis message demandant d'éteindre et rallumer les lunettes
- [ ] Initialisation du SDK réessayée après un échec
- [ ] Tests simulés : 30 s, 30 min, plusieurs heures, coupures répétées, retour sans port

### V7 Signaux (P0)
- [ ] Départ sur `LiveEvents.onReady` ; attente signalée si la connexion dépasse 2 s
- [ ] Arrêt après fermeture réelle du micro et de la caméra
- [ ] « Lunettes prêtes », « Lunettes connectées », « Lunettes déconnectées », erreurs, batterie faible
- [ ] Sons et voix réglables séparément ; annonces regroupées si les coupures se répètent
- [ ] Rien n'est prononcé par le haut-parleur du téléphone sans réglage explicite

---

## Lot F — V8, V9 : Gemini et fiabilité

### V8 Gemini (P0)
- [ ] `speechConfig.languageCode` = `fr-FR` ; consigne pensée pour la DMLA : réponses courtes, texte lu fidèlement, doute exprimé, aucune garantie de sécurité
- [ ] Modèle Live réglable, avec repli sur un modèle disponible si celui choisi disparaît
- [ ] Messages distincts et prononcés : quota, clé refusée, réseau absent, service indisponible
- [ ] Fermeture `1008` par inactivité traitée comme une fin normale
- [ ] Contraintes contractuelles documentées, aucune facturation activée

### V9 Fiabilité (P0 sauf mention)
- [ ] Wake lock limité à la conversation
- [ ] Appel entrant : conversation arrêtée proprement, veille conservée
- [ ] Perte réseau : reconnexion bornée, puis arrêt annoncé
- [ ] Arrêt automatique après un long silence, réglable
- [ ] Aide dans l'application pour les réglages HyperOS
- [ ] P1 — Consommation mesurée en veille sur le POCO

---

## Lot G — Diagnostic et RC

### Écran de diagnostic (P0)
Chaque ligne affiche **Vérifié à hh:mm**, **Annoncé par le SDK** ou **Non vérifiable**.

- [ ] Versions : application, variante, Android, SDK Meta, Meta AI, firmware si fourni
- [ ] Permissions, enregistrement Meta, détection et connexion des lunettes, port, charnière, batterie
- [ ] Caméra : session, images réellement reçues, résolution, âge de la dernière image
- [ ] Audio : micro effectivement utilisé, routage Bluetooth
- [ ] Déclencheurs : statut de chacun, derniers événements reçus
- [ ] Vosk, service, veille, Gemini et modèle, erreurs réseau et quotas
- [ ] Dernière déconnexion et sa cause, tentatives de reconnexion

### Tests en un appui (P0)
- [ ] Voix française, micro, gestes, photo, flux vidéo, connexion Gemini, commandes locales
- [ ] Réinitialiser la session Meta, relancer la veille
- [ ] Partager le journal

Chaque test est limité dans le temps, rend le matériel dans l'état initial et signale s'il consomme du quota Gemini.

### Release candidate (P0)
- [ ] Revue complète du code de `dev/rc1`
- [ ] Kit de visite : quatre APK aux noms explicites (voir [docs/SIGNATURE.md](docs/SIGNATURE.md))
- [ ] Mises à jour entre variantes testées
- [ ] Textes de [GUIDE_INSTALLATION.md](GUIDE_INSTALLATION.md) alignés sur l'application réelle
- [ ] Fusion dans `main`, release publiée

**Session POCO n° 2**, puis visite : série L de [TESTING.md](TESTING.md).

---

## Après la visite (P2)
- Association par `CompanionDeviceManager`, si la veille s'avère trop souvent tuée
- Micro intégré au flux caméra (`audioCodec`), si le Bluetooth vocal dégrade l'image. Attention : il coupe les haut-parleurs des lunettes ([#244](https://github.com/meta/meta-wearables-dat-android/issues/244))
- Canal bêta privé de Meta, si Developer Mode se désactive trop souvent
- Widget d'écran d'accueil

## Risques suivis

| Risque | Effet | Parade prévue |
|---|---|---|
| Double-tap Meta indisponible sur Gen 2 | Pas de geste natif | Touche média, Spotify, bouton de capture, Vosk, notification |
| Developer Mode se coupe ou exige une vérification | Aucune session avec les lunettes | Ne pas y toucher tant qu'il fonctionne ; vérification d'identité en recours |
| La liaison de notre application échoue | Aucune session avec notre application | Relier Tupo Vision, resté installé |
| Changement de téléphone ou de compte Meta | Nouvelle association, voire réinitialisation d'usine | Garder le téléphone et le compte qui fonctionnent avec Tupo Vision |
| HyperOS tue le service | Veille perdue | Réglages système, notification de réactivation, raison de fermeture dans le journal |
| Photo ou vidéo dégradée avec le micro Bluetooth | Réponses imprécises | APK SDK 1.2.0, micro du téléphone |
| Quota gratuit trop bas | Assistant muet en cours de journée | Modèle réglable, message clair |
| Conditions Gemini dans l'EEE | Usage gratuit douteux | Décision du mainteneur |
