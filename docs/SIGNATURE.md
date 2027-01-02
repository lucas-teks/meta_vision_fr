# Signature, versions et retour arrière

## Pourquoi une clé permanente

Android n'installe une mise à jour que si elle est signée par la **même clé** que la version en place. Sans clé configurée, la CI en crée une nouvelle à chaque compilation : il faudrait désinstaller, donc perdre les réglages, la clé Gemini et l'enregistrement auprès de Meta.

> **Étape faite pour ce dépôt.** Pour un autre fork, elle est facultative : sans certificat, tout fonctionne, mais chaque nouvel APK impose de désinstaller le précédent et de tout ressaisir.
>
> L'ancienne release `v1.0.1` porte le même identifiant que Tupo Vision avec une autre clé : Android la refuse là où Tupo Vision est installé. Ne pas désinstaller Tupo Vision pour l'essayer.

La clé est générée une seule fois. **Si elle est perdue, plus aucune mise à jour n'est possible sans désinstallation.** Si elle fuit, n'importe qui peut fabriquer une fausse mise à jour.

L'historique public du dépôt contient une ancienne clé (`signing/debug.keystore`). Elle est compromise et ne doit jamais servir.

## Créer le certificat

Prérequis déjà présents sur le Mac : `openssl` et `gh`. Java n'est pas nécessaire. Commandes pour **fish**, à exécuter dans **une même fenêtre** de terminal.

**1. Créer un dossier privé**, hors du dépôt et hors des dossiers synchronisés par iCloud (Documents, Bureau).

```fish
set -g CLE ~/Signature-MVFR
mkdir -p $CLE; and chmod 700 $CLE; and cd $CLE
umask 077
```

**2. Choisir le mot de passe.** Créer dans le gestionnaire de mots de passe une entrée « Signature Meta Vision FR » d'au moins 24 caractères, puis coller sa valeur à l'invite. Elle n'apparaît ni à l'écran ni dans l'historique.

```fish
read --silent --global --export --prompt-str "Mot de passe de la clé : " MDP
test (string length -- $MDP) -ge 16; and echo "longueur OK"; or echo "TROP COURT : recommencer"
```

**3. Générer la clé et le fichier de signature.** L'alias `tupovision` est imposé par [app/build.gradle.kts](../app/build.gradle.kts). Validité : 30 ans.

```fish
openssl req -x509 -newkey rsa:4096 -sha256 -days 10950 -subj "/CN=MVFR" -keyout cle-temporaire.pem -out certificat.pem -passout env:MDP
openssl pkcs12 -export -inkey cle-temporaire.pem -in certificat.pem -name tupovision -keypbe AES-256-CBC -certpbe AES-256-CBC -macalg SHA256 -out meta-vision-fr.p12 -passin env:MDP -passout env:MDP
```

Le nom `MVFR` est visible par quiconque possède l'APK : ne pas le remplacer par un nom de personne.

**4. Vérifier.** La première commande doit afficher `friendlyName: tupovision`, la dernière une empreinte de 64 caractères.

```fish
openssl pkcs12 -in meta-vision-fr.p12 -passin env:MDP -nokeys | grep friendlyName
set -g EMPREINTE (openssl pkcs12 -in meta-vision-fr.p12 -passin env:MDP -nokeys | openssl x509 -noout -fingerprint -sha256 | string split -f2 = | string replace --all : '' | string lower)
echo $EMPREINTE | tee empreinte-publique.txt
```

**5. Sauvegarder avant d'aller plus loin.** Deux copies de `meta-vision-fr.p12`, dans deux endroits distincts, par exemple en pièce jointe du gestionnaire de mots de passe et sur une clé USB. Le mot de passe ne doit pas être rangé à côté du fichier sur la clé USB. Contrôler ensuite une copie en la relisant :

```fish
openssl pkcs12 -in /chemin/vers/la/copie/meta-vision-fr.p12 -passin env:MDP -noout; and echo "copie lisible"
```

**6. Envoyer les secrets à GitHub.** GitHub les chiffre et ne permet plus de les relire. L'empreinte, elle, est publique : c'est une simple variable que la CI comparera à celle de l'APK.

```fish
base64 -i meta-vision-fr.p12 | gh secret set SIGNING_KEYSTORE_B64 -R lucas-teks/meta_vision_fr
printf '%s' $MDP | gh secret set SIGNING_KEYSTORE_PASSWORD -R lucas-teks/meta_vision_fr
gh variable set SIGNING_CERT_SHA256 --body $EMPREINTE -R lucas-teks/meta_vision_fr
gh secret list -R lucas-teks/meta_vision_fr
gh variable list -R lucas-teks/meta_vision_fr
```

