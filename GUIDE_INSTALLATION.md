# Guide d'installation sur place

Procédure pour installer l'assistant sur le POCO F5 et le relier aux Ray-Ban Meta Gen 2, en une seule visite.

> Les noms d'écrans sont ceux de l'application au 1er janvier 2027. Les menus de Meta AI et d'HyperOS changent selon les versions : se fier au sens plus qu'au libellé exact.

**Point de départ** : Tupo Vision fonctionne avec les lunettes sur un **Samsung A12**. L'assistant ira sur le **POCO F5**. Les lunettes ne s'associent qu'à un téléphone à la fois : le passage au POCO est donc l'étape délicate de la visite. L'A12 reste intact et sert de secours. Règle d'or : **ne rien défaire de ce qui fonctionne avant d'en avoir besoin.**

> **Ne pas** désinstaller Tupo Vision, désactiver Developer Mode, déconnecter le compte Meta sur l'A12 ni réinitialiser les lunettes. Developer Mode pourrait ensuite exiger une vérification d'identité, et une réinitialisation efface les photos restées dans les lunettes.

---

## 1. Avant le déplacement

### Dès maintenant
- [ ] Obtenir l'**accès au compte Meta** utilisé sur l'A12 : identifiant, mot de passe, double authentification. Sans lui, pas de passage au POCO.
- [ ] Demander la version des lunettes (**Appareils > réglages > Général > À propos > Version**), celle de Meta AI, et quelles fonctions de Tupo Vision ont été essayées : image, voix, micro, raccourci Spotify.
- [ ] Ne pas provoquer de mise à jour des lunettes juste avant la visite : l'ensemble actuel fonctionne. Elle n'est utile que pour l'APK **2-ALTERNATIVE-SDK** (firmware V130, Meta AI V302).
- [ ] Recommandé : certificat de signature ([docs/SIGNATURE.md](docs/SIGNATURE.md)), **avant** d'installer la version définitive sur le POCO. Sans lui, changer d'APK sur place impose de désinstaller **notre** application et de tout ressaisir.
- [ ] Facultatif, en assurance : vérification d'identité Meta ([procédure](https://wearables.developer.meta.com/docs/develop/verification/)), utile seulement si Developer Mode la demande sur le POCO.

