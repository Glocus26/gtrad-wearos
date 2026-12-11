# Traduction pour Wear OS

Google Traduction sur la montre, comme une app Google : tu parles (ou tu tapes), la montre
traduit avec le **vrai moteur de Google**, affiche le résultat et le lit à voix haute. Autonome : fonctionne en Wi-Fi ou en LTE, sans le téléphone.

Pensée pour la **Pixel Watch 2** (Wear OS 4 à 7), en **Material 3 Expressive** avec les couleurs
dynamiques de la montre, en français et en anglais.

| Accueil | Écoute | Traduction | Conversation | Tuile | Hors connexion |
|:--:|:--:|:--:|:--:|:--:|:--:|
| ![Accueil](docs/home.png) | ![Écoute](docs/listen.png) | ![Traduction](docs/result.png) | ![Conversation](docs/conversation.png) | ![Tuile](docs/tile.png) | ![Hors connexion](docs/offline.png) |

Quinze captures prises sur l'émulateur Wear OS (écran rond de la Pixel Watch 2) :
[docs/captures.png](docs/captures.png), et une par écran dans `docs/captures/`.

- **Voix ou clavier**, détection automatique de la langue, plus de 130 langues ;
- **lecture à voix haute** de la traduction, affichage **plein écran** à montrer à ton interlocuteur ;
- **conversation** : un micro par langue, chaque phrase est traduite et lue dans l'autre langue ;
- **historique** et **favoris**, conservés sur la montre ;
- **tuile** et **complication** pour lancer une traduction depuis le cadran ;
- **hors connexion** : les langues téléchargées sont traduites sur la montre quand il n'y a pas de réseau.

> Projet personnel, non affilié à Google. Le nom et le logo Google Traduction appartiennent à
> Google : l'APK est destiné à ton usage personnel, pas à être distribué.

## Avec ou sans clé API

L'app traduit de deux façons, et choisit seule :

| | Sans clé (mode gratuit) | Avec une clé Google Cloud |
|---|---|---|
| Service | celui du site translate.google.com | API officielle Cloud Translation |
| Mise en route | aucune : installer l'APK | clé + facturation Google Cloud (ci-dessous) |
| Fiabilité | **non garantie** : ce n'est pas une API officielle, Google peut la limiter ou la refuser sans prévenir (l'app affiche alors « Service gratuit refusé ») | garantie, 500 000 caractères offerts par mois |
| Dictée et lecture | celles de la montre | celles de la montre, plus Google Cloud pour les langues qu'elle ne gère pas |

Dès qu'une clé est présente (dans l'APK ou saisie dans *Paramètres > Clé API*), c'est elle qui
sert ; sans clé, l'app passe par le service gratuit. Les langues téléchargées restent traduites
sur la montre dans les deux cas quand le réseau ou Google fait défaut.

## Mise en route avec une clé (≈ 10 minutes, une seule fois)

Google ne fournit officiellement son moteur de traduction aux applications qu'à travers Google
Cloud, avec une **clé API** personnelle. Pour une traduction fiable, il faut donc créer la tienne,
puis lancer un script qui fait le reste.

### 1. La clé API Google Cloud (≈ 5 minutes)

Sur <https://console.cloud.google.com>, avec ton compte Google :

