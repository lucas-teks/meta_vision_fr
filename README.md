# Assistant visuel

Application Android libre qui permet à une personne malvoyante de parler à Gemini de ce que voient ses lunettes Ray-Ban Meta, téléphone en poche, en français.

Fork de [Meta Vision](https://github.com/soumyadippal04/meta_vision), lui-même issu de [Tupo Vision](https://github.com/KeonyRus/tupo_vision). Licence MIT, voir [LICENSE](LICENSE). Projet indépendant, sans lien avec Meta, Google ni OpenAI.

> L'assistant se trompe parfois. Il ne doit jamais servir à décider de traverser une route, à identifier un médicament ni à juger d'un danger.

## Ce qu'elle fait

- Attend les lunettes en permanence et annonce quand elles sont prêtes, même après un passage dans l'étui.
- Démarre et arrête une conversation par un geste, une commande vocale, la notification ou un gros bouton.
- Envoie la voix et les images à Gemini **pendant la conversation seulement**. Rien n'est enregistré.
- Dit ce qui ne va pas en français simple, et propose un diagnostic complet à la personne qui l'installe.

## Installer

Android 12 ou plus, application Meta AI, lunettes compatibles, mode développeur de Meta AI et clé [Google AI Studio](https://aistudio.google.com/). Procédure complète : [GUIDE_INSTALLATION.md](GUIDE_INSTALLATION.md).

L'application s'installe à côté de Tupo Vision. Meta n'autorise qu'une application reliée aux lunettes à la fois.

## Développer

La compilation passe par GitHub Actions ([build.yml](.github/workflows/build.yml)). En local : JDK 17, SDK Android 36, `bash tools/prepare-voice.sh`, puis `./gradlew testDebugUnitTest assembleDebug`. La variante `debug` simule les lunettes avec la caméra du téléphone.

- [CLAUDE.md](CLAUDE.md) : règles, architecture, connaissances sur les lunettes
- [ROADMAP.md](ROADMAP.md) : avancement
- [TESTING.md](TESTING.md) : ce qui est testé, et comment
- [docs/SIGNATURE.md](docs/SIGNATURE.md) : signature, versions, retour arrière
