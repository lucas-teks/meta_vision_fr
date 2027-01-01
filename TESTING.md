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

Référence : commit `c9f951f`, exécution CI n° 1 (53197524626), 41 tests sur 41 réussis.

| Fonction | Implémenté | Compilé | Tests auto | Validé matériel |
|---|---|---|---|---|
| Gemini Live, audio et vidéo | oui, consignes en anglais | n° 1 | non | non |
| Gemini standard, erreurs et reprises | oui | n° 1 | oui, HTTP simulé | non |
| Photo autonome, instantané | oui | n° 1 | partiel, instantané seulement | non |
| Double-tap Meta Inputs | oui | n° 1 | non | non |
| Touche média « Suivant » | oui | n° 1 | non | non |
| Raccourci Spotify | oui | n° 1 | partiel, détection de lecture | non |
| Anti-doublon | oui | n° 1 | oui | non |
| Commandes vocales locales | oui, anglais | n° 1 | oui, analyse du texte seulement | non |
| Commandes vocales françaises | non | — | — | — |
| Veille | oui, perdue à la déconnexion | n° 1 | partiel | non |
| Reconnexion après étui | non | — | — | — |
| Notification interactive en français | non | — | — | — |
| Reprise après redémarrage | non | — | — | — |
| Mode simplifié, diagnostic | non | — | — | — |
| Signature permanente | oui, secrets absents | n° 1, clé jetable | — | non |
| Coexistence avec Tupo Vision | non | — | — | — |

**Hors tableau** : Tupo Vision, l'application d'origine, a fonctionné sur les lunettes cibles (rapporté par le mainteneur, fonctions essayées non précisées). Cela valide l'environnement (compte, Developer Mode, firmware, SDK 1.0.1), **pas notre code**.

## Trois niveaux de test

1. **Automatique (A)** : JVM, dans la CI, à chaque push.
2. **POCO sans lunettes (P, U)** : APK Simulation et casque Bluetooth, ou APK release.
3. **Lunettes (L)** : session unique, pendant la visite.

---

## A — Tests automatiques prévus

| N° | Sujet | Lot |
|---|---|---|
| A1 | Toutes les transitions de la machine à états, y compris les événements inattendus | B |
| A2 | Déconnexion pendant chaque état ; retour après 30 s, 30 min, plusieurs heures (horloge virtuelle) | B, E |
| A3 | Aucune conversation relancée après une reconnexion | B |
| A4 | Arbitre : doublons entre canaux, appui pendant un démarrage ou un arrêt, arrêt toujours accepté | B |
| A5 | Annonce selon la disponibilité réelle, pour chaque combinaison de déclencheurs | B |
| A6 | Panne d'un déclencheur sans effet sur les autres | B |
| A7 | Annulation de coroutines : départ pendant un arrêt, double départ, nettoyage complet | B |
| A8 | Journal sans clé, transcription ni image | B |
| A9 | Commandes françaises : accents, apostrophes, politesse, négations rejetées | C |
| A10 | Réglages : défauts d'une installation neuve, choix existants conservés, relecture par une version antérieure | C |
| A11 | Gemini simulé : 400, 401, 403, 429, 503, coupure, `GoAway`, `1008`, réponse illisible | F |
| A12 | APK release sans MockDeviceKit ; `versionCode` et empreinte corrects | A |

---

## P — POCO sans lunettes

**Préparation** : APK Simulation installé, clé Gemini saisie, voix française installée, casque Bluetooth associé.

Ce que le casque remplace : micro et son Bluetooth, touche « Suivant », vraie coupure Bluetooth. Ce que la simulation remplace : caméra (celle du téléphone), port, pliage, double-tap, bouton de capture. **Ce que rien ne remplace** : la réaction réelle des lunettes, leur firmware et la cohabitation vidéo plus micro sur une même liaison.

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
| P12 | Coupure en conversation | Plier pendant une réponse, déplier | Arrêt ; pas de reprise seule | « Lunettes déconnectées » | |
| P13 | Aucun geste disponible | Désactiver tous les déclencheurs | Pas de « Lunettes prêtes » ; le bouton fonctionne | « Utilisez le bouton du téléphone » | |
| P14 | Redémarrage | Veille active, redémarrer, déverrouiller | Notification ; un appui rétablit la veille | — | |
| P15 | Perte réseau | Mode avion pendant une conversation, puis rétablir | Arrêt annoncé, veille conservée | Message réseau | |
| P16 | Quota épuisé | Panneau Simulation : erreur 429 | Message distinct, pas de boucle | Message quota | |
| P17 | Appel entrant | Recevoir un appel pendant une conversation | Conversation arrêtée, appel normal, veille conservée | — | |
| P18 | Service tué | Balayer l'application ; puis forcer l'arrêt | Reprise, ou un appui suffit ; raison visible dans le journal | — | |
| P19 | Rien hors conversation | Veille 10 min, Vosk désactivé | Pas de voyant micro ni caméra d'Android | — | |
| P20 | Accessibilité | Grande police, TalkBack | Tout est lisible et utilisable | — | |
| P21 | Journal | Partager après P1 à P18, relire | Utile, sans clé, phrase prononcée ni image | — | |
| P22 | Batterie | Veille 8 h, lunettes simulées absentes | Consommation notée | — | |

Après un « Forcer l'arrêt » (P18), Android bloque l'application jusqu'à sa réouverture manuelle. C'est une règle du système, pas un défaut.

### Testable dès maintenant, avant tout développement

Avec le POCO seul : réglages HyperOS, voix française de synthèse, installation et connexion de Meta AI, clé et quotas Gemini dans AI Studio, Spotify. L'APK actuel `v1.0.1` porte le même identifiant que Tupo Vision : Android le refusera là où Tupo Vision est installé. **Ne pas désinstaller Tupo Vision pour lui faire place.**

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

L16 est le seul test dont l'échec interdit de laisser l'application en service.

### Spécifique Gen 2

Noter même en cas de succès, car ces points ne sont pas documentés par Meta :
- le canal qui reçoit réellement le double-tap ;
- le délai entre l'ouverture des branches et la connexion ;
- la fréquence d'image avant et après l'ouverture du micro ;
- la présence du réglage Spotify dans Meta AI.

**Après chaque mise à jour du firmware ou de Meta AI** : refaire L1, L5, L6 et L13.
