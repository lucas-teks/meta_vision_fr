# Meta Vision FR

Fork Android (Kotlin, Jetpack Compose) de Meta Vision, transformé en assistant visuel mains libres et francophone.

- Tâches et ordre d'exécution : [ROADMAP.md](ROADMAP.md)
- Tests et statuts réels : [TESTING.md](TESTING.md)
- Visite d'installation : [GUIDE_INSTALLATION.md](GUIDE_INSTALLATION.md)
- Certificat, versions et retour arrière : [docs/SIGNATURE.md](docs/SIGNATURE.md)

## Pour qui

L'utilisatrice est une personne âgée francophone, malvoyante (DMLA). Elle ne lit pas un écran de téléphone confortablement et ne doit jamais avoir à comprendre un message technique.

- Téléphone : POCO F5, HyperOS 3, le plus souvent verrouillé dans une poche. Tupo Vision, lui, tourne sur un Samsung A12 : les lunettes passeront de l'un à l'autre.
- Réseau : **données mobiles** au quotidien, rarement le Wi-Fi. La carte SIM sera posée pendant la visite. Penser à la couverture faible et au forfait.
- Lunettes : **Ray-Ban Meta Gen 2**. Ne jamais supposer qu'un comportement observé sur Gen 1, Oakley ou Display vaut pour la Gen 2.
- Le mainteneur développe sur macOS (fish, VS Code), vient du frontend et connaît peu Android natif. Expliquer les décisions structurantes dans ces termes.

**Scénario idéal** : sortir les lunettes de l'étui, entendre « Lunettes prêtes », double-taper, entendre le signal de départ, parler, double-taper, entendre le signal d'arrêt.

**Secours permanent** : une notification ou un gros bouton, un seul appui.

## Contrainte de livraison

Les lunettes ne sont pas disponibles pendant le développement. Une release candidate complète (V1 à V9) doit être prête avant une visite unique. Conséquences :

1. Rien n'attend un test matériel. Les tests avec lunettes sont regroupés dans une session finale.
2. Chaque fonction critique a une solution de secours réglable **sans recompilation**.
3. Le diagnostic intégré remplace ADB et le Mac sur place.
4. Priorité au résultat opérationnel : pas d'architecture superflue, pas de développement secondaire avant la RC.

## Règles non négociables

- Aucun secret dans le dépôt, les logs ou la CI : clé API, certificat, mot de passe, jeton. **Le dépôt est public** : aucun nom, lien familial, adresse ou donnée médicale identifiable dans les documents et les commits.
- Clé API chiffrée uniquement (`SecureStore.kt`, Android Keystore).
- Aucun backend, aucune télémétrie, aucune facturation activée, aucune dépendance sans justification.
- Ne jamais enregistrer images ou conversations sans demande explicite.
- Ne pas contourner les protections Android ni masquer la LED de capture.
- Ne jamais présenter l'assistant comme fiable pour traverser une route, identifier un médicament ou prendre une décision de sécurité.
- Ne jamais écrire qu'une compilation, un test ou une fonction matérielle est validé sans l'avoir constaté. Les statuts vivent dans [TESTING.md](TESTING.md).
- Ne jamais pousser vers `upstream`. Toujours passer `-R lucas-teks/meta_vision_fr` à `gh`.
- Ne supprimer aucun workflow sans justification acceptée.
- Petits commits cohérents, testables, réversibles. Pas de réécriture complète.
- Ajouter des réglages, ne jamais transformer le sens ou le type d'un réglage existant : une version antérieure doit pouvoir relire les données.

## Compilation et vérification

Il n'y a ni Java, ni SDK Android, ni Gradle, ni ADB sur le poste. **Tout passe par GitHub Actions.**

```fish
gh run list -R lucas-teks/meta_vision_fr -L 5
gh run watch <id> -R lucas-teks/meta_vision_fr --exit-status
gh run view <id> -R lucas-teks/meta_vision_fr --log-failed
gh workflow run build.yml -R lucas-teks/meta_vision_fr --ref <branche-ou-tag>
```

