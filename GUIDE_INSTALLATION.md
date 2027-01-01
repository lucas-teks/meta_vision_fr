# Guide d'installation sur place

Procédure pour installer l'assistant sur le POCO F5 et le relier aux Ray-Ban Meta Gen 2, en une seule visite.

> **Version préparatoire.** L'application décrite ici n'est pas encore développée. Les noms d'écrans seront alignés sur la release candidate. Les menus de Meta AI et d'HyperOS changent selon les versions : se fier au sens plus qu'au libellé exact.

**Point de départ** : Tupo Vision fonctionne déjà sur les lunettes de l'utilisatrice. Il reste installé et sert de secours pendant toute la visite. Règle d'or : **ne rien défaire de ce qui fonctionne.**

> **Ne pas** désinstaller Tupo Vision, désactiver Developer Mode, déconnecter le compte Meta, dissocier les lunettes ni les réinitialiser. Developer Mode pourrait ensuite exiger une vérification d'identité, et une réinitialisation efface les photos restées dans les lunettes.

---

## 1. Avant le déplacement

### Dès maintenant
- [ ] **Savoir sur quel téléphone Tupo Vision fonctionne.** Si c'est le POCO, rien à changer. Sinon, le plus sûr est d'installer l'assistant sur **ce** téléphone ; le passage au POCO demande une nouvelle association (section 3, cas B).
- [ ] Demander quelles fonctions de Tupo Vision ont été essayées : image, voix dans les lunettes, micro des lunettes, raccourci Spotify.
- [ ] Demander la version des lunettes (**Appareils > réglages > Général > À propos > Version**) et celle de Meta AI.
- [ ] Ne pas provoquer de mise à jour des lunettes ou de Meta AI juste avant la visite : l'ensemble actuel fonctionne. Elle n'est utile que pour l'APK **2-ALTERNATIVE-SDK** (firmware V130, Meta AI V302).
- [ ] Facultatif : certificat de signature ([docs/SIGNATURE.md](docs/SIGNATURE.md)). Sans lui, changer d'APK sur place impose de désinstaller **notre** application et de tout ressaisir. Tupo Vision n'est pas concerné.
- [ ] Facultatif, en assurance : vérification d'identité Meta ([procédure](https://wearables.developer.meta.com/docs/develop/verification/)), utile seulement si Developer Mode venait à se couper.

### La semaine précédente, sur le POCO
- [ ] Android et HyperOS à jour ; carte SIM avec données mobiles active.
- [ ] Voix française de synthèse installée et testée.
- [ ] Meta AI installé. Ne pas y connecter le compte de l'utilisatrice avant la visite.
- [ ] Spotify installé et connecté, si ce secours est retenu.
- [ ] Clé Gemini créée, quotas relevés dans AI Studio.
- [ ] Les quatre APK du kit copiés dans Téléchargements, avec l'APK Simulation pour comparaison.
- [ ] APK principal installé, clé Gemini saisie, séries **P** et **U** de [TESTING.md](TESTING.md) réussies.
- [ ] Réglages HyperOS pour l'application **et** pour Meta AI : démarrage automatique activé, économie de batterie « Aucune restriction », application verrouillée dans les applications récentes ([repères](https://dontkillmyapp.com/xiaomi)).
- [ ] Économiseur de batterie global désactivé, notifications autorisées et visibles sur l'écran verrouillé.

### À emporter
POCO et chargeur, batterie externe, casque Bluetooth de test, un second téléphone pour le partage de connexion et ce guide, accès de l'utilisatrice à son compte Meta (avec double authentification) et au compte GitHub, un texte imprimé en gros caractères, un texte en petits caractères.

**À savoir avant de partir** : sur quel téléphone et avec quel compte Tupo Vision fonctionne.

---

## 2. Arrivée : état des lieux

- [ ] Mettre les lunettes dans l'étui, étui en charge. Mettre le POCO en charge.
- [ ] Vérifier le réseau sur place, Wi-Fi et données mobiles. Enregistrer le Wi-Fi.
- [ ] **Vérifier que Tupo Vision fonctionne (L0)**, avant toute installation. C'est la référence de la journée.
- [ ] Importer les photos des lunettes depuis le téléphone actuel.
- [ ] Noter modèle exact et firmware dans la fiche en bas de page.

## 3. Liaison avec notre application

**Cas A — Tupo Vision est déjà sur ce téléphone** (le plus simple)
- [ ] Dans Tupo Vision, couper la veille. Ne rien délier, ne rien désinstaller.
- [ ] Installer l'APK **1-PRINCIPALE** : il s'installe à côté.
- [ ] **Réglages avancés > Lunettes > Connecter**. Meta AI s'ouvre, accepter, puis attendre le retour. Meta délie alors Tupo Vision automatiquement : c'est normal.
- [ ] Vérifier que le retour se fait bien dans **notre** application.
- [ ] Autoriser la caméra avec **Toujours autoriser**.

