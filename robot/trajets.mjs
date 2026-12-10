// ============================================================================
// trajets.mjs — temps de trajet ESTIMÉS depuis Gif-sur-Yvette
// ----------------------------------------------------------------------------
// Il n'y a pas de calcul d'itinéraire ici (pas de Google Maps) : ce serait payant
// et inutilement précis. On travaille avec deux petites tables faciles à corriger :
//   - communes.json  : le temps de voiture « habituel » vers chaque commune ;
//   - gares-rer.json : le temps de RER B depuis la gare de Gif vers chaque gare.
// Quand une commune est inconnue, on estime le temps de voiture avec la distance.
// ============================================================================
import { readFileSync } from "node:fs";

const ici = new URL(".", import.meta.url);
const { communes } = JSON.parse(readFileSync(new URL("communes.json", ici), "utf8"));
const { gares } = JSON.parse(readFileSync(new URL("gares-rer.json", ici), "utf8"));

/** Le point de départ de tous les trajets : le centre de Gif. */
export const GIF = { lat: 48.7016, lon: 2.134 };

/** Au-delà de cette distance à pied d'une gare, on considère que le RER n'est pas pratique. */
const MARCHE_MAX_KM = 1.2;

/**
 * Met un nom de ville « à plat » pour pouvoir comparer :
 * "Saint-Rémy-lès-Chevreuse", "St Rémy les Chevreuse" et "SAINT REMY LES CHEVREUSE"
 * donnent tous "saint remy les chevreuse".
 */
export function normaliser(texte) {
  return String(texte ?? "")
    .normalize("NFD").replace(/[̀-ͯ]/g, "") // enlève les accents
    .toLowerCase()
    .replace(/\bst\b/g, "saint").replace(/\bste\b/g, "sainte")
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

/** Distance à vol d'oiseau entre deux points, en km (formule de haversine). */
export function distanceKm(a, b) {
  const rad = (d) => (d * Math.PI) / 180;
  const dLat = rad(b.lat - a.lat);
  const dLon = rad(b.lon - a.lon);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLon / 2) ** 2;
  return 2 * 6371 * Math.asin(Math.sqrt(h));
}

/** Retrouve une commune de communes.json à partir de son nom (ou null). */
export function trouverCommune(nom) {
  const n = normaliser(nom);
  if (!n) return null;
  // Les arrondissements ("Paris 5e", "Paris 14") sont rangés sous Paris
  if (/^paris\b/.test(n)) return communes.find((c) => c.nom === "Paris");
  return communes.find((c) => normaliser(c.nom) === n) ?? null;
}

/**
 * Estime le temps de voiture à partir de la distance à vol d'oiseau.
 * - la route est ~35 % plus longue que la ligne droite ;
 * - on roule lentement tout près (ville), plus vite quand on va loin (N118, A10) ;
 * - 3 minutes forfaitaires pour sortir de chez soi et se garer.
 */
export function voitureEstimee(point) {
  const route = distanceKm(GIF, point) * 1.35;
  const vitesse = route < 8 ? 30 : route < 20 ? 38 : 42; // km/h (bouchons de banlieue compris)
  return Math.round(3 + (route / vitesse) * 60);
}

/**
 * Temps de RER depuis la gare de Gif vers le point : temps de train jusqu'à la gare
 * la plus pratique + temps de marche (5 km/h, trajet à pied ~25 % plus long que la ligne droite).
 * Renvoie null s'il n'y a pas de gare du RER B à moins de 1,2 km.
 */
export function rerDepuisGif(point) {
  let meilleur = null;
  for (const g of gares) {
    const marcheKm = distanceKm(g, point) * 1.25;
    if (marcheKm > MARCHE_MAX_KM) continue;
    const total = Math.round(g.minutes + (marcheKm / 5) * 60);
    if (meilleur === null || total < meilleur) meilleur = total;
  }
  return meilleur;
}

/**
 * Complète une sortie avec lat, lon, voitureMin et rerMin.
 * Deux cas :
 *   1. la sortie a des coordonnées précises (OpenAgenda) → on calcule à partir du point exact ;
 *   2. on ne connaît que la ville → on prend le centre de la commune (table, ou base officielle des communes).
 * Si on ne sait rien du lieu, les temps restent à null (l'appli affiche « trajet inconnu »).
 */
export function ajouterTrajets(sortie, autres = {}) {
  // `autres` : les communes absentes de communes.json, retrouvées par le robot (geo.api.gouv.fr)
  const commune = trouverCommune(sortie.ville) ?? autres[normaliser(sortie.ville)] ?? null;
  const precis = Number.isFinite(sortie.lat) && Number.isFinite(sortie.lon);
  const point = precis ? { lat: sortie.lat, lon: sortie.lon } : commune;

  if (!point) return { ...sortie, lat: null, lon: null, voitureMin: null, rerMin: null };

  // Temps de voiture : la valeur de la table si on la connaît, sinon l'estimation par la distance.
  // Avec un point précis loin du centre de la commune (> 3 km), l'estimation est plus juste.
  let voitureMin = commune?.voitureMin ?? voitureEstimee(point);
  // … sans jamais descendre trop en dessous du temps connu pour la commune (Paris reste loin !)
  if (precis && commune && distanceKm(commune, point) > 3) voitureMin = Math.max(voitureEstimee(point), Math.round(commune.voitureMin * 0.8));

  return {
    ...sortie,
    lat: Math.round(point.lat * 1e5) / 1e5,
    lon: Math.round(point.lon * 1e5) / 1e5,
    voitureMin,
    rerMin: rerDepuisGif(point),
  };
}