- [build.yml](.github/workflows/build.yml) se déclenche sur `dev/rc1` et `main` (sauf si seuls des `.md` changent). Il prépare le modèle Vosk, lance les tests unitaires, compile, signe et contrôle chaque APK. **Ne pas le renommer ni le remplacer** : son compteur `GITHUB_RUN_NUMBER` alimente `versionCode`.
- Artifacts : un par variante (`PRINCIPALE`, `ALTERNATIVE-SDK`), plus `SMOKE`. Sur `main` s'ajoutent `ORIGINE` (étiquette `base-v1`), `RETOUR-PRINCIPALE` et la release.
- Job `smoke`, hors `main` : [tools/smoke](tools/smoke) pilote l'APK Simulation sur un émulateur, avec un faux serveur Gemini Live. Captures, journal et logcat dans l'artifact `SMOKE`. **C'est le seul endroit où l'application s'exécute avant le POCO** : regarder les captures après tout changement d'interface.
- Job `updates` : installe les quatre APK de la visite les uns sur les autres et vérifie que clé et réglages survivent. À lancer avec `gh workflow run build.yml -R lucas-teks/meta_vision_fr --ref dev/rc1 -f kit=true`.
- Un push sur `dev/rc1` annule l'exécution en cours de cette branche.
- [conversation-memory-build.yml](.github/workflows/conversation-memory-build.yml) est obsolète : il vise la branche `codex/temporary-conversation-memory`, absente du fork, et force `GITHUB_RUN_NUMBER=11`. Il ne se déclenche jamais. Conservé en l'état ; suppression proposée, pas décidée.
- `minSdk` 31, `compileSdk`/`targetSdk` 36, JDK 17, AGP 8.11.1, Kotlin 2.2.21.
- `applicationId` = `fr.mvfr.assistant`, suffixe `.sim` en simulation. Une fois la première version installée chez l'utilisatrice, **ne plus jamais le changer**. Le `namespace` Kotlin reste `com.keonyrus.tupovision`.

## Carte du code

Tout est dans [app/src/main/java/com/keonyrus/tupovision/](app/src/main/java/com/keonyrus/tupovision/).