**7. Nettoyer.**

```fish
rm cle-temporaire.pem
set --erase MDP
cd ~
```

Le dossier `~/Signature-MVFR` peut être supprimé une fois les deux sauvegardes contrôlées.

### Ce qui a été vérifié

Les étapes 1 à 4 et 7 ont été exécutées le 1er janvier 2027 sur ce Mac (OpenSSL 4.1.0, fish 4.9.3) avec une clé jetable, détruite ensuite : alias, correspondance entre clé et certificat, refus d'un mauvais mot de passe, encodage Base64 aller-retour. La clé définitive a été créée le 2 janvier 2027. La release `v1.0.19` est la première signée avec elle : la CI a retrouvé son empreinte sur les cinq APK. **Non vérifié** : une mise à jour par-dessus sur un vrai téléphone.

### Protection des secrets en CI

- Aucune signature sur `pull_request` : les contributions externes n'accèdent pas aux secrets.
- Le fichier est écrit dans un dossier temporaire du runner, puis effacé même en cas d'échec.
- Droits `contents: read` par défaut. Seul le job de publication, limité à `main`, peut écrire.
- Actions tierces figées par SHA.
- Sur `main`, la compilation **échoue** si l'empreinte de l'APK diffère de `SIGNING_CERT_SHA256`. Une clé jetable ne peut donc plus être publiée par accident.
- Sans secrets, `dev/rc1` compile quand même, avec un nom de fichier portant `CLE-JETABLE`. Le développement n'est pas bloqué.

*Tous ces points sont en place dans [build.yml](../.github/workflows/build.yml).*

## Numéros de version

Android refuse d'installer un `versionCode` inférieur à celui en place. Règle retenue :

```
versionCode = GITHUB_RUN_NUMBER × 10 + indice de variante (0 à 9)
```

- Le compteur vient de `build.yml` et il est **commun à toutes les branches** : toute compilation plus récente a un numéro supérieur, sur `dev/rc1` comme sur `main`.
- Renommer ou remplacer `build.yml` remettrait ce compteur à zéro.
- « Re-run » conserve le numéro. Pour un APK installable par-dessus, lancer une **nouvelle** exécution.

## Retour à une version fonctionnelle

On ne réinstalle pas un ancien APK : on **recompile l'ancien code**, qui reçoit un numéro supérieur. Réglages et clé Gemini sont conservés.

```fish
gh workflow run build.yml -R lucas-teks/meta_vision_fr --ref <tag>
```

Le lancement est aussi possible depuis un téléphone : onglet **Actions** du dépôt, **Build APK**, **Run workflow**, choix du tag.

### Kit de visite

Chaque release de `main` contient les quatre APK, avec des numéros croissants dans l'ordre où l'on pourrait en avoir besoin. Pour les obtenir sans release, et tester les mises à jour de l'un à l'autre sur un émulateur :

```fish
gh workflow run build.yml -R lucas-teks/meta_vision_fr --ref dev/rc1 -f kit=true
```


| Ordre | Fichier | Contenu | Quand l'installer |
|---|---|---|---|
| 1 | `MVFR-0420-1-PRINCIPALE-sdk101.apk` | RC complète, SDK Meta 1.0.1, comme Tupo Vision | Par défaut |
| 2 | `MVFR-0421-2-ALTERNATIVE-SDK-sdk120.apk` | Même RC, SDK Meta 1.2.0 | Sessions refusées ou image dégradée, avec firmware V130 et Meta AI V302 au moins |
| 3 | `MVFR-0422-3-ORIGINE-sdk101.apk` | Comportement d'origine, signé | La RC échoue et le mode de compatibilité ne suffit pas |
| 4 | `MVFR-0423-4-RETOUR-PRINCIPALE-sdk101.apk` | Identique au n° 1 | Revenir à la RC après le n° 2 ou 3 |

`0420` est un exemple. L'APK de simulation s'appelle `MVFR-SIMULATION-….apk` ; il s'installe à côté, sous un autre nom et une autre icône.

Les APK ne s'installent que dans l'ordre croissant. Après le n° 4, tout nouveau retour arrière demande une nouvelle compilation.

**Compatibilité des données** : les versions ne font qu'ajouter des réglages. Aucun réglage existant ne change de nom, de type ou de sens, pour que la version 3 relise sans erreur les données de la version 1. Ces passages sont testés sur le POCO avant la visite (voir [TESTING.md](../TESTING.md), série U).