1. **Créer un projet** (menu déroulant en haut > *Nouveau projet*), par exemple « Traduction montre ».
2. **Facturation** : *Facturation > Associer un compte de facturation* (carte bancaire). Google
   l'exige même pour rester dans la partie gratuite : **500 000 caractères par mois sont offerts**
   (une phrase dictée fait 50 à 100 caractères, soit plusieurs milliers de traductions), puis
   20 $ par million de caractères ([tarifs](https://cloud.google.com/translate/pricing)).
   Pour être tranquille : *Facturation > Budgets et alertes* > un budget de 1 € avec alerte par e-mail.
3. **Activer les API** : *API et services > Bibliothèque*, chercher puis *Activer* :
   - **Cloud Translation API** (indispensable) ;
   - **Cloud Speech-to-Text API** et **Cloud Text-to-Speech API** (facultatives) : elles prennent
     le relais pour dicter ou lire dans les langues que la montre ne gère pas elle-même. Elles ont
     aussi leur quota gratuit mensuel (60 minutes de dictée, 1 à 4 millions de caractères lus).
4. **Créer la clé** : *API et services > Identifiants > Créer des identifiants > Clé API*.
   Copie la clé (elle commence par `AIza`).
5. **Restreindre la clé** (conseillé), en cliquant dessus dans la liste :
   - *Restrictions relatives aux API* > *Restreindre la clé* > cocher les API activées à l'étape 3 ;
   - *Restrictions relatives aux applications* > *Applications Android* > *Ajouter* : le nom du
     package `com.ddc.wear.translate` et l'empreinte SHA-1 que le script affiche. La clé ne
     fonctionne alors plus que depuis cette app.

### 2. Le script

```
python tools/setup.py
```

Il demande la clé, **la vérifie auprès de Google** (et te dit précisément ce qui manque : API non
activée, facturation, restriction…), compile l'APK signé dans `release/Traduction-WearOS.apk`,
puis l'installe en te guidant pour connecter la montre.

Sans clé (`python tools/setup.py --no-key`), l'APK se compile quand même et traduit en mode
gratuit ; une clé peut être ajoutée plus tard sur la montre, dans *Paramètres > Clé API* (au moment de taper, le téléphone propose son propre
clavier : on peut y coller la clé).

### 3. Installation sur la montre (adb sans fil)

Une Pixel Watch n'a pas de port de données : tout passe par le Wi-Fi.

1. Sur la montre : *Paramètres > Système > À propos > Versions* > toucher 7 fois *Numéro de build*.
2. *Paramètres > Options pour les développeurs* > **Débogage sans fil** (montre et PC sur le même
   Wi-Fi) > *Associer un nouvel appareil* : la montre affiche une adresse `IP:port` et un code.
3. Le script pose ces questions lui-même. À la main, cela donne
   (`adb` se trouve dans `%LOCALAPPDATA%\Android\Sdk\platform-tools`) :

   ```
   adb pair 192.168.1.42:37123        # adresse et code affichés par « Associer »
   adb connect 192.168.1.42:41234     # adresse affichée sur l'écran « Débogage sans fil »
   adb install -r release\Traduction-WearOS.apk
   ```

Sans PC : l'APK s'installe aussi depuis le téléphone avec une app comme *Bugjaeger* ou
*Wear Installer 2* (même principe : débogage sans fil, association, puis choix du fichier APK).

Ensuite : ouvre **Traduction** sur la montre et autorise le micro à la première dictée.

Pour ajouter la **tuile** : balaie jusqu'au bout des tuiles > *Ajouter* > Traduction.
Pour la **complication** : appui long sur le cadran > personnaliser > Traduction.

## Utilisation

- **Parler** : le gros micro. Parle, la traduction s'affiche et se lit dès que tu t'arrêtes
  (touche le micro pour terminer tout de suite).
- **Saisir** : le clavier, à gauche du micro.
- **Langues** : touche l'une des deux langues pour la changer, la double flèche pour les inverser.
  *Détecter la langue* laisse Google reconnaître la langue du texte.
- **Sur la traduction** : touche-la pour la réécouter ; ☆ pour la garder en favori ; ⤢ pour
  l'afficher en très grand ; *Répondre* pour traduire la réponse de ton interlocuteur dans l'autre
  sens ; touche le texte d'origine pour le corriger.
- **Conversation** : l'icône de droite. Chacun touche le micro de sa langue avant de parler.
- **Historique / favoris** : en bas de l'accueil ; appui long sur un élément pour le retirer.

### Paramètres

| Réglage | Effet |
|---|---|
| Lecture automatique | lit chaque traduction dès qu'elle arrive |
| Lecture lente | pour un interlocuteur qui découvre la langue |
| Voix de lecture | voix de la montre, Google Cloud, ou automatique (la montre d'abord) |
| Saisie vocale | reconnaissance de la montre, fenêtre système, Google Cloud, ou automatique |
| Langues hors connexion | télécharge des langues pour traduire sans réseau |
| Clé API | état de la clé, test des trois API, saisie d'une autre clé |

## Ce qui dépend de la montre

- **Dictée** : la montre reconnaît elle-même les langues courantes. Pour les autres, l'app bascule
  sur Google Cloud Speech-to-Text si l'API est activée ; sinon elle propose le clavier.
- **Lecture** : pareil, avec les voix installées sur la montre puis Google Cloud Text-to-Speech.
- **Hors connexion** (*Paramètres > Langues hors connexion*, toucher une langue pour la
  télécharger, la retoucher pour la supprimer) : il faut les deux langues de la paire, l'anglais
  étant toujours inclus. Une cinquantaine de langues sont téléchargeables (≈ 30 Mo chacune), la
  qualité est celle des modèles embarqués de Google, un peu en dessous de la traduction en ligne ;
  la dictée et la lecture hors connexion dépendent des langues installées sur la montre.
  Le téléchargement est confié au système (une notification « Download Manager » apparaît) : sans
  réseau, ou après une coupure, la langue reste sur « Téléchargement… » et reprend toute seule au
  retour de la connexion, parfois après une ou deux minutes.

## Développement

```
gradlew :app:testDebugUnitTest      # tests + captures d'écran de tous les écrans (app/build/screens)
gradlew :app:assembleDebug          # version de test, avec mode démo
gradlew :app:assembleRelease        # version finale (un seul variant à la fois sur un PC de 8 Go)
python tools/mock_google.py         # faux Google local (Cloud et service gratuit), pour les essais
```

Version de test sur un émulateur Wear OS :

```
adb shell am start -n com.ddc.wear.translate/.MainActivity --ez demo true
adb shell am start -n com.ddc.wear.translate/.MainActivity --es base_url http://10.0.2.2:8787 --es api_key AIzaSyA1234567890abcdefghijklmnopqrstuv
```

- `tools/make_logo.py` et `tools/make_icons.py` régénèrent le logo et les icônes Material Symbols.
- `keystores/` contient la clé de signature du projet (hors git) : debug et release sont signés
  avec la même clé, une version s'installe par-dessus l'autre sans perdre l'historique.
  **Garde ce dossier** : sans lui, une mise à jour demandera de désinstaller l'app d'abord.