| Fichier | Rôle |
|---|---|
| `Engine.kt` | Objet unique qui détient l'état (`UiState`, un `StateFlow`) et exécute les effets. L'équivalent d'un store global |
| `Standby.kt` | Machine à états de la veille, pure. `Engine.send` est le seul à la modifier |
| `Triggers.kt` | Déclencheurs, disponibilité réelle, `Arbiter` (anti-doublon), `Backoff` |
| `Journal.kt` | Journal exportable, événements typés, masquage des secrets |
| `KeepAliveService.kt` | Service de premier plan, notification et ses boutons, invitation à réactiver, `BootReceiver` |
| `Awake.kt`, `Signals.kt` | Wake locks ; sons et annonces vocales |
| `TouchInput.kt` | Double-tap et bouton de capture par l'API Meta Inputs, session sans caméra |
| `MediaWatch.kt` | Raccourci Spotify et touche média « Suivant ». Les touches Bluetooth arrivent avec une heure à zéro, et vont à la dernière application ayant émis un son |
| `RemoteControl.kt`, `Commands.kt`, `SpeechTurn.kt` | Analyse des phrases françaises et anglaises, reconnaissance du nom des lunettes |
| `OfflineCommands.kt` | Vosk, grammaire française |
| `VideoFeed.kt`, `StillCapture.kt`, `Snapshot.kt`, `Frames.kt` | Caméra : flux, photo autonome, instantané, conversion JPEG |
| `GeminiLive.kt`, `LiveEnd.kt`, `Prompts.kt` | WebSocket Gemini Live ; que faire à la fermeture ; consignes données au modèle |
| `GeminiClient.kt`, `GeminiNetwork.kt`, `NetDiag.kt` | Gemini standard, liste des modèles ; choix des adresses (IPv4 d'abord) ; cause d'un échec réseau |
| `Voice.kt` | Reconnaissance Android, synthèse vocale, routage Bluetooth (`AudioRouter`) |
| `SecureStore.kt` | Stockage chiffré |
| `ChatGptAuth.kt`, `Responses.kt` | Fournisseur ChatGPT, conservé |
| `MainActivity.kt`, `HomeScreen.kt` | Permissions, navigation ; écran quotidien |
| `SettingsScreen.kt`, `DiagnosticsScreen.kt`, `Probes.kt`, `Texts.kt` | Installation et réglages ; diagnostic ; tests en un appui ; état vers texte |
| `Simulation.kt` | Deux versions : lunettes simulées dans `app/src/debug`, vide dans `app/src/release` |

Parcours d'une conversation : geste → `Engine.gesture` → `press` → `Arbiter` → `send(StartAsked)` → effet `BEGIN_TALK` → `begin` → `VideoFeed.run` → flux `STREAMING` → `startLive` → `AudioRouter.enableCall` → `GeminiLive.start` → `LiveEvents.onReady` → `send(TalkReady)` → signal de départ. Toute sortie passe par `END_TALK` → `shutdown`, dont `retire` enchaîne le nettoyage avant `TalkClosed`, qui joue le signal d'arrêt et rouvre les déclencheurs.

L'ordre « vidéo d'abord, micro Bluetooth ensuite » est **volontaire** : ouvrir le micro avant la session fait refuser la session par les lunettes ([issue #192](https://github.com/meta/meta-wearables-dat-android/issues/192)).

**Pendant une conversation, le micro Bluetooth est une liaison d'appel.** Pour le casque ou les lunettes, c'est un appel téléphonique : leurs gestes changent de rôle, et « raccrocher » ne fait que couper cette liaison (`Engine.watchHangUp`).

## Android expliqué à un développeur frontend

- **Service de premier plan** : processus que le système accepte de garder vivant en échange d'une notification visible. Sans lui, l'application est suspendue écran éteint.
- **Restriction « while-in-use »** : un service qui utilise le micro ne peut pas être *créé* en arrière-plan. Il doit l'être application visible ou par un appui sur une notification ([documentation](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)). D'où notre règle : créer le service une fois et le garder pendant les déconnexions.
- **BOOT_COMPLETED** : après un redémarrage on peut afficher une notification, pas rouvrir le micro. Un appui reste obligatoire.
- **Wake lock** : empêche le processeur de dormir. Coûteux, donc réservé à la conversation.
- **Coroutine** : proche d'une promesse annulable. `CancellationException` doit toujours être relancée, jamais avalée.
- **HyperOS** tue les applications au-delà des règles Android. Autostart, batterie « Aucune restriction » et verrouillage dans les récents sont nécessaires, sans garantie.

- **Initialisation paresseuse du SDK Meta** : ne jamais créer un objet Meta (`AutoDeviceSelector` par exemple) avant `Wearables.initialize`. Cela compile, puis plante au lancement.

## Ray-Ban Meta Gen 2 : ce que l'on sait

Vérifié dans la documentation le 1er janvier 2027. **Rien n'a été testé sur les lunettes cibles.**

| Sujet | Niveau de preuve | Détail |
|---|---|---|
| Compatibilité du SDK | Confirmé par Meta | Gen 1 et Gen 2 prises en charge, sans tableau des capacités par modèle |
| Double-tap (`Select`, source `CAPTOUCH`) | **Incertain** | Documenté en général, en bêta. Jamais confirmé nommément sur Gen 2 ; un développeur Gen 2 rapporte un échec ([discussion #265](https://github.com/meta/meta-wearables-dat-android/discussions/265)) |
| Simple appui | Confirmé par Meta | Réservé : met la session en pause. Non transmis à l'application |
| Appui long | Confirmé par Meta | Réservé : **arrête** la session ouverte. D'où l'incompatibilité entre Spotify et le double-tap Meta |
| Appui long vers Spotify | **Incertain** | Réglable dans Meta AI sur les lunettes Meta ; non confirmé sur Gen 2 ni en France |
| Bouton de capture (`CAPTURE_BUTTON`) | **Incertain** | Prévu par l'API. Effet sur la photo native inconnu |
| Pliage et dépliage | Confirmé par Meta | Plier coupe le Bluetooth et arrête la session. Une session ouverte se rétablit seule si le retour prend moins de 30 s environ ; au-delà, l'application doit en créer une autre |
| Passage dans l'étui | **Non documenté** | Supposé équivalent au pliage |
| Retrait puis remise | Défaut connu | Les gestes peuvent cesser. Il faut rattacher Inputs quand `donState` change |
| Vidéo | Confirmé par Meta | 720 × 1280 au plus via le SDK. La 3K native n'est pas exposée |
| Photo | Confirmé par Meta | Jusqu'à 3024 × 4032, API réservée au développement et à la bêta |
| Vidéo et micro Bluetooth ensemble | Rapporté par des développeurs | Très dégradé avant le SDK 1.0.1, correct depuis ([#159](https://github.com/meta/meta-wearables-dat-android/issues/159)). Nécessite un firmware postérieur à 129.0.0.197.378 |
| Blocage de la liaison malgré « connecté » | Rapporté par des développeurs | Recours : un seul `Wearables.reset()` puis `initialize()`, ensuite Bluetooth du téléphone, puis redémarrage des lunettes ([#208](https://github.com/meta/meta-wearables-dat-android/issues/208)) |

**Constat rapporté par le mainteneur** : Tupo Vision (SDK 1.0.1) a été installé et testé avec succès sur les lunettes de l'utilisatrice, avec un compte Meta créé après le 10 décembre 2026. Developer Mode et l'enregistrement fonctionnent donc sur ce trio compte, téléphone, lunettes. Le détail des fonctions essayées n'est pas connu. Tupo Vision n'utilise pas Meta Inputs : ce succès **ne dit rien du double-tap**.

**Developer Mode** : la documentation exige un compte vérifié depuis le 9 décembre 2026 ([procédure](https://wearables.developer.meta.com/docs/develop/verification/)), ce que ce constat ne confirme pas. La vérification n'est donc **pas un prérequis**, seulement un recours si Developer Mode se coupe. Par prudence : ne pas le désactiver, ne pas déconnecter le compte, ne pas réinitialiser les lunettes. Une seule application tierce enregistrée à la fois.

**SDK Meta** : 1.0.1 aujourd'hui, 1.2.0 disponible.

| | 1.0.1 | 1.2.0 |
|---|---|---|
| Meta AI minimum | V292 | V302 |
| Firmware minimum | V128 | V130 |
| Apports | Référence du fork | Débit vidéo débridé, flux interrompus signalés, erreur « lunettes non portées », correction de `isDevMode` |
| Risques | Erreurs moins précises | Échec photo signalé avec audio d'appel, sur Gen 3 ([#279](https://github.com/meta/meta-wearables-dat-android/issues/279)) ; retour arrière non documenté par Meta |

Décision : **1.0.1 par défaut**, car c'est la version de Tupo Vision, qui fonctionne sur les lunettes cibles ; 1.2.0 en APK alternatif. **Le code ne doit utiliser que l'API commune aux deux.** La version se choisit avec `-PmwdatVersion=…` et s'applique aux quatre modules ensemble ([app/build.gradle.kts](app/build.gradle.kts)).

## Gemini

- Mode principal : Gemini Live, clé personnelle Google AI Studio, palier gratuit.
- **Conditions d'utilisation** ([texte](https://aistudio.google.com/docs/terms), lu le 1er janvier 2027) : « You may use only Paid Services when making API Clients available to users in the European Economic Area, Switzerland, or the United Kingdom. » L'usage gratuit par une tierce personne en France est donc contractuellement douteux. La décision appartient au mainteneur. **N'activer aucune facturation.**
- Ces conditions interdisent aussi l'avis médical et imposent 18 ans ou plus.
- Données : dans l'EEE, Google applique au palier gratuit les règles des services payants, sans usage pour améliorer ses produits. Les échanges restent journalisés un temps limité.
- Modèle par défaut : `gemini-4-live`, stable depuis le 2 décembre 2026, présenté par Google comme le remplaçant de `gemini-3.8-live` (défaut de l'application d'origine, conservé en second choix). Palier gratuit : 65 000 jetons par minute, aucune limite de requêtes affichée ([limites](https://aistudio.google.com/docs/rate-limits), lu le 2 janvier 2027). `gemini-live-1` est le modèle conseillé par Google pour la production, mais son palier gratuit est plus étroit.
- Quotas gratuits relevés : `gemini-live-1`, 5 requêtes par minute et **20 par jour**. Pour les autres modèles, lire AI Studio. Le modèle doit rester configurable.
- **Vidéo proactive** : le modèle parle sans question quand l'image change. Coupée par défaut chez Google, acceptée seulement par `gemini-4-live` et `gemini-live-1` ([documentation](https://aistudio.google.com/docs/live-api/capabilities), lu le 2 janvier 2027). Google ne promet pas de réaction à un objet nommé, et prévient que la consommation de jetons augmente. Réglage `watch_video`, coupé par défaut tant que P24 n'est pas concluant. Sans lui, les consignes interdisent au modèle de promettre qu'il préviendra.
- `gemini-live-duplex-1` : écarté. Autre protocole (Live Interactions), optimisé pour l'anglais, 5 conversations gratuites par jour, déconseillé par Google pour un usage permanent.
- `gemini-live-1` : même protocole que le nôtre, accepté en second secours. Les pages de Google se contredisent sur son palier gratuit : 20 requêtes par jour selon les [limites](https://aistudio.google.com/docs/rate-limits), « Paid tier only » selon leur [guide pour agents](https://github.com/google-gemini/gemini-skills/blob/main/skills/gemini-live-api-dev/SKILL.md).
- Inactivité de 120 s : fermeture `1008`, traitée comme une fin normale si la conversation avait commencé (`LiveEnd.kt`).
- Quota épuisé ou modèle retiré : essai automatique d'un autre modèle Live, puis message prononcé.
- Rien d'indépendant du fournisseur n'attend la question contractuelle.

## Décisions d'architecture

### Veille et reconnexion
Machine à états pure, `(état, événement) → (état, effets)`, comme un reducer Redux. Aucune API Android à l'intérieur : elle se teste sur JVM.

```
Désactivé → En attente des lunettes ⇄ Prêt ⇄ Démarrage → Conversation → Arrêt → Prêt
                      Erreur (réessayer) ⇄ tous les états actifs
```

- **L'intention** (« je veux la veille ») est persistée, séparée de l'état. Seul « Désactiver » l'efface.
- Déconnexion : arrêt immédiat de Gemini, du micro et de la caméra, libération du wake lock, service et notification conservés.
- Retour : nouvelle session, délais croissants remis à zéro après un succès, un seul `reset()` par épisode, jamais en boucle.
- Une conversation n'est **jamais** relancée seule.
- Signal de départ sur `LiveEvents.onReady`. Signal d'arrêt après fermeture réelle du micro et de la caméra.

### Disponibilité réelle
« Lunettes prêtes » exige des lunettes connectées **et au moins un déclencheur mains libres activé réellement opérationnel**. Ce n'est pas réservé à Meta Inputs.

| Déclencheur | Opérationnel quand |
|---|---|
| Double-tap Meta | `InputsState.ACTIVE` |
| Touche média | `MediaSession` active, audio routé vers les lunettes, et geste déjà reçu au moins une fois sur cet appareil |
| Spotify | Accès accordé, Spotify installé, surveillance active, audio routé vers les lunettes, et geste déjà reçu une fois |
| Bouton de capture | `InputsState.ACTIVE` avec la source demandée, et appui déjà reçu une fois |
| Vosk | Modèle chargé et micro délivrant réellement du son |

Un déclencheur prêt mais jamais confirmé est « À confirmer », jamais « Opérationnel ». Annonces :
- au moins un opérationnel : « Lunettes prêtes » ;
- seulement à confirmer : « Lunettes connectées » ;
- aucun : « Lunettes connectées. Utilisez le bouton du téléphone. » L'usage manuel reste toujours possible.

### Déclencheurs et arbitre
Chaque déclencheur est isolé, réglable, testable seul et possède son statut. Tous passent par `Arbiter` : fenêtre anti-doublon commune, refus pendant un démarrage ou un arrêt. L'arrêt demandé par l'application ou la notification est toujours accepté.

Spotify et le double-tap Meta sont exclusifs, car l'appui long ferme la session Meta.

### Coexistence avec Tupo Vision
Tupo Vision reste installé comme secours. Trois conséquences :
- **Identifiant distinct obligatoire**, en place. Même identifiant et clé différente : Android refuse l'installation. Le SDK ne fixe aucun identifiant, aucune autorité ni permission globale, et d'autres développeurs l'utilisent avec leurs propres identifiants en Developer Mode. Seul un essai sur les lunettes le confirmera pour nous.
- **Schéma de retour distinct** (`mvfr` au lieu de `tupovision`). Sinon Android peut remettre la réponse de Meta AI à l'autre application, ce que Meta confirme ([#249](https://github.com/meta/meta-wearables-dat-android/issues/249)).
- **Une seule application enregistrée à la fois** ([règle Meta](https://wearables.developer.meta.com/docs/develop/dat/permissions-requests/)). Relier la nôtre délie Tupo Vision automatiquement ; revenir à Tupo Vision demande d'y relancer la liaison. Les réglages des deux applications sont conservés. Couper la veille de l'une avant d'utiliser l'autre : toutes deux réagissent au raccourci Spotify.

### Deux APK
- **Release**, pour l'utilisatrice : aucune dépendance de simulation.
- **Simulation**, variante `debug`, suffixe `.sim`, installable à côté : MockDeviceKit en `debugImplementation`, code dans `app/src/debug/`. Schéma de retour `mvfrsim`. Un fake simple remplace MockDeviceKit dès qu'il devient coûteux.

### Compatibilité
Un interrupteur avancé rétablit le comportement d'origine ; chaque amélioration peut aussi être coupée seule.

L'APK `ORIGINE` relit les réglages de la version principale. Ses valeurs par défaut étant différentes (anglais, photos, micro de veille ouvert), `Engine.writeDefaults` écrit les nôtres dès le premier lancement. Tout nouveau défaut qui diffère de l'original doit y figurer.

### Langue
Seul le modèle Vosk français est embarqué : deux modèles alourdiraient l'APK de 40 Mo pour un usage nul. En anglais, les commandes hors ligne sont indisponibles et le réglage le dit. Les détails techniques du journal et du diagnostic sont en français dans le code : ils s'adressent au mainteneur, pas à l'utilisatrice.

### Journal
Événements typés, pas de texte libre : clés, images et transcriptions sont exclues par construction. Persistant, borné, exportable par le partage Android.

## Limites connues

- Rien n'a encore tourné sur le POCO ni avec les lunettes : voir [TESTING.md](TESTING.md).
- Lunettes éteintes ou pliées : aucune annonce « déconnectées », car elles ne peuvent plus parler. L'écran et la notification l'indiquent.
- Une conversation par WhatsApp n'est pas un appel téléphonique pour Android. Elle est détectée par la perte du son, moins sûrement.
- Le certificat permanent est en place depuis `v1.0.19`. Une exécution de la CI sans certificat signe chaque APK avec une clé jetable différente : il faut désinstaller pour passer de l'un à l'autre.
- `Engine.kt` reste long. N'en extraire que ce qui doit être testé.

## Conventions

- Kotlin : indentation de 2 espaces, commentaires courts expliquant le *pourquoi*.
- Textes visibles dans `res/values` (français, par défaut) et `res/values-en`. Aucun texte en dur ajouté.
- Français simple, phrases courtes, pas de jargon dans le mode quotidien.
- Commits en français ou en anglais, à l'impératif, un sujet par commit.
- Mettre à jour TESTING.md dans le commit qui change un statut.

## Git

- `origin` : `lucas-teks/meta_vision_fr`. `upstream` : `soumyadippal04/meta_vision`, lecture seule (URL de push désactivée localement). Origine : `KeonyRus/tupo_vision`, licence MIT à conserver.
- Développement sur `dev/rc1`. Seule la fusion dans `main` publie une release.
- L'historique public contient une ancienne clé, `signing/debug.keystore` : compromise, à ne jamais réutiliser.