**Cas B — Tupo Vision est sur un autre téléphone, et il faut passer au POCO**
- [ ] Photos importées, puis dissocier les lunettes dans l'ancien Meta AI et les oublier dans son Bluetooth. Couper ce Bluetooth.
- [ ] Connecter Meta AI sur le POCO avec **le même compte**, associer les lunettes. Le même compte évite en principe la réinitialisation d'usine.
- [ ] **Réglages > Infos sur l'app**, cinq appuis sur la version, **Developer Mode**. S'il demande une vérification, revenir à l'ancien téléphone : il reste le montage éprouvé.
- [ ] Poursuivre comme dans le cas A. Installer aussi Tupo Vision sur le POCO.

Dans les deux cas, noter si la détection du port est activée dans Meta AI et la laisser telle quelle. La désactiver est un recours si les gestes cessent après avoir retiré puis remis les lunettes (L15).

**Revenir à Tupo Vision, à tout moment** : couper la veille de notre application, ouvrir Tupo Vision, toucher **Link glasses through Meta AI**, accepter dans Meta AI. Notre application est déliée mais garde ses réglages.

| Problème | Essayer, dans l'ordre |
|---|---|
| Developer Mode n'apparaît pas ou refuse | Réseau ; même compte Meta que d'habitude ; fermer et rouvrir Meta AI ; en dernier lieu, vérification d'identité Meta |
| L'enregistrement échoue | Rouvrir l'assistant et recommencer une fois ; fermer Tupo Vision ; redémarrer le téléphone ; revenir à Tupo Vision pour savoir si la panne vient de notre application. **Ne pas désactiver Developer Mode** |
| « Mise à jour requise sur les lunettes » | Meta AI > connexions des applications > mise à jour ; sinon APK **2-ALTERNATIVE-SDK** |
| Lunettes connectées mais toute session refusée | Les porter, branches ouvertes ; diagnostic **Réinitialiser la session Meta** une fois ; couper et rallumer le Bluetooth du téléphone ; éteindre et rallumer les lunettes ; essayer Tupo Vision ; APK **2-ALTERNATIVE-SDK** |
| Toujours bloqué | Journal partagé, puis retour à Tupo Vision. Pas de réinitialisation d'usine pendant la visite |

**Point de contrôle** : sans session qui s'ouvre, ne pas continuer les tests de gestes. Tout le reste en dépend.

## 4. Tests matériels

Ouvrir **Réglages avancés > Diagnostic**. Lunettes portées, téléphone déverrouillé. Suivre la série L de [TESTING.md](TESTING.md).

### 4.1 Les briques, une par une

| Test | Réussi si | Sinon |
|---|---|---|
| Voix française | Entendue dans les lunettes | Volume des lunettes ; sortie audio du téléphone ; réassocier en Bluetooth |
| Flux vidéo (L2) | Images récentes, LED allumée puis éteinte | APK **2-ALTERNATIVE-SDK** |
| Photo (L3) | Texte lisible | Réglage **Instantané rapide** |
| Micro (L4) | « Micro des lunettes » confirmé | Réglage **Micro du téléphone** |
| Gemini | Réponse de test reçue | Réseau ; clé ; quota ; autre modèle |

### 4.2 Une conversation (L5)

Démarrer avec le **bouton**. Demander « Qu'est-ce qu'il y a devant moi ? », puis faire lire le texte imprimé.

Si l'image est figée ou en retard alors que le flux seul fonctionnait, la liaison Bluetooth est saturée par le micro : essayer le micro du téléphone, puis l'APK **2-ALTERNATIVE-SDK**.

### 4.3 Choisir le geste

Ouvrir **Tester la réception des gestes**, faire chaque geste trois fois, **s'arrêter au premier fiable**.

| Ordre | Geste | À savoir |
|---|---|---|
| 1 | Double-tap, canal Meta (L6) | Le meilleur choix s'il fonctionne |
| 2 | Double-tap, touche média (L7) | Rien à changer dans Meta AI |
| 3 | Appui long Spotify (L8) | Dans Meta AI, régler l'appui long sur Spotify ; dans l'assistant, désactiver le double-tap Meta ; autoriser l'accès aux notifications |
| 4 | Bouton de capture (L9) | Vérifier qu'il ne prend pas de photo en plus |
| 5 | Commandes vocales | Micro ouvert en permanence, batterie plus sollicitée |
| 6 | Notification ou gros bouton | Fonctionne toujours. Placer l'application sur l'écran d'accueil |

