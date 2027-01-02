# Tests

## Les quatre statuts

Ils ne se déduisent jamais l'un de l'autre.

| Statut | Signifie | Preuve exigée |
|---|---|---|
| **Implémenté** | Le code existe | Commit |
| **Compilé** | La CI a produit un APK | Numéro d'exécution |
| **Tests auto** | Des tests couvrent ce comportement et passent | Nom du test, numéro d'exécution |
| **Validé matériel** | Constaté sur un appareil réel | Date, `versionCode`, appareil, versions Meta AI et firmware |

Valeurs : `oui`, `partiel`, `non`, `—` (sans objet). Une validation matérielle précise toujours **POCO** ou **lunettes**. Une simulation réussie n'est pas une validation sur lunettes.

## État au 1er janvier 2027

Référence : exécution CI [53212476803](https://github.com/lucas-teks/meta_vision_fr/actions/runs/53212476803), commit `3996896`. « Émulateur » renvoie à la série E : l'application s'exécute réellement, mais avec des lunettes simulées et un faux serveur Gemini.

| Fonction | Implémenté | Compilé | Tests auto | Émulateur | Validé matériel |
|---|---|---|---|---|---|
| Machine à états, intention persistée | oui | oui | oui, `StandbyTest` | oui | POCO, simulation |
| Arbitre, disponibilité réelle | oui | oui | oui, `TriggersTest` | oui | POCO, simulation |
| Double-tap Meta Inputs | oui | oui | non | oui | non |
| Touche média « Suivant » | oui | oui | partiel | oui, sans son Bluetooth | POCO, casque Sony |
| Raccourci Spotify | oui | oui | partiel, détection de lecture | non | non |
| Bouton de capture | oui | oui | non | non | non |
| Commandes vocales hors ligne en français | oui | oui | partiel, analyse du texte | non | POCO, reconnaissance seule |
| Gemini Live, audio et vidéo | oui | oui | partiel, message d'ouverture et fermetures | partiel, faux serveur sans réponse | POCO, simulation |
| Prévenir sans attendre de question (vidéo proactive) | oui | non | oui, message d'ouverture et consignes | à lancer, demande seulement | non |
| Repli de modèle, quota, clé, réseau | oui | oui | oui, `GeminiLiveTest` | non | non |
| Gemini standard, erreurs et reprises | oui | oui | oui, HTTP simulé | non | non |
| Photo autonome, courte vidéo | oui | oui | partiel | non | non |
| Retour après l'étui | oui | oui | oui | oui, quelques secondes seulement | POCO, simulation, moins d'une minute |
| Notification interactive | oui | oui | non | partiel, affichage et « Activer » | POCO, simulation |
| Reprise après redémarrage ou arrêt forcé | oui | oui | non | oui | POCO, redémarrage seulement |
| Signaux sonores et annonces | oui | oui | partiel | journal seulement, son non écouté | POCO, simulation |
| Appel entrant, perte du son | oui | oui | non | non | non |
| Écran quotidien, réglages, diagnostic | oui | oui | non | oui, captures relues | non |
| Journal sans secret | oui | oui | oui | oui | non |
| Mises à jour entre les quatre APK | oui | oui | — | oui, signées avec une clé de test commune | non |
| Signature permanente | oui | oui, `v1.0.19` | contrôle de l'empreinte en CI | — | non |
| Coexistence avec Tupo Vision | oui | oui, identifiant et schéma contrôlés | — | non | non |

**Premier essai sur le POCO, le 2 janvier 2027**, en Wi-Fi 6, sans carte SIM : avec l'APK 0140, la liste des modèles Gemini n'a pas pu être lue, quelle que soit la clé. Avec l'APK 0170, qui essaie toutes les adresses de Google en commençant par IPv4, la connexion se fait (rapporté par le mainteneur). L'IPv6 du Wi-Fi est donc la cause probable, sans preuve directe. 

**Séance guidée sur le POCO, le 2 janvier 2027** (`versionCode` 170, Android 15, Meta AI 304.1.0.26.160, lunettes simulées, casque Sony WH-1000XM5), d'après le journal et le mainteneur :
- 10 conversations avec le vrai Gemini Live, de 1 à 267 secondes, son et micro par le casque. Départs par bouton, notification et double-tap simulé.
- Départ depuis la notification après 20 minutes de veille : réussi. Le casque s'était éteint entre-temps, l'application est passée au micro du téléphone.
- Étui simulé et redémarrage : réussis.
- **Échec : la touche « Suivant » du casque n'était jamais reçue.** Android transmet les touches Bluetooth sans heure et notre filtre les rejetait. Corrigé dans `v1.0.19` : le départ fonctionne, écran verrouillé compris.
- **Échec restant avec `versionCode` 190 : le même geste n'arrêtait pas la conversation.** Il arrivait, mais l'application le refusait car le son venait de quitter le casque. Corrigé, à revérifier. Le geste « raccrocher » du casque arrête aussi la conversation, à vérifier.
- Arrêt à la voix pendant une conversation Live : réussi (`versionCode` 190).
- Avec `versionCode` 220, installé **par-dessus** le 190 : clé, réglages et veille conservés. Première mise à jour constatée sur un vrai téléphone.
- Geste du casque Sony avec `versionCode` 220 : glisser vers l'avant démarre, double-tap arrête, téléphone verrouillé compris. C'est le fonctionnement du casque : hors conversation, son double-tap envoie « Lecture », que l'application ignore ; en conversation, il raccroche, et le glissé n'envoie rien.
- Application fermée trois fois **par le mainteneur** depuis les applications récentes : l'assistant s'arrête, et rouvrir l'application rétablit la veille. Aucune fermeture spontanée par HyperOS constatée à ce jour, mais aucune longue veille non plus (P11, P22).
- `gemini-4-live`, choisi dans les réglages : conversation réussie (rapporté par le mainteneur, `versionCode` 190).
- « Dis-moi dès que tu aperçois le piano », avec `gemini-4-live` : l'assistant n'a jamais parlé de lui-même (rapporté par le mainteneur). L'application n'activait pas la vidéo proactive et ses consignes interdisaient de parler sans question. Un réglage l'active désormais, coupé par défaut ; à essayer (P24).
- Photo simulée : `CAPTURE_FAILURE`, cause non vérifiée, sans effet sur les conversations.

**Hors tableau** : Tupo Vision, l'application d'origine, a fonctionné sur les lunettes cibles (rapporté par le mainteneur, fonctions essayées non précisées). Cela valide l'environnement (compte, Developer Mode, firmware, SDK 1.0.1), **pas notre code**.

## Trois niveaux de test

1. **Automatique (A, E)** : JVM et émulateur, dans la CI, à chaque push.
2. **POCO sans lunettes (P, U)** : APK Simulation et casque Bluetooth, ou APK release.
3. **Lunettes (L)** : session unique, pendant la visite.

---

## A — Tests automatiques sur JVM

| N° | Sujet | Où |
|---|---|---|
| A1 | Transitions de la machine à états, événements inattendus compris | `StandbyTest` |
| A2 | Déconnexion pendant chaque état, retour, aucune conversation relancée | `StandbyTest` |
| A3 | Doublons entre canaux, appui pendant un démarrage ou un arrêt, arrêt manuel toujours accepté | `TriggersTest` |
| A4 | Annonce selon la disponibilité réelle ; panne d'un déclencheur sans effet sur les autres | `TriggersTest` |
| A5 | Journal sans clé, jeton, adresse ni numéro | `TriggersTest` |
| A6 | Commandes françaises : accents, apostrophes, politesse, négations rejetées | `RemoteControlTest` |
| A7 | Fin d'une connexion Live : quota, clé, modèle retiré, `1008`, réseau | `GeminiLiveTest` |
| A8 | Gemini standard : 400, 401, 403, 429, 503, réponse illisible | `ConversationTest` |
| A9 | APK : identifiant, schéma de retour, `versionCode`, empreinte, absence de MockDeviceKit | étape « Verify » de la CI |
| A10 | Ordre des adresses de Google, cause d'un échec réseau | `NetworkTest` |

**Non couvert** : l'enchaînement réel des coroutines de `Engine.kt`. La série E l'exerce, sans en prouver toutes les combinaisons.

## E — Émulateur, dans la CI

Script : [tools/smoke/smoke.py](tools/smoke/smoke.py). Android 14, sans Bluetooth ni son.

| N° | Scénario | Attendu |
|---|---|---|
| E1 | Installation, clé saisie, veille activée | Lunettes simulées connectées, double-tap opérationnel, annonce, service au premier plan |
| E2 | Double-tap, conversation, double-tap | Images et son envoyés au serveur, arrêt, veille rétablie |
| E3 | Étui pendant une conversation, puis retour | Arrêt, service conservé, gestes rétablis, aucune conversation relancée |
| E4 | Écran éteint : départ, puis appui simple | Départ, arrêt |
| E5 | Processus tué | Invitation à réactiver ; rouvrir l'application suffit |
| E6 | Redémarrage | Invitation, rien ne tourne, un appui sur la notification rétablit tout |
| E7 | Les quatre APK installés l'un sur l'autre ([updates.py](tools/smoke/updates.py)) | Clé, réglages et veille voulue conservés ; numéro inférieur refusé |
| E9 | Touche « Suivant » | Reçue par l'application, refusée faute de son Bluetooth |
| E8 | Clé fausse, puis mode avion | Google répond et refuse la clé ; sans réseau, la cause est affichée et notée au journal |

---

## P — POCO sans lunettes

Le **casque Bluetooth** joue le micro et les haut-parleurs des lunettes. L'**appareil photo arrière** du POCO joue leur caméra. Le panneau **Simulation** joue les gestes et l'étui. Meta AI et les lunettes ne sont pas nécessaires.

### Préparation, une seule fois

1. **Application** : installer `MVFR-SIMULATION-….apk` depuis la [dernière release](https://github.com/lucas-teks/meta_vision_fr/releases/latest) et ouvrir **Assistant SIMULATION**.
2. **Autorisations** : toucher **Autoriser** et tout accepter : appareil photo et micro (« Lorsque vous utilisez l'application »), appareils à proximité, notifications. Saisir la clé Gemini. L'écran noir à gros bouton apparaît quand toutes les lignes sont cochées.
3. **Casque** : allumé, sur la tête, connecté au POCO **et à lui seul** (le déconnecter de l'ordinateur et des autres téléphones). Dans sa fiche Bluetooth Android, « Appels » et « Audio multimédia » sont activés. Sur un casque Sony, couper « Speak-to-Chat » : cette fonction interrompt le son dès que l'on parle.
4. **POCO** : maintenir le doigt sur **Réglages avancés**, en bas de l'écran noir. Dans **Fiabilité**, ouvrir **Démarrage automatique** et autoriser l'application, puis **Batterie et autorisations** et choisir « Aucune restriction ».

### Séance guidée, 35 minutes

Le casque reste allumé et porté du début à la fin. Compter 7 conversations : le palier gratuit relevé en autorise 20 par jour. Pour chaque étape, noter « oui », « non » ou ce qui surprend.

| Étape | Faire | Doit se produire | N° |
|---|---|---|---|
| 1. Son et micro | **Réglages avancés > Diagnostic**. Toucher **Signaux sonores**, puis **Voix française**, puis **Micro** et parler 4 secondes | Notes et phrase dans le casque. Sous **Micro** : « Bluetooth, niveau … » | — |
| 2. Première conversation | Revenir à l'écran noir. **Activer**, puis **Parler**. Attendre les **deux notes montantes**, viser un objet avec le dos du téléphone, demander « Qu'est-ce que tu vois ? ». Finir avec **Arrêter** | « Lunettes prêtes », réponse juste en français dans le casque, puis deux notes descendantes | P1, P3 |
| 3. Double-tap simulé | **Réglages avancés**, tout en bas, panneau **Simulation** : **Double-tap**, parler, encore **Double-tap** | Départ, puis arrêt | P4 |
| 4. Geste du casque | Commande « piste suivante » du casque (Sony WH-1000XM5 : glisser un doigt vers l'avant sur l'oreillette droite), parler, recommencer | Départ, puis arrêt. Un échec ici n'est pas bloquant : le noter | P4 |
| 5. Notification | Revenir à l'accueil du téléphone, abaisser le volet, toucher **Parler**, puis **Arrêter** | Même résultat que l'étape 2 | P7 |
| 6. Écran verrouillé | Panneau **Simulation** : toucher **Délai : aucun**, qui devient **Délai : 10 secondes**. Toucher **Double-tap** et verrouiller aussitôt. Parler après les notes. Arrêter depuis la notification de l'écran verrouillé. Laisser verrouillé 10 minutes, puis refaire une conversation depuis cette notification | Les deux conversations fonctionnent, écran verrouillé | P8 |
| 7. Étui | Remettre **Délai : aucun**. Lancer une conversation, puis **Plier (étui)** et **Éteindre**. Attendre 30 secondes. **Allumer**, **Déplier**, **Mettre** | La conversation s'arrête, « En attente des lunettes », puis « Lunettes prêtes ». Aucune conversation ne repart seule | P9, P12 |
| 8. Redémarrage | Redémarrer le POCO, le déverrouiller, toucher **Activer** dans la notification | L'assistant redevient prêt | P14 |
| 9. Journal | **Réglages avancés > Diagnostic > Partager le journal**, et s'envoyer le fichier | Fichier `journal-assistant-….txt` | P21 |

**À faire plus tard** : P11 et P22 la nuit, P23 sur un partage de connexion, les autres si le temps le permet. P17 exige une carte SIM : il se fait pendant la visite (L17).

### Liste complète

Dans ce tableau, « plier » veut dire **Plier (étui)** puis **Éteindre**, et « déplier » veut dire **Allumer**, **Déplier**, puis **Mettre**. **Ce que rien ne remplace** : la réaction réelle des lunettes, leur firmware et la cohabitation vidéo plus micro sur une même liaison.

| N° | Scénario | Étapes | Attendu | Signal attendu | Résultat |
|---|---|---|---|---|---|
| P1 | Conversation Live | Parler au téléphone en filmant un objet | Réponse en français décrivant l'objet | Départ **après** la connexion | |
| P2 | Conversations successives | 5 départs et arrêts | 5 succès | Départ et arrêt à chaque fois | |
| P3 | Audio Bluetooth | Refaire P1 avec le casque | Micro et voix dans le casque ; le diagnostic le confirme | Dans le casque | |
| P4 | Double-tap simulé | Panneau Simulation, puis touche « Suivant » du casque | Départ, puis arrêt | Départ, arrêt | |
| P5 | Double canal | Les deux gestes presque ensemble | Un seul départ | Un seul | |
| P6 | Commandes vocales | Activer Vosk, démarrer et arrêter à la voix, puis parler normalement 2 min | Commandes reconnues, aucun départ involontaire | Départ, arrêt | |
| P7 | Notification | Chaque action, application fermée | L'état suit en moins de 2 s | Selon l'état | |
| P8 | Écran verrouillé | Verrouiller, attendre 10 min, démarrer, parler, arrêter | Identique à P1 | Départ, arrêt | |
| P9 | Étui court | Plier 30 s, déplier | Attente, puis prêt | « Lunettes prêtes » | |
| P10 | Étui moyen | Plier 30 min, téléphone verrouillé | Idem | « Lunettes prêtes » | |
| P11 | Étui long | Plier toute une nuit | Idem, ou notification de réactivation fonctionnelle | « Lunettes prêtes » | |
| P12 | Coupure en conversation | Plier pendant une réponse, déplier | Arrêt ; pas de reprise seule | « Lunettes prêtes » au retour | |
| P13 | Aucun geste disponible | Désactiver tous les déclencheurs | Pas de « Lunettes prêtes » ; le bouton fonctionne | « Utilisez le bouton du téléphone » | |
| P14 | Redémarrage | Veille active, redémarrer, déverrouiller | Notification ; un appui rétablit la veille | — | |
| P15 | Perte réseau | Mode avion pendant une conversation, puis rétablir | Arrêt annoncé, veille conservée | Message réseau | |
| P16 | Clé refusée | Saisir une clé fausse, démarrer | Message distinct, pas de boucle | « La clé Gemini est refusée » | |
| P17 | Appel entrant | Recevoir un appel pendant une conversation | Conversation arrêtée, appel normal, veille conservée | — | |
| P18 | Service tué | Balayer l'application ; puis forcer l'arrêt | Reprise, ou un appui suffit ; raison visible dans le journal | — | |
| P19 | Rien hors conversation | Veille 10 min, Vosk désactivé | Pas de voyant micro ni caméra d'Android | — | |
| P20 | Accessibilité | Grande police, TalkBack | Tout est lisible et utilisable | — | |
| P21 | Journal | Partager après P1 à P18, relire | Utile, sans clé, phrase prononcée ni image | — | |
| P22 | Batterie | Veille 8 h, lunettes simulées absentes | Consommation notée | — | |
| P23 | Réseau mobile, sans carte SIM | POCO sur le partage de connexion d'un autre téléphone en 4G ou 5G, 3 conversations, dont une en marchant | Réponses sans coupure ; relever la consommation de l'application dans les réglages Android | Départ, arrêt | |
| P24 | Prévenir sans question | **Réglages avancés > Caméra**, activer **Prévenir sans attendre de question**. Demander « Dis-moi dès que tu vois le piano », marcher sans parler, montrer l'objet 5 s. Trois essais, dont un où l'objet n'apparaît jamais. Puis une conversation ordinaire de 2 min | L'assistant prévient en quelques secondes, se tait sinon. Dans le journal : « réponse sans question entendue » et le nombre de jetons (65 000 par minute au plus en gratuit) | — | |

Après un « Forcer l'arrêt » (P18), Android bloque l'application jusqu'à sa réouverture manuelle. C'est une règle du système, pas un défaut.

---

## U — Installation et mises à jour (POCO, APK release signés)

| N° | Scénario | Attendu | Résultat |
|---|---|---|---|
| U1 | Première installation | Défauts français corrects, permissions demandées une à une | |
| U2 | Mise à jour vers une version plus récente | Clé Gemini, réglages et veille voulue conservés | |
| U3 | Principale → Alternative SDK | Installée par-dessus ; données conservées | |
| U4 | Alternative SDK → Origine | Idem ; l'application s'ouvre et ses anciens réglages sont justes | |
| U5 | Origine → Retour principale | Les réglages français sont retrouvés | |
| U6 | Réinstaller un numéro inférieur | Refus d'Android, sans perte | |
| U7 | Simulation à côté de la principale | Deux applications distinctes, réglages séparés | |
| U8 | Principale à côté de Tupo Vision | Les deux s'ouvrent ; réglages de Tupo Vision intacts | |

L'enregistrement auprès de Meta après une mise à jour n'est pas documenté : il se contrôle en L12.

---

## L — Session finale avec les lunettes

L'ordre est celui de [GUIDE_INSTALLATION.md](GUIDE_INSTALLATION.md) : d'abord ce qui bloque le reste.

**Relevé préalable** — Date : … · `versionCode` : … · Android et HyperOS : … · Meta AI : … · Firmware : … · Modèle exact : …

| N° | Scénario | Attendu | En cas d'échec | Résultat |
|---|---|---|---|---|
| L0 | Tupo Vision, avant toute modification | Fonctionne comme d'habitude ; fonctions essayées notées | Ne rien installer, diagnostiquer d'abord | |
| L1 | Liaison de notre application | Retour dans **notre** application, lunettes connectées | Guide, étape 3 | |
| L2 | Flux vidéo seul | Images récentes, résolution affichée | APK Alternative SDK | |
| L3 | Photo seule | Image nette d'un texte | Instantané, puis vidéo | |
| L4 | Micro des lunettes seul | Niveau sonore visible, micro identifié | Micro du téléphone | |
| L5 | Conversation Live complète | Réponse juste en français ; vidéo toujours fraîche avec le micro actif | Micro du téléphone, APK Alternative SDK | |
| L6 | **Double-tap Meta** | Événement visible dans le diagnostic | L7 | |
| L7 | Double-tap par touche média | Idem | L8 | |
| L8 | Appui long Spotify | Départ et arrêt | L9 | |
| L9 | Bouton de capture | Événement reçu ; effet sur la photo native noté | Notification | |
| L10 | Simple appui involontaire | Aucun départ ; le double-tap fonctionne ensuite | Relancer la veille | |
| L11 | 5 conversations successives, téléphone verrouillé en poche | 5 succès, signaux entendus | Diagnostic, journal | |
| L12 | Mise à jour de l'application | Enregistrement Meta conservé | Enregistrer de nouveau | |
| L13 | Étui 30 s | « Lunettes prêtes », geste fonctionnel | Notification | |
| L14 | Étui 30 min | Idem | Notification | |
| L15 | Retirer, poser, remettre, sans étui | Geste fonctionnel | Désactiver la détection du port dans Meta AI, étui, puis notification | |
| L16 | LED de capture | Éteinte en veille, allumée en conversation, éteinte après l'arrêt | **Bloquant** | |
| L17 | Appel téléphonique réel | Appel normal, puis geste fonctionnel | Notification | |
| L18 | Redémarrage du téléphone | Notification, un appui, geste fonctionnel | Ouvrir l'application | |
| L19 | Étui plusieurs heures | À contrôler à distance avec l'utilisatrice | Notification | |
| L20 | Retour à Tupo Vision, puis à notre application | Une nouvelle liaison suffit dans les deux sens ; durée notée | Garder l'application qui fonctionne | |
| L21 | **Données mobiles, Wi-Fi coupé**, téléphone verrouillé en poche, dehors | Conversation complète ; départ et réponses dans des délais acceptables | Données autorisées pour l'application, économiseur de données coupé, autre lieu | |

L16 est le seul test dont l'échec interdit de laisser l'application en service.

### Spécifique Gen 2

Noter même en cas de succès, car ces points ne sont pas documentés par Meta :
- le canal qui reçoit réellement le double-tap ;
- le délai entre l'ouverture des branches et la connexion ;
- la fréquence d'image avant et après l'ouverture du micro ;
- la présence du réglage Spotify dans Meta AI.

**Après chaque mise à jour du firmware ou de Meta AI** : refaire L1, L5, L6 et L13.