### Sur le POCO, la semaine précédente
- [ ] Android et HyperOS à jour. La carte SIM sera posée pendant la visite : d'ici là, essayer le réseau mobile par un partage de connexion (P23).
- [ ] Forfait : prévoir 10 à 20 Mo par minute de conversation. C'est un calcul, à remplacer par la consommation relevée en P23.
- [ ] Voix française de synthèse installée et écoutée.
- [ ] Meta AI installé. Ne pas y connecter le compte de l'utilisatrice avant la visite.
- [ ] Spotify installé et connecté, si ce secours est retenu.
- [ ] Clé Gemini créée, quotas relevés dans AI Studio.
- [ ] APK Simulation : série **P** de [TESTING.md](TESTING.md) réussie avec un casque Bluetooth.
- [ ] APK **1-PRINCIPALE** installé, clé Gemini saisie. L'écran **Installation** reste affiché tant que les lunettes ne sont pas reliées : c'est normal.
- [ ] Les quatre APK du kit copiés dans Téléchargements.
- [ ] **Réglages avancés > Fiabilité** : ouvrir **Démarrage automatique** et l'autoriser, ouvrir **Batterie et autorisations** et choisir « Aucune restriction », puis verrouiller l'application dans les applications récentes ([repères](https://dontkillmyapp.com/xiaomi)). Faire de même pour Meta AI.
- [ ] Économiseur de batterie global désactivé, notifications visibles sur l'écran verrouillé.

### À emporter
POCO, A12 et leurs chargeurs, batterie externe, casque Bluetooth de test, un téléphone pour le partage de connexion et ce guide, accès au compte Meta et au compte GitHub, un texte imprimé en gros caractères, un autre en petits caractères.

---

## 2. Arrivée : état des lieux

- [ ] Mettre les lunettes dans l'étui, étui en charge. Mettre les deux téléphones en charge.
- [ ] Poser la carte SIM dans le POCO, code PIN connu. **Le réseau mobile est le réseau quotidien**, le Wi-Fi n'est qu'un appoint.
- [ ] Données mobiles actives, économiseur de données coupé. Dans la fiche Android de l'application, données mobiles et données en arrière-plan autorisées.
- [ ] Wi-Fi coupé : **Réglages avancés > Actualiser la liste** lit les modèles.
- [ ] Enregistrer le Wi-Fi du domicile, seulement s'il est fiable.
- [ ] **Vérifier que Tupo Vision fonctionne sur l'A12 (L0)**. C'est la référence de la journée.
- [ ] Importer les photos des lunettes dans l'A12.
- [ ] Noter modèle exact, firmware et version de Meta AI dans la fiche en bas de page.

### Facultatif, 15 minutes : essayer d'abord sur l'A12
L'environnement de l'A12 est déjà éprouvé. Y installer **1-PRINCIPALE** à côté de Tupo Vision, relier, puis faire L1, L5 et L6. En cas de succès, toute panne ultérieure viendra du POCO, pas de l'application. En cas d'échec, le journal dit pourquoi avant d'avoir touché à l'association. Ensuite, dans Tupo Vision, refaire la liaison pour retrouver le secours.

## 3. Passage au POCO

- [ ] Sur l'A12 : couper la veille de Tupo Vision. Dans Meta AI, dissocier les lunettes (**sans** les réinitialiser), les oublier dans les réglages Bluetooth, puis couper le Bluetooth.
- [ ] Sur le POCO : ouvrir Meta AI avec **le même compte**, associer les lunettes. Le même compte évite en principe la réinitialisation d'usine. Si Meta AI en exige une, s'arrêter et décider : elle efface les photos non importées.
- [ ] Vérifier dans Meta AI que photo et audio fonctionnent, avant toute autre chose.
- [ ] Meta AI : **Réglages > Infos sur l'app**, cinq appuis sur la version, **Developer Mode**.
- [ ] Ouvrir l'assistant. Écran **Installation** : toucher **Autoriser**, puis **Relier les lunettes**. Meta AI s'ouvre ; accepter et attendre le retour.
- [ ] Vérifier que le retour se fait bien dans **notre** application et que chaque ligne est cochée. L'écran quotidien apparaît alors seul.
- [ ] Toucher **Activer**. Meta AI demande l'accès à la caméra : choisir **Toujours autoriser**.
- [ ] Noter si la détection du port est activée dans Meta AI et la laisser telle quelle. La désactiver est un recours si les gestes cessent après avoir retiré puis remis les lunettes (L15).

**Revenir à l'A12, à tout moment** : **Désactiver** notre application, dissocier les lunettes dans Meta AI sur le POCO, couper son Bluetooth, les associer de nouveau à l'A12 avec le même compte, puis dans Tupo Vision toucher **Link glasses through Meta AI**. Prévoir 15 minutes.

| Problème | Essayer, dans l'ordre |
|---|---|
| Les lunettes ne s'associent pas au POCO | Étui ouvert, lunettes chargées ; Bluetooth de l'A12 coupé ; même compte ; redémarrer le POCO ; revenir à l'A12 |
| Developer Mode n'apparaît pas ou refuse | Réseau ; même compte que sur l'A12 ; fermer et rouvrir Meta AI ; vérification d'identité Meta ; sinon revenir à l'A12 et y installer notre application |
| La liaison échoue | Recommencer une fois ; redémarrer le téléphone ; installer Tupo Vision sur le POCO pour savoir si la panne vient de notre application. **Ne pas désactiver Developer Mode** |
| « Mise à jour requise sur les lunettes » | Meta AI > connexions des applications > mise à jour ; sinon APK **2-ALTERNATIVE-SDK** |
| Lunettes connectées mais toute session refusée | Les porter, branches ouvertes ; **Diagnostic > Réinitialiser la liaison Meta** une fois ; couper et rallumer le Bluetooth ; éteindre et rallumer les lunettes ; APK **2-ALTERNATIVE-SDK** |
| Toujours bloqué | Partager le journal, puis retour à l'A12 et à Tupo Vision |

**Point de contrôle** : sans session qui s'ouvre, ne pas continuer les tests de gestes. Tout le reste en dépend.

## 4. Tests matériels

Sur l'écran quotidien, **maintenir** « Réglages avancés », puis toucher **Diagnostic**. Lunettes portées, téléphone déverrouillé. Suivre la série L de [TESTING.md](TESTING.md).

### 4.1 Les briques, une par une

| Test | Réussi si | Sinon |
|---|---|---|
| Voix française | Entendue dans les lunettes | Volume des lunettes ; sortie audio du téléphone ; réassocier en Bluetooth |
| Vidéo des lunettes (L2) | Images reçues et aperçu affiché, LED allumée puis éteinte | APK **2-ALTERNATIVE-SDK** |
| Photo (L3) | Texte lisible | Réglage **Photo par courte vidéo** |
| Micro (L4) | « Bluetooth » et un niveau au-dessus de 0 | Couper le réglage **Micro des lunettes** : le téléphone écoute, la voix reste dans les lunettes |
| Clé et modèle Gemini | « Clé acceptée, modèle disponible » | Réglages avancés > **Actualiser la liste** : la ligne « Détail » dit ce qui bloque. Essayer un autre Wi-Fi ou un partage de connexion, couper DNS privé et VPN ; puis clé ; puis autre modèle |

### 4.2 Une conversation (L5)

Démarrer avec le bouton **Parler** et attendre les deux notes montantes. Demander « Qu'est-ce qu'il y a devant moi ? », puis faire lire le texte imprimé.

Si l'image est figée ou en retard alors que le flux seul fonctionnait, la liaison Bluetooth est saturée par le micro : essayer le micro du téléphone, puis l'APK **2-ALTERNATIVE-SDK**.

### 4.3 Choisir le geste

L'assistant étant activé, toucher **Gestes, pendant 30 secondes**, faire chaque geste trois fois, **s'arrêter au premier fiable**.

| Ordre | Geste | À savoir |
|---|---|---|
| 1 | Double-tap, canal Meta (L6) | Le meilleur choix s'il fonctionne |
| 2 | Double-tap, touche média (L7) | Rien à changer dans Meta AI |
| 3 | Appui long Spotify (L8) | Dans Meta AI, régler l'appui long sur Spotify ; dans l'assistant, activer **Appui long avec Spotify**, ce qui coupe le double-tap Meta, et autoriser l'accès demandé |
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

1. Couper le seul réglage en cause dans **Réglages avancés** : déclencheur, annonces, signaux ou veille renforcée.
2. Activer le **Mode de compatibilité**.
3. Installer **2-ALTERNATIVE-SDK**, si firmware V130 et Meta AI V302 ou plus.
4. Installer **3-ORIGINE**.
5. Revenir avec **4-RETOUR-PRINCIPALE**.
6. **Revenir à l'A12 et à Tupo Vision**, et repartir avec le journal. L'utilisatrice garde ce qui marchait avant la visite.

Les APK s'installent **par-dessus**, dans l'ordre croissant. Avec le certificat permanent, **ne jamais désinstaller** : la clé, les réglages et la liaison seraient perdus. Sans certificat, désinstaller **notre** application seulement, puis reprendre la section 3. Avant chaque changement, partager le journal.

## 5. Configuration finale

| Réglage | Valeur |
|---|---|
| Langue | `fr-FR` |
| Assistant, caméra | Gemini, Gemini Live, vidéo continue |
| Micro | Lunettes, sinon téléphone selon 4.2 |
| Geste | Un seul, choisi en 4.3 |
| Commande vocale | Désactivée, sauf choix 5 |
| Signaux sonores, annonces vocales | Activés |
| Garder les derniers échanges | Désactivé |
| Assistant activé | Oui |

- [ ] Application sur l'écran d'accueil, seule, en bas.
- [ ] Code de déverrouillage simple ou empreinte enregistrée, selon ses habitudes.
- [ ] Mises à jour automatiques de Meta AI et des lunettes : les désactiver si possible une fois la configuration stable. Une mise à jour peut casser les gestes ou couper Developer Mode. Les refaire volontairement, à distance, puis tester.
- [ ] A12 conservé, chargé, avec Tupo Vision. APK Simulation désinstallé du POCO.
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
- [ ] En cas de panne : demander de toucher la notification de l'assistant, ou **Activer** dans l'application, puis de redémarrer le téléphone.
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