Désactiver ensuite les gestes qui ne servent pas : moins de déclenchements involontaires.

### 4.4 Vie réelle
- [ ] Téléphone verrouillé en poche, 5 conversations de suite (L11)
- [ ] LED éteinte hors conversation (L16). **En cas d'échec, ne pas laisser l'application en service**
- [ ] Étui 30 s (L13), retirer et remettre (L15)
- [ ] Appel réel (L17), redémarrage (L18)
- [ ] Étui 30 min (L14), pendant la formation de l'utilisatrice

### 4.5 Si la version principale ne convient pas

1. Couper la seule amélioration en cause dans **Réglages avancés > Fonctions expérimentales**.
2. Activer le **Mode de compatibilité**.
3. Installer **2-ALTERNATIVE-SDK**, si firmware V130 et Meta AI V302 ou plus.
4. Installer **3-ORIGINE**.
5. Revenir avec **4-RETOUR-PRINCIPALE**.
6. **Revenir à Tupo Vision** et repartir avec le journal. L'utilisatrice garde ce qui marchait avant la visite.

Les APK s'installent **par-dessus**, dans l'ordre croissant. Avec le certificat permanent, **ne jamais désinstaller** : la clé, les réglages et la liaison seraient perdus. Sans certificat, désinstaller **notre** application seulement, puis reprendre la section 3. Avant chaque changement, partager le journal.

## 5. Configuration finale

| Réglage | Valeur |
|---|---|
| Mode simplifié | Activé |
| Langue | Français |
| Fournisseur, mode | Gemini, Gemini Live avec vidéo continue |
| Micro | Lunettes, sinon téléphone selon 4.2 |
| Geste | Un seul, choisi en 4.3 |
| Commandes vocales de veille | Désactivées, sauf choix 5 |
| Confirmations vocales | Activées |
| Historique des conversations | Désactivé |
| Veille | Activée |

- [ ] Application sur l'écran d'accueil, seule, en bas.
- [ ] Code de déverrouillage simple ou empreinte enregistrée, selon ses habitudes.
- [ ] Mises à jour automatiques de Meta AI et des lunettes : les désactiver si possible une fois la configuration stable. Une mise à jour peut casser les gestes ou couper Developer Mode. Les refaire volontairement, à distance, puis tester.
- [ ] Tupo Vision conservé, veille coupée. APK Simulation désinstallé, diagnostic non accessible depuis l'écran quotidien.
- [ ] Dernier journal partagé, fiche ci-dessous remplie.

## 6. Autonomie de l'utilisatrice

Peut commencer pendant le test d'étui de 30 min. Téléphone en poche, **sans l'aider**, jusqu'à trois réussites de suite :

- [ ] Sortir les lunettes, attendre « Lunettes prêtes ».
- [ ] Démarrer, attendre le signal, poser une question.
- [ ] Arrêter, reconnaître le signal de fin.
- [ ] Reconnaître que « ça n'a pas démarré » et recommencer.
- [ ] Utiliser le secours : notification ou gros bouton.
- [ ] Ranger dans l'étui, ressortir, recommencer.
- [ ] Recharger les lunettes et le téléphone.

**À lui dire clairement, et à répéter** : l'assistant se trompe parfois. Il ne sert **jamais** à décider de traverser une rue, à identifier un médicament ni à juger d'un danger. Les images et la voix sont envoyées à Google pendant la conversation, et seulement pendant la conversation.

### Aide-mémoire à imprimer en très gros

> **Sortir les lunettes. Attendre « Lunettes prêtes ».**
> **Toucher deux fois la branche. Attendre le signal. Parler.**
> **Toucher deux fois pour arrêter.**
> **Ça ne marche pas ? Étui dix secondes, puis recommencer.**
> **Toujours pas ? Le gros bouton du téléphone.**

À adapter au geste retenu.

## 7. Après la visite
- [ ] Le lendemain : appel, vérifier l'étui après une nuit (L19).
- [ ] En cas de panne : demander de toucher **Réactiver**, puis de redémarrer le téléphone.
- [ ] Convenir d'une personne sur place capable de partager le journal.

## Fiche de visite

| Élément | Valeur |
|---|---|
| Date | |
| Modèle exact des lunettes | |
| Firmware avant / après | |
| Meta AI | |
| Android, HyperOS | |
| APK installé (`versionCode`, variante) | |
| Geste retenu | |
| Micro retenu | |
| Modèle Gemini | |
| Tests L en échec | |
| Réglages modifiés par rapport à la section 5 | |
