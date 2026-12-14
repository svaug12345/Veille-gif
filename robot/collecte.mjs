// ============================================================================
// collecte.mjs — le robot de veille (lancé chaque nuit par GitHub Actions)
// ----------------------------------------------------------------------------
// Ce qu'il fait, dans l'ordre :
//   1. il lit les signalements de Sébastien (« tu as raté ça ») et ajoute les lieux à suivre ;
//   2. il lit chaque source de sources.json (OpenAgenda, sites des communes, salles…) ;
//   3. il nettoie : dates valides, sorties passées retirées, doublons fusionnés ;
//   4. il calcule les temps de trajet depuis Gif (voiture et RER) ;
//   5. il écrit data/evenements.json, le fichier que l'appli télécharge.
//
// Pour l'essayer à la main :   node robot/collecte.mjs
// ============================================================================
import { readFileSync, writeFileSync, existsSync, mkdirSync, appendFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import { ajouterTrajets, normaliser, GIF, trouverCommune, distanceKm } from "./trajets.mjs";
import { htmlEnTexte, empreinte, evenementsJsonLd } from "./texte.mjs";
import { iaDisponible, extraireSorties, classer, comprendreSignalement, CATEGORIES, extraireTempsForts } from "./ia.mjs";

// ----- Emplacement des fichiers (calculé à partir de ce script, pas du dossier courant) -----
const RACINE = fileURLToPath(new URL("..", import.meta.url));
const F_SOURCES = RACINE + "robot/sources.json";
const F_SORTIES = RACINE + "data/evenements.json"; // ce que lit l'appli
const F_ETAT = RACINE + "data/etat.json";          // la mémoire du robot d'une nuit à l'autre
const F_MANUELS = RACINE + "data/manuels.json";    // ce que Sébastien a signalé

// ----- Réglages -----
const JOURS_A_VENIR = 120;       // on ne garde pas ce qui commence dans plus de 4 mois
// Changer ce numéro force la relecture de toutes les pages (quand on demande de nouveaux champs à l'IA)
const VERSION_LECTURE = 4;   // 4 : un spectacle à dates séparées = une entrée par date (plus de fausse période)
const TAILLE_MAX_PAGE = 60000;   // caractères de texte envoyés à l'IA par page (limite le coût)
const VOITURE_MAX = 50;          // au-delà (et sans RER pratique), c'est trop loin : on ne garde pas

// Titres à écarter d'office (marchés alimentaires de chaque semaine, annonces commerciales en série…)
const FILTRES = JSON.parse(readFileSync(RACINE + "robot/filtres.json", "utf8"));
const A_ECARTER = FILTRES.ecarter.map((r) => new RegExp(r));
const SAUF = FILTRES.sauf.map((r) => new RegExp(r));

/** true si le titre correspond à une ligne « ecarter » de filtres.json sans être protégé par « sauf ». */
export function titreEcarte(titre) {
  const t = normaliser(titre);
  return A_ECARTER.some((r) => r.test(t)) && !SAUF.some((r) => r.test(t));
}

const lireJson = (fichier, defaut) => (existsSync(fichier) ? JSON.parse(readFileSync(fichier, "utf8")) : defaut);
const ecrireJson = (fichier, objet) => writeFileSync(fichier, JSON.stringify(objet, null, 1) + "\n");

// ============================================================================
// Dates
// ============================================================================

/** La date du jour À PARIS, au format AAAA-MM-JJ (les serveurs GitHub sont à l'heure UTC). */
export function aujourdhuiParis(maintenant = new Date()) {
  // Le format « en-CA » (Canada) a l'avantage de s'écrire AAAA-MM-JJ
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Paris" }).format(maintenant);
}

/** Ajoute (ou retire) des jours à une date AAAA-MM-JJ. */
export function plusJours(date, n) {
  const d = new Date(date + "T12:00:00Z"); // midi : aucun risque de changer de jour avec l'heure d'été
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

/** Jour de la semaine d'une date : 1 = lundi … 7 = dimanche. */
export function jourSemaine(date) {
  return new Date(date + "T12:00:00Z").getUTCDay() || 7;
}

const DATE_OK = /^\d{4}-\d{2}-\d{2}$/;

// ============================================================================
// Nettoyage d'une sortie
// ============================================================================

/** Identifiant stable d'une sortie : il ne change pas d'une nuit à l'autre (utile pour les pouces de l'appli). */
export function identifiant(sortie) {
  return createHash("sha1").update(`${normaliser(sortie.titre)}|${sortie.debut}|${normaliser(sortie.ville)}`).digest("hex").slice(0, 12);
}

/**
 * Vérifie et met en forme une sortie brute (venue de l'IA, d'OpenAgenda ou d'un signalement).
 * Renvoie null si elle est inutilisable (pas de titre, date illisible, déjà passée, trop lointaine).
 */
export function nettoyer(brute, source, aujourdhui) {
  const titre = String(brute.titre ?? "").replace(/\s+/g, " ").trim();
  const debut = String(brute.debut ?? "").slice(0, 10);
  let fin = String(brute.fin ?? "").slice(0, 10);
  if (!titre || !DATE_OK.test(debut) || titreEcarte(titre)) return null;
  if (!DATE_OK.test(fin) || fin < debut) fin = debut;
  if (fin < aujourdhui) return null;                                // déjà passée
  if (debut > plusJours(aujourdhui, JOURS_A_VENIR)) return null;    // trop loin dans le temps

  const heure = /^\d{1,2}:\d{2}$/.test(brute.heure ?? "") ? brute.heure.padStart(5, "0") : null;
  const sortie = {
    titre: titre.slice(0, 140),
    debut, fin, heure,
    ...lieuEtAdresse(brute.lieu ?? source.lieu, brute.adresse),
    ville: String(brute.ville || source.ville || "").trim(),
    lat: Number.isFinite(brute.lat) ? brute.lat : null,
    lon: Number.isFinite(brute.lon) ? brute.lon : null,
    // Quand la source ne dit rien (pages lues sans IA), on devine avec les mots du titre et du résumé
    categorie: CATEGORIES.includes(brute.categorie) ? brute.categorie : devinerCategorie(normaliser(`${titre} ${brute.resume ?? ""}`)),
    public: ["famille", "adultes", "tous"].includes(brute.public) ? brute.public : devinerPublic(normaliser(`${titre} ${brute.resume ?? ""}`)),
    ageMin: Number.isInteger(brute.ageMin) ? brute.ageMin : null,
    gratuit: typeof brute.gratuit === "boolean" ? brute.gratuit : null,
    prix: brute.prix ? String(brute.prix).slice(0, 40) : null,
    resume: brute.resume ? String(brute.resume).replace(/\s+/g, " ").trim().slice(0, 260) : null,
    // On n'accepte que de vraies adresses web (jamais de « javascript: » ou autre)
    url: /^https?:\/\//.test(brute.url ?? "") ? brute.url : source.url ?? null,
    // true quand on n'a pas de page propre à la sortie : le lien mène seulement à l'agenda où on l'a lue
    // (ex. l'expo du Val Fleury lue sur le site de Gometz). L'appli propose alors de la chercher sur le web.
    // On ne le signale que si la sortie a lieu dans une AUTRE commune que celle de la page : la page de la MJC
    // de Gif décrit bien ses propres spectacles, celle de Gometz ne dit presque rien du Val Fleury à Gif.
    pageAgenda: (!/^https?:\/\//.test(brute.url ?? "") || brute.url === source.url)
      && !!brute.ville && !!source.ville && normaliser(brute.ville) !== normaliser(source.ville),
    image: /^https?:\/\//.test(brute.image ?? "") ? brute.image : null,
    autresDates: Number.isInteger(brute.autresDates) && brute.autresDates > 0 ? brute.autresDates : null, // d'autres jours prévus plus tard
    source: source.id,
    sourceNom: source.nom,
  };
  if (brute.zone === "paris") sortie.zone = "paris"; // rubrique à part dans l'appli
  // « Complet » : on ne regarde que le titre et les conditions de billetterie
  // (dans une description, « programme complet » ne voudrait rien dire).
  if (/\b(complet|complete|sold out|guichets fermes)\b/.test(normaliser(`${titre} ${brute.prix ?? ""} ${brute.conditions ?? ""}`))) sortie.complet = true;
  if (brute.classeParIa) sortie.classeParIa = true; // déjà classée par l'IA : inutile de la reclasser
  // Une image lue par l'IA sur une page LISTE (plusieurs événements) peut appartenir au voisin
  // (ex. l'affiche d'un spectacle d'humour collée sur la visite du musée Devos). Si la sortie a sa propre
  // page, on vérifiera plus tard l'image sur cette page-là, qui fait foi.
  if (brute.classeParIa && sortie.image && sortie.url && sortie.url !== source.url) sortie.imageDeListe = true;
  sortie.id = identifiant(sortie);
  return sortie;
}

/**
 * Deux sources annoncent souvent la même sortie (la mairie ET OpenAgenda).
 * On les reconnaît à « même titre + même jour de début » et on garde la fiche la plus complète,
 * complétée par les informations de l'autre.
 */
/**
 * Deux titres parlent-ils du même événement ?
 * « Alea Moretti : l'aventure immersive » et « Alea Moretti : l'aventure immersive à Verrières-le-Buisson » : oui.
 * On compare les mots (sans accents ni petits mots) : l'un contient l'autre, ou ils partagent 70 % de leurs mots.
 */
export function titresProches(a, b, ville = "") {
  // Le nom de la ville ne compte pas : « Marché de Noël de Marcoussis » = « Marché de noël » à Marcoussis
  const villes = new Set(normaliser(ville).split(" "));
  const mots = (t) => new Set(normaliser(t).split(" ").filter((m) => m.length > 2 && !villes.has(m)));
  // Des nombres différents désignent deux séances distinctes : « Atelier codage 8-11 ans » ≠ « 11-15 ans »
  const nombres = (t) => (t.match(/\d+/g) ?? []).sort().join(",");
  if (nombres(a) && nombres(b) && nombres(a) !== nombres(b)) return false;
  const A = mots(a), B = mots(b);
  if (!A.size || !B.size) return false;
  const communs = [...A].filter((m) => B.has(m)).length;
  const petit = Math.min(A.size, B.size);
  // Tous les mots du titre court se retrouvent dans le long (3 mots au moins, pour ne pas confondre
  // deux « Vide-greniers » différents), ou bien les deux titres se recouvrent à 70 %
  return (communs === petit && petit >= 3) || communs / (A.size + B.size - communs) >= 0.7;
}

/**
 * La même sortie peut arriver par plusieurs sources (deux pages Alentoor, la mairie et OpenAgenda…).
 * Deux sorties sont des doublons si elles ont la même date de début, des titres proches,
 * et la même ville ou la même page. On garde la plus complète, enrichie des champs de l'autre.
 */
export function dedoublonner(sorties) {
  const richesse = (s) => Object.values(s).filter((v) => v !== null && v !== "").length;
  const parJour = new Map();          // regroupe par date de début : on ne compare que des sorties du même jour
  for (const s of sorties) {
    const groupe = parJour.get(s.debut) ?? [];
    const i = groupe.findIndex((d) => titresProches(d.titre, s.titre, s.ville ?? "")
      && (normaliser(d.ville ?? "") === normaliser(s.ville ?? "") || (d.url && d.url === s.url)));
    if (i < 0) { groupe.push(s); parJour.set(s.debut, groupe); continue; }
    const deja = groupe[i];
    const [meilleure, autre] = richesse(s) > richesse(deja) ? [s, deja] : [deja, s];
    for (const [champ, valeur] of Object.entries(autre)) if (meilleure[champ] == null) meilleure[champ] = valeur;
    groupe[i] = meilleure;
  }
  return [...parJour.values()].flat();
}

// ============================================================================
// Source « OpenAgenda » : données déjà structurées, pas besoin d'IA pour les lire
// ============================================================================

/** Premier champ non vide parmi plusieurs noms possibles (les noms varient selon le jeu de données). */
const premier = (objet, ...noms) => { for (const n of noms) if (objet[n] != null && objet[n] !== "") return objet[n]; return null; };

/**
 * Dans OpenAgenda, un événement peut avoir beaucoup de dates (« certains dimanches de 2024 à 2027 »).
 * Le champ "timings" les liste toutes. On cherche ici la PROCHAINE date à venir :
 *   - debut = le jour de la prochaine séance ;
 *   - fin   = le dernier jour si les séances se suivent sans trou (une expo ouverte tous les jours),
 *             sinon le même jour (un atelier une fois par mois) ;
 *   - autresDates = le nombre d'autres jours prévus plus tard.
 * Renvoie null si le champ est absent ou illisible (on se rabat alors sur première/dernière date).
 */
export function prochaineSeance(timings, aujourdhui) {
  let seances;
  try { seances = typeof timings === "string" ? JSON.parse(timings) : timings; } catch { return null; }
  if (!Array.isArray(seances) || !seances.length) return null;
  const heureParis = new Intl.DateTimeFormat("fr-FR", { timeZone: "Europe/Paris", hour: "2-digit", minute: "2-digit" });
  // Pour chaque jour à venir, on garde l'heure de la première séance de ce jour
  const parJour = new Map();
  for (const s of seances) {
    const debut = new Date(s.begin), fin = new Date(s.end ?? s.begin);
    if (isNaN(debut) || isNaN(fin)) continue;
    // Une séance qui s'étale sur plusieurs jours compte pour chacun de ses jours
    for (let jour = aujourdhuiParis(debut); jour <= aujourdhuiParis(fin); jour = plusJours(jour, 1)) {
      if (jour < aujourdhui) continue;
      const heure = jour === aujourdhuiParis(debut) ? heureParis.format(debut) : null;
      if (!parJour.has(jour) || (heure && (parJour.get(jour) ?? "99") > heure)) parJour.set(jour, heure);
      if (parJour.size > 400) break;
    }
  }
  const jours = [...parJour.keys()].sort();
  if (!jours.length) return null;
  let i = 0;
  while (i + 1 < jours.length && jours[i + 1] === plusJours(jours[i], 1)) i++; // jours qui se suivent
  const heure = parJour.get(jours[0]);
  return { debut: jours[0], fin: jours[i], heure: heure === "00:00" ? null : heure, autresDates: jours.length - 1 - i };
}

/** Convertit une ligne d'OpenAgenda vers notre format de sortie brute. */
export function depuisOpenAgenda(r, aujourdhui = aujourdhuiParis()) {
  const coord = premier(r, "location_coordinates", "latlon", "geo_point_2d") ?? {};
  const debut = String(premier(r, "firstdate_begin", "date_start", "firstdate") ?? "");
  const fin = String(premier(r, "lastdate_end", "date_end", "lastdate") ?? "");
  const description = String(premier(r, "description_fr", "description", "free_text") ?? "").replace(/<[^>]+>/g, " ");
  const motsCles = [].concat(premier(r, "keywords_fr", "tags") ?? []).join(" ");
  const ageMin = Number(premier(r, "age_min")), ageMax = Number(premier(r, "age_max"));
  const conditions = String(premier(r, "conditions_fr", "pricing_info") ?? "");
  const tout = normaliser(`${premier(r, "title_fr", "title")} ${description} ${motsCles}`);

  // Sans IA, on devine le public avec l'âge indiqué et quelques mots-clés (l'IA affinera ensuite)
  let publicVise = devinerPublic(tout);
  if (ageMax && ageMax <= 14) publicVise = "famille";
  else if (ageMin >= 16) publicVise = "adultes";

  // Les dates : d'abord la prochaine séance ; à défaut, la première et la dernière date connues
  const dateDebut = new Date(debut);
  const heureBrute = isNaN(dateDebut) ? null : new Intl.DateTimeFormat("fr-FR", { timeZone: "Europe/Paris", hour: "2-digit", minute: "2-digit" }).format(dateDebut);
  const seance = prochaineSeance(r.timings, aujourdhui) ?? {
    debut: isNaN(dateDebut) ? debut.slice(0, 10) : aujourdhuiParis(dateDebut),
    fin: isNaN(new Date(fin)) ? fin.slice(0, 10) : aujourdhuiParis(new Date(fin)),
    heure: heureBrute === "00:00" ? null : heureBrute,
    autresDates: 0,
  };

  return {
    titre: premier(r, "title_fr", "title"),
    ...seance,
    lieu: premier(r, "location_name", "placename"),
    ville: premier(r, "location_city", "city"),
    lat: Number(coord.lat), lon: Number(coord.lon),
    categorie: devinerCategorie(tout),
    public: publicVise,
    ageMin: ageMin > 0 ? ageMin : null,
    gratuit: /gratuit|entree libre|libre acces/.test(normaliser(conditions)) ? true : null,
    prix: conditions && conditions.length <= 40 ? conditions : null,
    conditions,
    resume: description.replace(/\s+/g, " ").trim().slice(0, 220) || null,
    url: premier(r, "canonicalurl", "link"),
    image: premier(r, "image", "thumbnail"),
  };
}

/** Public deviné à partir des mots du titre et de la description (texte déjà normalisé). */
export function devinerPublic(t) {
  if (/\b(enfants?|jeune public|familles?|familial|familiale|contes?|marionnettes?|gouter|parent enfant|des \d+ ans|a partir de \d+ ans|jouets?|kids|bebes?)\b/.test(t)) return "famille";
  return "tous";
}

/** Catégorie devinée à partir des mots du titre et de la description (texte déjà normalisé). */
/** Vide-greniers et compagnie : un genre à part, pour pouvoir les cacher d'un geste dans l'appli. */
const BROCANTE = /\b(brocantes?|vide ?greniers?|vide dressing|vide local|foire a tout|bourses? aux|puces|objets? de brocante|salon .*collections?)\b/;

/**
 * Sépare le NOM d'un lieu de son adresse : les sources mettent souvent « Rue de Limours » dans le nom du lieu.
 * Si le « lieu » commence par un mot de voirie (rue, avenue…) ou par un numéro, c'est en fait une adresse.
 * (« Place du marché » reste un nom de lieu : on s'y donne rendez-vous.)
 */
export function lieuEtAdresse(lieu, adresse) {
  const propre = (x) => (x ? String(x).replace(/\s+/g, " ").trim().slice(0, 100) || null : null);
  let nom = propre(lieu), rue = propre(adresse);
  if (nom && (/^(\d+\s*(bis|ter)?\s*,?\s*)?(rue|avenue|av\.?|boulevard|bd|chemin|allee|allée|impasse|route|quai)\b/i.test(nom) || /^\d+\s*(bis|ter)?\s*,?\s*(place|square|cours)\b/i.test(nom))) {
    rue = rue ?? nom;
    nom = null;
  }
  // « place Georges Pompidou » en lieu ET en adresse : ce n'est pas un nom de salle
  if (nom && rue && nom.toLowerCase() === rue.toLowerCase()) nom = null;
  return { lieu: nom, adresse: rue };
}

export function devinerCategorie(t) {
  if (/\b(concert|musique|orchestre|chorale|jazz|recital|fanfare)\b/.test(t)) return "concert";
  if (/\b(theatre|spectacle|danse|cirque|impro|improvisation|humour|marionnettes?|contes?)\b/.test(t)) return "spectacle";
  if (/\b(cinema|projection|film|cine)\b/.test(t)) return "cinema";
  if (/\b(exposition|expo|vernissage|musee)\b/.test(t)) return "expo";
  if (BROCANTE.test(t)) return "brocante";
  if (/\b(marche de noel|marche|braderie)\b/.test(t)) return "marche";
  if (/\b(fete|carnaval|feu d artifice|bal|kermesse|festival|loto|caisses a savon)\b/.test(t)) return "fete";
  if (/\b(atelier|stage|initiation)\b/.test(t)) return "atelier";
  if (/\b(conference|rencontre|debat|cafe)\b/.test(t)) return "conference";
  if (/\b(course|tournoi|match|randonnee sportive|trail|competition)\b/.test(t)) return "sport";
  if (/\b(balade|randonnee|nature|jardin|foret|oiseaux)\b/.test(t)) return "nature";
  return "autre";
}

/** Télécharge les sorties d'OpenAgenda dans un rayon autour de Gif, page par page (100 lignes à la fois). */
async function lireOpenAgenda(source, aujourdhui) {
  const base = source.url ?? "https://public.opendatasoft.com/api/explore/v2.1/catalog/datasets/evenements-publics-openagenda/records";
  const filtre = [
    `within_distance(location_coordinates, geom'POINT(${GIF.lon} ${GIF.lat})', ${source.rayonKm ?? 25}km)`,
    `lastdate_end >= date'${aujourdhui}'`,
    `firstdate_begin <= date'${plusJours(aujourdhui, JOURS_A_VENIR)}'`,
  ].join(" AND ");
  const brutes = [];
  for (let debut = 0; debut < 2000; debut += 100) {
    const url = `${base}?where=${encodeURIComponent(filtre)}&order_by=firstdate_begin&limit=100&offset=${debut}`;
    const r = await fetch(url, { signal: AbortSignal.timeout(40000) });
    if (!r.ok) throw new Error(`HTTP ${r.status} : ${(await r.text()).slice(0, 200)}`);
    const { results = [] } = await r.json();
    brutes.push(...results.map((ligne) => depuisOpenAgenda(ligne, aujourdhui)));
    if (results.length < 100) break;
  }
  return brutes;
}

// ============================================================================
// Source « paris » : la base ouverte « Que faire à Paris » de la Ville de Paris
// ============================================================================
// Paris produit des milliers d'événements : sans tri, ils noieraient le local.
// On ne garde donc que deux volets, et ces sorties vont dans une rubrique à part de l'appli :
//   1. les spectacles (théâtre, cirque, danse, humour, concerts) ;
//   2. les activités pour enfants (ateliers, découvertes, contes, jeux).

const MOTS_SPECTACLE = /\b(theatre|spectacles?|cirque|danse|humour|concerts?|comedie musicale|marionnettes?|magie|opera|stand up)\b/;
const MOTS_ENFANTS = /\b(enfants?|famille|familles|jeune public|kids|ados?|adolescents?|tout petits?|bebes?|ludique|jeux)\b/;

/** Convertit une ligne de « Que faire à Paris » vers notre format (ou null si elle n'entre dans aucun volet). */
export function depuisParis(r, aujourdhui = aujourdhuiParis()) {
  const tags = [].concat(premier(r, "qfap_tags", "tags") ?? []).join(" ");
  const chapo = String(premier(r, "lead_text", "description") ?? "").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
  const publicDecrit = String(premier(r, "audience") ?? "");
  const titre = String(premier(r, "title") ?? "");
  const etiquettes = normaliser(`${tags} ${publicDecrit}`);
  const tout = normaliser(`${titre} ${chapo} ${tags}`);

  const pourEnfants = MOTS_ENFANTS.test(etiquettes) || MOTS_ENFANTS.test(normaliser(titre));
  const spectacle = MOTS_SPECTACLE.test(normaliser(`${tags} ${titre}`));
  if (!pourEnfants && !spectacle) return null;

  // Les séances sont écrites « début_fin;début_fin;… » : on les remet au format de prochaineSeance()
  const seances = String(premier(r, "occurrences") ?? "").split(";").map((o) => o.split("_")).filter((o) => o.length === 2).map(([begin, end]) => ({ begin, end }));
  const debutBrut = String(premier(r, "date_start") ?? ""), finBrut = String(premier(r, "date_end") ?? "");
  const seance = prochaineSeance(seances, aujourdhui) ?? {
    debut: isNaN(new Date(debutBrut)) ? debutBrut.slice(0, 10) : aujourdhuiParis(new Date(debutBrut)),
    fin: isNaN(new Date(finBrut)) ? finBrut.slice(0, 10) : aujourdhuiParis(new Date(finBrut)),
    heure: null, autresDates: 0,
  };
  const coord = premier(r, "lat_lon", "geo_point_2d") ?? {};
  const prixDetail = String(premier(r, "price_detail") ?? "").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
  const age = /(?:des|a partir de)\s+(\d{1,2})\s+ans/.exec(normaliser(publicDecrit));

  return {
    titre,
    ...seance,
    lieu: premier(r, "address_name"),
    ville: "Paris",
    lat: Number(coord.lat), lon: Number(coord.lon),
    categorie: devinerCategorie(tout),
    public: pourEnfants ? "famille" : "tous",
    ageMin: age ? Number(age[1]) : null,
    gratuit: /gratuit/.test(normaliser(String(premier(r, "price_type") ?? ""))) ? true : null,
    prix: prixDetail && prixDetail.length <= 40 ? prixDetail : null,
    conditions: prixDetail,
    resume: chapo.slice(0, 220) || null,
    url: premier(r, "url"),
    image: premier(r, "cover_url"),
    zone: "paris",
  };
}

async function lireParis(source, aujourdhui) {
  const base = source.url ?? "https://opendata.paris.fr/api/explore/v2.1/catalog/datasets/que-faire-a-paris-/records";
  const filtre = `date_end >= date'${aujourdhui}' AND date_start <= date'${plusJours(aujourdhui, source.joursAVenir ?? 45)}'`;
  const gardees = [];
  for (let debut = 0; debut < 3000 && gardees.length < 600; debut += 100) {
    const url = `${base}?where=${encodeURIComponent(filtre)}&order_by=date_start%20desc&limit=100&offset=${debut}`;
    const r = await fetch(url, { signal: AbortSignal.timeout(40000) });
    if (!r.ok) throw new Error(`HTTP ${r.status} : ${(await r.text()).slice(0, 200)}`);
    const { results = [] } = await r.json();
    if (!lireParis.exemple) lireParis.exemple = results[0]; // un exemple brut, pour la mise au point
    gardees.push(...results.map((ligne) => depuisParis(ligne, aujourdhui)).filter(Boolean));
    if (results.length < 100) break;
  }
  // On garde les plus proches dans le temps, jusqu'au maximum demandé
  const limite = plusJours(aujourdhui, source.joursAVenir ?? 45);
  return gardees.filter((s) => s.debut <= limite).sort((a, b) => a.debut.localeCompare(b.debut)).slice(0, source.maximum ?? 160);
}

// ============================================================================
// Source « page » : une page d'agenda quelconque, lue par l'IA
// ============================================================================

/**
 * Lit une page d'agenda. Pour ne pas payer l'IA inutilement, on garde une empreinte du texte
 * de la page : si elle est identique à celle de la nuit dernière, on reprend les sorties déjà extraites.
 */
async function lirePage(source, memoire, aujourdhui) {
  const r = await fetch(source.url, {
    signal: AbortSignal.timeout(40000),
    redirect: "follow",
    // Certains sites refusent les robots sans « carte de visite » : on se présente comme un navigateur
    headers: { "user-agent": "Mozilla/5.0 (compatible; VeilleGif/1.0; +https://github.com/svaug12345/Veille-gif)", "accept-language": "fr-FR,fr;q=0.9" },
  });
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
  const html = await r.text();
  const texte = htmlEnTexte(html, source.url).slice(0, TAILLE_MAX_PAGE);
  const jsonLd = evenementsJsonLd(html);
  const marque = empreinte(texte);

  if (memoire.empreinte === marque && Array.isArray(memoire.sorties) && memoire.avecIa === iaDisponible() && memoire.v === VERSION_LECTURE) {
    return { brutes: memoire.sorties, message: "page inchangée depuis la dernière lecture", memoire };
  }
  let brutes = jsonLd;
  let message = `${texte.length} caractères lus`;
  if (iaDisponible()) {
    let parIa;
    try { parIa = await extraireSorties(texte, source, aujourdhui); }
    catch (e) {
      // L'IA a échoué : plutôt que de perdre la source, on garde ce qu'on savait déjà et ce qui se lit sans elle.
      // La mémoire reste inchangée : la page sera donc relue la nuit prochaine.
      brutes = [...(memoire.sorties ?? []), ...jsonLd];
      if (!brutes.length) throw e;
      return { brutes, message: `lue sans l'IA (${String(e.message).slice(0, 120)})`, memoire };
    }
    // Si la page fournit aussi du JSON-LD, on le garde : dedoublonner() fusionnera les deux
    brutes = [...parIa.map((s) => ({ ...s, classeParIa: true })), ...jsonLd];
    message += `, ${parIa.length} sorties trouvées par l'IA`;
  } else {
    message += jsonLd.length ? `, ${jsonLd.length} sorties lues sans IA` : " — en attente de la clé IA pour en extraire les sorties";
  }
  return { brutes, message, memoire: { empreinte: marque, sorties: brutes, avecIa: iaDisponible(), v: VERSION_LECTURE } };
}

// ============================================================================
// Communes inconnues : retrouvées dans la base officielle des communes (geo.api.gouv.fr)
// ============================================================================

/**
 * Pour chaque ville absente de communes.json, demande sa position à geo.api.gouv.fr (gratuit, sans clé)
 * et la garde en mémoire. Plusieurs communes portent le même nom (Saint-Aubin…) : on prend la plus proche de Gif.
 * Ainsi Noisy-le-Grand ou Savigny-le-Temple reçoivent un vrai temps de trajet… et disparaissent si c'est trop loin.
 */
async function retrouverCommunes(sorties, memoire) {
  const inconnues = [...new Set(sorties.filter((s) => !Number.isFinite(s.lat) && s.ville && !trouverCommune(s.ville)).map((s) => normaliser(s.ville)))]
    .filter((n) => n && !(n in memoire)).slice(0, 80);
  for (const nom of inconnues) {
    try {
      const r = await fetch(`https://geo.api.gouv.fr/communes?nom=${encodeURIComponent(nom)}&fields=centre&limit=10`, { signal: AbortSignal.timeout(10000) });
      const liste = r.ok ? await r.json() : [];
      const points = liste.filter((c) => c.centre?.coordinates).map((c) => ({ lat: c.centre.coordinates[1], lon: c.centre.coordinates[0] }));
      points.sort((a, b) => distanceKm(GIF, a) - distanceKm(GIF, b));
      memoire[nom] = points[0] ?? null;
    } catch { /* on réessaiera la nuit prochaine */ }
  }
  console.log(`  Communes retrouvées : ${inconnues.length} demandée(s)`);
}

// ============================================================================
// Images : la plupart des pages d'événement annoncent leur visuel (balise og:image)
// ============================================================================

/**
 * Trouve le visuel d'une page d'événement, du plus fiable au moins fiable :
 *   1. les balises de partage (og:image, twitter:image, image_src) ;
 *   2. le champ "image" des données structurées (JSON-LD) ;
 *   3. sinon la première vraie image du contenu (pas un logo, une icône ou un pictogramme).
 *      Ex. lesulis.fr n'a pas de balise de partage, mais l'affiche est dans la page.
 */
export function imageDeLaPage(html, adresse) {
  const absolue = (x) => { try { return new URL(x.replace(/&amp;/g, "&").trim(), adresse).href; } catch { return null; } };
  // On ne regarde que le NOM du fichier : « /sites/default/files/affiche.jpg » (Drupal, sites des mairies) est une vraie image
  const pasUnLogo = (u) => u && !/logo|favicon|default|placeholder|icon|picto|sprite|blank|pixel|avatar|nimg|no[-_]?image|fb_|share|\.svg$|\.gif$/i.test(u.split("?")[0].split("/").pop() ?? "");

  const meta = /<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)(?::url|:src)?["'][^>]*content=["']([^"']+)["']/i.exec(html)
    ?? /<meta[^>]+content=["']([^"']+)["'][^>]*(?:property|name)=["'](?:og:image|twitter:image)["']/i.exec(html)
    ?? /<link[^>]+rel=["']image_src["'][^>]*href=["']([^"']+)["']/i.exec(html);
  const parMeta = meta && absolue(meta[1]);
  if (pasUnLogo(parMeta)) return parMeta;

  const ld = /"image"\s*:\s*(?:\[\s*)?(?:\{[^}]*?"url"\s*:\s*)?"([^"]+\.(?:jpe?g|png|webp)[^"]*)"/i.exec(html);
  const parLd = ld && absolue(ld[1].replace(/\\\//g, "/"));
  if (pasUnLogo(parLd)) return parLd;

  // Le contenu commence en général après <main>, <article> ou le titre <h1> : on saute l'en-tête du site
  const debut = Math.max(0, ...["<main", "<article", "<h1"].map((b) => html.toLowerCase().indexOf(b)).filter((x) => x >= 0).slice(0, 1));
  const corps = html.slice(debut);
  for (const m of corps.matchAll(/<img\b[^>]*>/gi)) {
    const balise = m[0];
    const src = /\s(?:data-src|data-lazy-src|src)=["']([^"']+)["']/i.exec(balise)?.[1]
      ?? /\ssrcset=["']([^"'\s,]+)/i.exec(balise)?.[1];
    const largeur = Number(/\swidth=["']?(\d+)/i.exec(balise)?.[1] ?? 999);
    const url = src && !src.startsWith("data:") && absolue(src);
    if (pasUnLogo(url) && largeur >= 150 && /\.(jpe?g|png|webp)(\?|$)|\/(uploads?|medias?|images?|photos?|files?)\//i.test(url)) return url;
  }
  return null;
}

/** Complète les sorties sans image en lisant leur page (au plus 150 nouvelles pages par nuit, gardées en mémoire). */
async function chercherImages(sorties, memoire) {
  const pagesSources = new Set(lireJson(F_SOURCES, []).map((x) => x.url));
  // Les sorties sans image, ET celles dont l'image vient d'une page liste (à vérifier sur leur propre page)
  const sansImage = sorties.filter((s) => (!s.image || s.imageDeListe) && s.url && !pagesSources.has(s.url));
  // Version 4 : images des pages listes vérifiées, images génériques (« fest_fb_nimg.png ») refusées :
  // on oublie toute la mémoire pour tout relire une fois
  if (memoire._v !== 4) { for (const u of Object.keys(memoire)) delete memoire[u]; memoire._v = 4; }
  const aLire = [...new Set(sansImage.map((s) => s.url))].filter((u) => !(u in memoire)).slice(0, 400);
  let suivante = 0;
  await Promise.all([1, 2, 3, 4, 5, 6].map(async () => {
    while (suivante < aLire.length) {
      const url = aLire[suivante++];
      try {
        const r = await fetch(url, { signal: AbortSignal.timeout(12000), headers: { "user-agent": "Mozilla/5.0 (compatible; VeilleGif/1.0)" } });
        memoire[url] = r.ok ? imageDeLaPage((await r.text()).slice(0, 300000), url) : null;
      } catch { memoire[url] = null; }
    }
  }));
  // La page propre de la sortie fait foi : son image remplace celle devinée sur la liste
  for (const s of sansImage) if (memoire[s.url]) s.image = memoire[s.url];
  // Image générique d'un site (pas une vraie affiche) : mieux vaut pas d'image que la mauvaise
  // (ex. alentoor.fr met une photo de musée « assets/img/event/default/exposition-medium.jpg » sur toutes ses expos)
  const GENERIQUE = /nimg|no[-_]?image|placeholder|\/(assets|static|img)\/(.*\/)?default\//i;
  for (const s of sorties) if (s.image && GENERIQUE.test(s.image)) s.image = null;
  // Une sortie sans image emprunte celle d'une autre date du même événement (même titre)
  const parTitre = new Map();
  for (const s of sorties) if (s.image && !parTitre.has(normaliser(s.titre))) parTitre.set(normaliser(s.titre), s.image);
  for (const s of sorties) if (!s.image) s.image = parTitre.get(normaliser(s.titre)) ?? null;
  for (const s of sorties) delete s.imageDeListe;   // drapeau interne, inutile pour l'appli
  // On oublie les pages des sorties passées
  const vivantes = new Set(sorties.map((s) => s.url));
  for (const u of Object.keys(memoire)) if (u !== "_v" && !vivantes.has(u)) delete memoire[u];
  console.log(`  Images : ${aLire.length} page(s) lue(s), ${sansImage.filter((s) => s.image).length} visuel(s) trouvé(s)`);
}

// ============================================================================
// Temps forts : ce que cachent les fiches des fêtes et marchés proches
// ============================================================================

const PROCHE_MIN = 20;               // minutes de voiture : au-delà, on ne fouille pas la fiche
const TEMPS_FORTS_PAR_NUIT = 30;     // pages lues au plus par nuit (limite le coût de l'IA)
const A_TIROIRS = /\b(marche de noel|village de noel|noel|fete|festival|feeries?|carnaval|illuminations?|telethon)\b/;

/**
 * Pour les fêtes, marchés de Noël et festivals à moins de 20 min qui commencent dans le mois,
 * on lit la fiche de l'événement et on demande à l'IA ses temps forts (feu d'artifice, concert…).
 * Chaque fiche n'est lue qu'une fois tant qu'elle ne change pas (empreinte gardée en mémoire).
 * Renvoie les nouvelles sorties à ajouter.
 */
async function chercherTempsForts(sorties, memoire, aujourdhui) {
  if (!iaDisponible()) return [];
  const dans30j = plusJours(aujourdhui, 30);
  const candidates = sorties.filter((s) => s.url && s.voitureMin !== null && s.voitureMin <= PROCHE_MIN
    && s.debut <= dans30j && s.fin >= aujourdhui
    && (["fete", "marche"].includes(s.categorie) || A_TIROIRS.test(normaliser(s.titre))));
  const parUrl = new Map(candidates.map((s) => [s.url, s]));
  const resultat = [];
  let lues = 0;
  for (const [url, parent] of parUrl) {
    const deja = memoire[url];
    if (deja && deja.v === VERSION_LECTURE && lues >= TEMPS_FORTS_PAR_NUIT) { resultat.push(...deja.sorties); continue; }
    try {
      const r = await fetch(url, { signal: AbortSignal.timeout(20000), headers: { "user-agent": "Mozilla/5.0 (compatible; VeilleGif/1.0)" } });
      if (!r.ok) { if (deja) resultat.push(...deja.sorties); continue; }
      const texte = htmlEnTexte(await r.text(), url).slice(0, 30000);
      const marque = empreinte(texte);
      if (deja && deja.empreinte === marque && deja.v === VERSION_LECTURE) { resultat.push(...deja.sorties); continue; }
      if (lues >= TEMPS_FORTS_PAR_NUIT) continue;
      lues++;
      const source = { id: parent.source, nom: `Programme de « ${parent.titre} »`, ville: parent.ville };
      const brutes = await extraireTempsForts(texte, parent, aujourdhui);
      const propres = brutes
        .map((b) => nettoyer({ ...b, url, image: parent.image, classeParIa: true }, source, aujourdhui))
        .filter((s) => s && s.debut >= parent.debut && s.debut <= parent.fin && !titresProches(s.titre, parent.titre, s.ville));
      memoire[url] = { empreinte: marque, v: VERSION_LECTURE, sorties: propres };
      resultat.push(...propres);
    } catch (e) {
      if (deja) resultat.push(...deja.sorties);
      console.log(`  Temps forts illisibles pour ${url} : ${String(e.message).slice(0, 80)}`);
    }
  }
  // On oublie les fiches des événements passés
  for (const u of Object.keys(memoire)) if (!parUrl.has(u)) delete memoire[u];
  console.log(`  Temps forts : ${lues} fiche(s) lue(s), ${resultat.length} moment(s) ajouté(s)`);
  return resultat;
}

// ============================================================================
// Signalements : « tu es passé à côté de quelque chose »
// ============================================================================
// L'appli ouvre un ticket (« issue ») GitHub dont le titre commence par [Oubli].
// Le robot les lit ici, demande à l'IA de les comprendre, ajoute le lieu aux sources
// surveillées, puis répond dans le ticket et le ferme.

const DEPOT = process.env.GITHUB_REPOSITORY ?? "svaug12345/Veille-gif";
const JETON = process.env.GITHUB_TOKEN ?? "";

async function github(chemin, options = {}) {
  const r = await fetch(`https://api.github.com/repos/${DEPOT}${chemin}`, {
    ...options,
    headers: { accept: "application/vnd.github+json", ...(JETON ? { authorization: `Bearer ${JETON}` } : {}), ...(options.headers ?? {}) },
  });
  if (!r.ok) throw new Error(`GitHub ${r.status} sur ${chemin}`);
  return r.json();
}

/** Transforme un nom en identifiant simple : "Le Pub d'Orsay" → "le-pub-d-orsay". */
export const enIdentifiant = (nom) => normaliser(nom).replace(/ /g, "-").slice(0, 40) || "lieu";

/**
 * [Source] : Sébastien colle l'adresse d'une page d'agenda. Pas besoin de l'IA : on lit la page pour
 * trouver son nom (balise <title>) et on l'ajoute aux sources lues chaque nuit.
 */
async function ajouterSourcesDemandees(ticket, sources, aujourdhui) {
  const adresses = [...new Set(`${ticket.title}\n${ticket.body ?? ""}`.match(/https?:\/\/[^\s<>"')]+/g) ?? [])];
  const lignes = [];
  for (const url of adresses) {
    if (sources.some((s) => s.url === url)) { lignes.push(`✔ Déjà surveillée : ${url}`); continue; }
    let nom = new URL(url).hostname.replace(/^www\./, "");
    try {
      const r = await fetch(url, { signal: AbortSignal.timeout(15000), headers: { "user-agent": "Mozilla/5.0 (compatible; VeilleGif/1.0)" } });
      const titre = /<title[^>]*>([^<]{3,120})<\/title>/i.exec(await r.text())?.[1];
      // « Espace culture - Ville de Magny-les-Hameaux » → on garde le titre entier, nettoyé
      // Certains sites (protection Cloudflare) renvoient une page « Just a moment… » aux robots : inutile de l'ajouter
      if (r.status === 403 || r.status === 503 || /just a moment|attention required|un instant/i.test(titre ?? "")) {
        lignes.push(`🚫 ${url} bloque les robots (protection anti-robots) : je ne peux pas la lire. Envoie plutôt la page d'agenda de la salle ou de la mairie.`);
        continue;
      }
      if (titre) nom = titre.replace(/&amp;/g, "&").replace(/&#0?39;|&rsquo;/g, "'").replace(/\s+/g, " ").trim();
      if (!r.ok) lignes.push(`⚠️ La page répond ${r.status} : je l'ajoute quand même, à vérifier.`);
    } catch { lignes.push(`⚠️ Page injoignable pour l'instant (${url}) : je l'ajoute quand même.`); }
    let id = enIdentifiant(nom);
    while (sources.some((s) => s.id === id)) id += "-2";
    sources.push({ id, nom, type: "page", url, ajoutePar: "demande", ajouteLe: aujourdhui });
    lignes.push(`➕ Nouvelle source lue chaque nuit : **${nom}** (${url})`);
  }
  if (!adresses.length) lignes.push("⚠️ Je n'ai trouvé aucune adresse web (https://…) dans la demande.");
  return lignes;
}

async function traiterSignalements(sources, manuels, aujourdhui) {
  if (!JETON) return "en attente (pas de jeton GitHub)";
  const proprietaire = DEPOT.split("/")[0].toLowerCase();
  const tickets = (await github("/issues?state=open&per_page=50")).filter((t) =>
    !t.pull_request && /^\[(oubli|source)\]/i.test(t.title)
    // SÉCURITÉ : le dépôt est public, n'importe qui peut y ouvrir un ticket.
    // On n'écoute que les signalements du propriétaire du dépôt.
    && t.user?.login?.toLowerCase() === proprietaire);

  let traites = 0;
  for (const ticket of tickets) {
    if (/^\[source\]/i.test(ticket.title)) {
      try {
        const lignes = await ajouterSourcesDemandees(ticket, sources, aujourdhui);
        await github(`/issues/${ticket.number}/comments`, { method: "POST", body: JSON.stringify({ body: lignes.join("\n\n") }) });
        await github(`/issues/${ticket.number}`, { method: "PATCH", body: JSON.stringify({ state: "closed" }) });
        traites++;
      } catch (e) { console.log(`  Demande de source #${ticket.number} non traitée : ${e.message}`); }
      continue;
    }
    if (!iaDisponible()) continue;   // les [Oubli] ont besoin de l'IA pour être compris
    const texte = `${ticket.title.replace(/^\[oubli\]\s*/i, "")}\n${ticket.body ?? ""}`.trim().slice(0, 2000);
    try {
      const compris = await comprendreSignalement(texte, aujourdhui);
      const lignes = [compris.commentaire ?? "Signalement pris en compte."];

      // 1. Le lieu rejoint la liste des sources surveillées chaque nuit (si on a trouvé son site)
      if (/^https?:\/\//.test(compris.url ?? "") && !sources.some((s) => s.url === compris.url)) {
        let id = enIdentifiant(compris.lieu);
        while (sources.some((s) => s.id === id)) id += "-2";
        // « Janvry (Essonne, 91640) » → « Janvry » : la ville doit être reconnue pour calculer le trajet
        sources.push({ id, nom: compris.lieu, type: "page", url: compris.url, ville: (compris.ville ?? "").replace(/\s*\(.*\)\s*$/, "").trim() || null, ajoutePar: "signalement", ajouteLe: aujourdhui });
        lignes.push(`➕ Nouveau lieu surveillé chaque nuit : **${compris.lieu}** (${compris.url})`);
      } else if (!compris.url) {
        lignes.push("⚠️ Je n'ai pas trouvé de page web à surveiller pour ce lieu : je ne pourrai pas le relire tout seul.");
      }
      // 2. Les sorties datées sont ajoutées telles quelles
      for (const s of compris.sorties ?? []) {
        manuels.sorties.push({ ...s, lieu: s.lieu ?? compris.lieu, ville: s.ville ?? compris.ville, url: s.url ?? compris.url });
        lignes.push(`📅 Sortie ajoutée : **${s.titre}** le ${s.debut}`);
      }
      // 3. Un rendez-vous régulier est mémorisé : il réapparaît chaque semaine
      if (compris.recurrence?.jour) {
        manuels.recurrences.push({ ...compris.recurrence, lieu: compris.lieu, ville: compris.ville, url: compris.url, ajouteLe: aujourdhui });
        lignes.push(`🔁 Rendez-vous régulier mémorisé : **${compris.recurrence.titre ?? compris.lieu}**`);
      }
      await github(`/issues/${ticket.number}/comments`, { method: "POST", body: JSON.stringify({ body: lignes.join("\n\n") }) });
      await github(`/issues/${ticket.number}`, { method: "PATCH", body: JSON.stringify({ state: "closed" }) });
      traites++;
    } catch (e) {
      console.log(`  Signalement #${ticket.number} non traité : ${e.message}`);
    }
  }
  return `${traites} traité(s) sur ${tickets.length}`;
}

/** Fabrique les prochaines dates d'un rendez-vous régulier (5 semaines à venir). */
export function occurrences(recurrence, aujourdhui) {
  const liste = [];
  for (let i = 0; i < 35; i++) {
    const date = plusJours(aujourdhui, i);
    if (jourSemaine(date) === recurrence.jour) liste.push({ ...recurrence, titre: recurrence.titre ?? recurrence.lieu, debut: date, fin: date });
  }
  return liste;
}

// ============================================================================
// Programme principal
// ============================================================================
async function principal() {
  const aujourdhui = aujourdhuiParis();
  const sources = lireJson(F_SOURCES, []);
  const etat = lireJson(F_ETAT, { pages: {}, classes: {} });
  const manuels = lireJson(F_MANUELS, { sorties: [], recurrences: [] });
  mkdirSync(RACINE + "data", { recursive: true });
  console.log(`Veille GIF — ${aujourdhui} — IA ${iaDisponible() ? "disponible" : "ABSENTE (ajouter le secret ANTHROPIC_API_KEY)"}`);

  // ----- 1. Signalements -----
  let bilanSignalements = "aucun";
  try { bilanSignalements = await traiterSignalements(sources, manuels, aujourdhui); }
  catch (e) { bilanSignalements = `erreur : ${e.message}`; }
  console.log(`Signalements : ${bilanSignalements}`);
  ecrireJson(F_SOURCES, sources);

  // ----- 2. Lecture des sources, quatre à la fois (une panne n'arrête pas les autres) -----
  const lus = [];      // une case par source, pour garder leur ordre même si elles finissent en désordre
  const lireSource = async (source, rang) => {
    try {
      let brutes, message = "";
      if (source.type === "openagenda") {
        brutes = await lireOpenAgenda(source, aujourdhui);
      } else if (source.type === "paris") {
        brutes = await lireParis(source, aujourdhui);
      } else {
        const lu = await lirePage(source, etat.pages[source.id] ?? {}, aujourdhui);
        ({ brutes, message } = lu);
        etat.pages[source.id] = lu.memoire;
      }
      const propres = brutes.map((b) => nettoyer(b, source, aujourdhui)).filter(Boolean);
      const attente = source.type === "page" && !iaDisponible() && propres.length === 0;
      lus[rang] = { propres, bilan: { id: source.id, nom: source.nom, etat: attente ? "attente" : "ok", nb: propres.length, message } };
      console.log(`  ✔ ${source.nom} : ${propres.length} sortie(s) ${message ? `(${message})` : ""}`);
    } catch (e) {
      lus[rang] = { propres: [], bilan: { id: source.id, nom: source.nom, etat: "erreur", nb: 0, message: String(e.message).slice(0, 200) } };
      console.log(`  ✘ ${source.nom} : ${e.message}`);
    }
  };
  // Quatre « guichets » prennent chacun la source suivante dès qu'ils ont fini la précédente
  let suivante = 0;
  await Promise.all([1, 2, 3, 4].map(async () => {
    while (suivante < sources.length) { const rang = suivante++; await lireSource(sources[rang], rang); }
  }));
  const toutes = lus.flatMap((l) => l.propres);
  const bilan = lus.map((l) => l.bilan);

  // ----- 3. Sorties signalées à la main + rendez-vous réguliers -----
  const sourceManuelle = { id: "signalement", nom: "Signalé par Sébastien" };
  manuels.sorties = manuels.sorties.filter((s) => String(s.fin ?? s.debut) >= aujourdhui); // on oublie celles qui sont passées
  const signalees = [...manuels.sorties, ...manuels.recurrences.flatMap((r) => occurrences(r, aujourdhui))]
    .map((b) => nettoyer(b, sourceManuelle, aujourdhui)).filter(Boolean);
  toutes.push(...signalees);
  ecrireJson(F_MANUELS, manuels);

  // ----- 4. Classement par l'IA des sorties lues sans elle (famille / à deux, vraie sortie ou non) -----
  // Le résultat est mémorisé par identifiant : chaque sortie n'est classée qu'une seule fois.
  if (iaDisponible()) {
    // Les pages lues par l'IA sont déjà classées ; restent OpenAgenda et les pages lues sans IA (JSON-LD)
    const aClasser = toutes.filter((s) => !s.classeParIa && !etat.classes[s.id]);
    for (let i = 0; i < aClasser.length; i += 50) {
      const lot = aClasser.slice(i, i + 50);
      try {
        const reponses = await classer(lot);
        lot.forEach((s, n) => { if (reponses[n]) etat.classes[s.id] = { p: reponses[n].public, c: reponses[n].categorie, g: reponses[n].garder !== false }; });
      } catch (e) { console.log(`  Un lot non classé : ${e.message}`); }
    }
  }
  let sorties = toutes.filter((s) => {
    const classe = etat.classes[s.id];
    if (!classe) return true;
    if (["famille", "adultes", "tous"].includes(classe.p)) s.public = classe.p;
    if (CATEGORIES.includes(classe.c) && s.categorie !== "brocante") s.categorie = classe.c;
    return classe.g;
  });
  // On ne garde en mémoire que les classements des sorties encore d'actualité
  const vivants = new Set(toutes.map((s) => s.id));
  for (const id of Object.keys(etat.classes)) if (!vivants.has(id)) delete etat.classes[id];

  // ----- 5. Doublons, trajets, tri -----
  sorties = dedoublonner(sorties);
  etat.communes ??= {};
  await retrouverCommunes(sorties, etat.communes);
  sorties = sorties.map((s) => ajouterTrajets(s, etat.communes))
    // Sans aucune idée du lieu, on ne peut pas dire si c'est près : on ne garde pas (sauf Paris)
    .filter((s) => s.zone === "paris" || (s.voitureMin !== null && s.voitureMin <= VOITURE_MAX) || (s.rerMin !== null && s.rerMin <= 60))
    .sort((a, b) => (a.debut + (a.heure ?? "99")).localeCompare(b.debut + (b.heure ?? "99")));

  // ----- 5 bis. Temps forts cachés dans les fiches des fêtes proches (feu d'artifice du marché de Noël…) -----
  etat.tempsForts ??= {};
  const enPlus = await chercherTempsForts(sorties, etat.tempsForts, aujourdhui);
  if (enPlus.length) {
    sorties = dedoublonner([...sorties, ...enPlus.map((s) => ajouterTrajets(s, etat.communes))])
      .sort((a, b) => (a.debut + (a.heure ?? "99")).localeCompare(b.debut + (b.heure ?? "99")));
  }

  etat.images ??= {};
  await chercherImages(sorties, etat.images);

  // ----- 6. Écriture -----
  ecrireJson(F_SORTIES, { maj: new Date().toISOString(), jour: aujourdhui, ia: iaDisponible(), nb: sorties.length, sources: bilan, sorties });
  delete etat.exempleOpenAgenda;
  if (lireParis.exemple) etat.exempleParis = lireParis.exemple;
  ecrireJson(F_ETAT, etat);

  const resume = [
    `### Veille GIF — ${aujourdhui}`,
    `**${sorties.length} sorties** à venir · IA ${iaDisponible() ? "active" : "absente"} · signalements : ${bilanSignalements}`,
    "", "| Source | État | Sorties | Détail |", "|---|---|---|---|",
    ...bilan.map((b) => `| ${b.nom} | ${b.etat === "ok" ? "✔" : b.etat === "attente" ? "⏳" : "✘"} | ${b.nb} | ${b.message ?? ""} |`),
  ].join("\n");
  console.log(`\n${sorties.length} sorties écrites dans data/evenements.json`);
  // GitHub affiche ce résumé sur la page de l'exécution (onglet Actions)
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, resume + "\n");
}

// On ne lance le programme que si ce fichier est exécuté directement
// (les tests, eux, importent seulement ses fonctions).
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  principal().catch((e) => { console.error(e); process.exit(1); });
}
