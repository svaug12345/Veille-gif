# On sort ?

(nom de chantier : Veille GIF — le dépôt et le nom technique de l'appli gardent ce nom)

Veille des sorties autour de Gif-sur-Yvette : spectacles, fêtes locales, marchés de Noël,
vie associative, plateau de Moulon… pour ne plus passer à côté.

## Où en est le projet (10 déc. 2026)

| Brique | État |
|---|---|
| Robot de collecte (`robot/`) | écrit et vérifié par `node robot/test.mjs` ; première vraie lecture des sites à contrôler |
| Mail du jeudi soir (`robot/mail.mjs`) | écrit ; attend le secret `RESEND_API_KEY` et le destinataire `MAIL_DEST` |
| Appli Android (`app/`) | version 0.3.0 : mise à jour en un clic depuis l'appli, réglages en plein écran et feuilles redessinées ; design « soir de fête » avec images, carte « À l'affiche », fiche détaillée, rubriques Paris et « Ça nous tente », carte OpenStreetMap, filtres (trajet, genres, gratuit, complet), partage, IA, signalement |
| Interface tablette / ordinateur | reportée : pour l'instant, uniquement l'appli téléphone |

## Comment ça marche

1. Chaque nuit, GitHub Actions lance `robot/collecte.mjs`.
2. Le robot lit les sources de `robot/sources.json` : la base ouverte OpenAgenda (sans IA)
   et les pages d'agenda des communes et des salles (texte de la page lu par l'IA Claude).
3. Il retire les doublons, calcule un temps de trajet **estimé** depuis Gif en voiture
   (`robot/communes.json`) et en RER B (`robot/gares-rer.json`), puis écrit `data/evenements.json`.
4. L'appli télécharge ce fichier. Le jeudi soir, `robot/mail.mjs` envoie les idées du week-end.

## Mise à jour de l'appli

Chaque changement dans `app/` poussé sur `main` (avec `versionCode` et `versionName` augmentés) publie
un APK dans « Releases ». L'appli le repère à l'ouverture ; le bouton « Mettre à jour » le télécharge,
contrôle son empreinte SHA-256 et l'installe par-dessus l'ancienne version (`MiseAJour.kt`).
Android demande une autorisation la première fois, et l'appli est à rouvrir après l'installation.

## Signaler un oubli

Ouvrir un ticket (« issue ») dont le titre commence par `[Oubli]`, par exemple
`[Oubli] le pub d'Orsay fait un quiz tous les jeudis`. La nuit suivante, le robot le lit,
ajoute le lieu aux sources surveillées, répond dans le ticket et le ferme.
Seuls les tickets du propriétaire du dépôt sont écoutés.

## Réglages à faire dans le dépôt (Settings → Secrets and variables → Actions)

| Nom | Type | Rôle |
|---|---|---|
| `ANTHROPIC_API_KEY` | secret | clé de l'API Claude : sans elle, seul OpenAgenda est lu |
| `RESEND_API_KEY` | secret | envoi du mail du jeudi |
| `MAIL_DEST` | variable ou secret | adresse(s) qui reçoivent le mail |
| `MAIL_EXPEDITEUR` | variable | ex. `On sort ? <veille@baiji.fr>` |
| `PROFIL_FAMILLE` | variable | pour qui on cherche (âges des enfants…), donné à l'IA |
| `MODELE_IA` | variable | modèle Claude du robot (par défaut `claude-haiku-5-5`) |

## Idées retenues pour la suite

Rubrique Paris (spectacles, ateliers et découvertes pour enfants), partage avec codes
d'invitation et quotas, écran d'administration avec interrupteurs par fonction, filtre par âge,
météo du week-end, alerte d'ouverture des réservations, liste « ça nous tente » partagée,
filtre gratuit / petit prix, carte, suivi d'un lieu ou d'une troupe, carnet « on y est allés »,
partage WhatsApp, notification de dernière minute.

## Billetteries : où on en est

Eventbrite refuse le robot (erreur 405) : source retirée le 10 déc. 2026. Pistes restantes pour
capter ce que les billetteries mettent en avant, et l'état « complet » : HelloAsso (associations),
Billetweb, les pages « agenda » de Fnac Spectacles et Ticketmaster (souvent fermées aux robots ou
soumises à une clé d'accès). À reprendre une fois la clé IA en place.
