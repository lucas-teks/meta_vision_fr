# Guide d'installation sur place

Procédure pour installer l'assistant sur le POCO F5 et le relier aux Ray-Ban Meta Gen 2, en une seule visite.

> **Version préparatoire.** L'application décrite ici n'est pas encore développée. Les noms d'écrans seront alignés sur la release candidate. Les menus de Meta AI et d'HyperOS changent selon les versions : se fier au sens plus qu'au libellé exact.

**L'essentiel se joue avant la visite.** Trois points peuvent la faire échouer et ne se rattrapent pas facilement sur place : la vérification Meta, le compte auquel les lunettes sont liées et la mise à jour des lunettes.

---

## 1. Avant le déplacement

### Dès maintenant
- [ ] **Vérification Meta** ([procédure officielle](https://wearables.developer.meta.com/docs/develop/verification/)) : compte sur le Wearables Developer Center, organisation, vérification d'identité (18 ans minimum).
- [ ] **Compte de test** : **Team > Members**, **Connect** sur sa ligne, adresse du compte Meta personnel qui sera utilisé dans Meta AI sur le POCO, **Get link**. Ouvrir ce lien en étant connecté à ce même compte et accepter. Un seul compte possible par personne vérifiée. Aucune de ces étapes ne mentionne le besoin des lunettes.
- [ ] En cas de message « This link is for a different account », c'est un problème connu ([#281](https://github.com/meta/meta-wearables-dat-android/issues/281)) : le signaler à Meta sans attendre.
- [ ] **Demander à l'utilisatrice ou à un proche** :
  - à quel téléphone et à quel compte Meta les lunettes sont-elles liées ?
  - y a-t-il des photos à récupérer dans les lunettes ?
  - quelle version affiche Meta AI pour les lunettes (**Appareils > réglages > Général > À propos > Version**) ?
- [ ] **Faire mettre à jour les lunettes à distance**, si possible (réglages de l'appareil > rechercher une mise à jour). Cible : **V130 ou plus**. Le déploiement est progressif, d'où l'intérêt de s'y prendre tôt.
- [ ] Certificat de signature créé et sauvegardé ([docs/SIGNATURE.md](docs/SIGNATURE.md)).

> **Attention au compte Meta.** Les lunettes ne sont liées qu'à un seul compte. Passer à un autre compte impose une **réinitialisation d'usine**, qui **efface les photos et vidéos encore présentes dans les lunettes** ([aide Meta](https://www.meta.com/help/ai-glasses/814846737027479/)). Les importer avant.

### La semaine précédente, sur le POCO
- [ ] Android et HyperOS à jour ; carte SIM avec données mobiles active.
- [ ] Voix française de synthèse installée et testée.
- [ ] Meta AI installé, connecté au **compte de test**, version **V302 ou plus**.
- [ ] Spotify installé et connecté, si ce secours est retenu.
- [ ] Clé Gemini créée, quotas relevés dans AI Studio.
- [ ] Les quatre APK du kit copiés dans Téléchargements, avec l'APK Simulation pour comparaison.
- [ ] APK principal installé, clé Gemini saisie, séries **P** et **U** de [TESTING.md](TESTING.md) réussies.
- [ ] Réglages HyperOS pour l'application **et** pour Meta AI : démarrage automatique activé, économie de batterie « Aucune restriction », application verrouillée dans les applications récentes ([repères](https://dontkillmyapp.com/xiaomi)).
- [ ] Économiseur de batterie global désactivé, notifications autorisées et visibles sur l'écran verrouillé.

### À emporter
POCO et chargeur, batterie externe, casque Bluetooth de test, un second téléphone pour le partage de connexion et ce guide, accès au compte Meta (avec double authentification) et au compte GitHub, un texte imprimé en gros caractères, un texte en petits caractères.

**Ne pas partir si** : la vérification Meta n'est pas terminée, ou si le compte des lunettes est inconnu. Dans ces cas, l'assistant ne pourra probablement pas s'y connecter.

---

## 2. Arrivée : état des lieux

- [ ] Mettre les lunettes dans l'étui, étui en charge. Mettre le POCO en charge.
- [ ] Vérifier le réseau sur place, Wi-Fi et données mobiles. Enregistrer le Wi-Fi.
- [ ] Importer les photos des lunettes depuis le téléphone actuel.
- [ ] Noter modèle exact et firmware dans la fiche en bas de page.

## 3. Association et prérequis Meta

- [ ] **Si les lunettes sont sur un autre compte** : photos importées, puis les dissocier dans l'ancien Meta AI, les oublier dans le Bluetooth de l'ancien téléphone, réinitialisation d'usine.
- [ ] **Si elles sont sur le bon compte mais un autre téléphone** : dissocier, oublier dans le Bluetooth.
- [ ] Désactiver le Bluetooth de l'ancien téléphone pendant toute la session.
- [ ] Associer les lunettes au POCO dans Meta AI. Vérifier qu'un son passe dans les lunettes.
- [ ] Lire le firmware. S'il est inférieur à V130, lancer la mise à jour **maintenant** et continuer à la section 6 en attendant.
- [ ] Meta AI : **Réglages > Infos sur l'app**, cinq appuis sur la version, activer **Developer Mode**.
- [ ] Dans l'assistant, **Réglages avancés > Lunettes > Connecter**. Rester dans l'application jusqu'au retour depuis Meta AI.
- [ ] Autoriser la caméra avec **Toujours autoriser**.
- [ ] Meta AI : noter si la détection du port est activée. La laisser telle quelle ; la désactiver est un recours si les gestes cessent après avoir retiré puis remis les lunettes (L15).

| Problème | Essayer, dans l'ordre |
|---|---|
| Developer Mode n'apparaît pas ou refuse | Réseau ; compte connecté dans Meta AI = compte de test ; fermer et rouvrir Meta AI ; vérifier le statut sur le Developer Center |
| L'enregistrement échoue | Rouvrir l'assistant et recommencer une fois ; retirer toute autre application développeur ; désactiver puis réactiver Developer Mode |
| « Mise à jour requise sur les lunettes » | Meta AI > connexions des applications > mise à jour ; sinon APK **2-SECOURS-SDK** |
| Lunettes connectées mais toute session refusée | Les porter, branches ouvertes ; diagnostic **Réinitialiser la session Meta** une fois ; couper et rallumer le Bluetooth du téléphone ; éteindre et rallumer les lunettes ; APK **2-SECOURS-SDK** |
| Toujours bloqué | Journal partagé, puis réinitialisation d'usine des lunettes en dernier recours |

**Point de contrôle** : sans session qui s'ouvre, ne pas continuer les tests de gestes. Tout le reste en dépend.

## 4. Tests matériels

Ouvrir **Réglages avancés > Diagnostic**. Lunettes portées, téléphone déverrouillé. Suivre la série L de [TESTING.md](TESTING.md).

### 4.1 Les briques, une par une

| Test | Réussi si | Sinon |
|---|---|---|
| Voix française | Entendue dans les lunettes | Volume des lunettes ; sortie audio du téléphone ; réassocier en Bluetooth |
| Flux vidéo (L2) | Images récentes, LED allumée puis éteinte | APK **2-SECOURS-SDK** |
| Photo (L3) | Texte lisible | Réglage **Instantané rapide** |
| Micro (L4) | « Micro des lunettes » confirmé | Réglage **Micro du téléphone** |
| Gemini | Réponse de test reçue | Réseau ; clé ; quota ; autre modèle |

### 4.2 Une conversation (L5)

Démarrer avec le **bouton**. Demander « Qu'est-ce qu'il y a devant moi ? », puis faire lire le texte imprimé.

Si l'image est figée ou en retard alors que le flux seul fonctionnait, la liaison Bluetooth est saturée par le micro : essayer le micro du téléphone, puis l'APK **2-SECOURS-SDK**.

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
3. Installer **2-SECOURS-SDK**.
4. Installer **3-ORIGINE**.
5. Revenir avec **4-RETOUR-PRINCIPALE**.

Les APK s'installent **par-dessus**, dans l'ordre croissant. **Ne jamais désinstaller** : la clé, les réglages et l'enregistrement Meta seraient perdus. Avant chaque changement, partager le journal.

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
- [ ] APK Simulation désinstallé, diagnostic non accessible depuis l'écran quotidien.
- [ ] Dernier journal partagé, fiche ci-dessous remplie.

## 6. Autonomie de l'utilisatrice

Peut commencer pendant une mise à jour des lunettes. Téléphone en poche, **sans l'aider**, jusqu'à trois réussites de suite :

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
