// ============================================================================
// test.mjs — vérifications automatiques du robot (aucun accès à Internet)
// Lancer :   node robot/test.mjs
// ============================================================================
import assert from "node:assert/strict";
import { ajouterTrajets, normaliser, trouverCommune, rerDepuisGif, voitureEstimee } from "./trajets.mjs";
import { htmlEnTexte, evenementsJsonLd, empreinte } from "./texte.mjs";
import { extraireJson } from "./ia.mjs";
import { depuisParis, prochaineSeance, titreEcarte, devinerPublic, nettoyer, dedoublonner, depuisOpenAgenda, devinerCategorie, titresProches, lieuEtAdresse, imageDeLaPage, occurrences, plusJours, jourSemaine, aujourdhuiParis, enIdentifiant } from "./collecte.mjs";
import { prochainWeekEnd, selection, composer, aPortee } from "./mail.mjs";

let n = 0;
const test = (nom, f) => { f(); n++; console.log("  ✔ " + nom); };

// ----- Trajets -----
test("noms de ville comparés sans accents ni tirets", () => {
  assert.equal(normaliser("St-Rémy-lès-Chevreuse"), "saint remy les chevreuse");
  assert.equal(trouverCommune("SAINT REMY LES CHEVREUSE").nom, "Saint-Rémy-lès-Chevreuse");
  assert.equal(trouverCommune("Paris 5e").nom, "Paris");
  assert.equal(trouverCommune("Trifouillis"), null);
});
test("RER : Orsay est à quelques minutes, Les Ulis n'a pas de gare", () => {
  const orsay = ajouterTrajets({ ville: "Orsay" });
  assert.ok(orsay.rerMin >= 7 && orsay.rerMin <= 20, "Orsay rerMin=" + orsay.rerMin);
  assert.equal(orsay.voitureMin, 12);
  assert.equal(ajouterTrajets({ ville: "Les Ulis" }).rerMin, null);
  assert.equal(rerDepuisGif({ lat: 48.6984, lon: 2.1367 }), 0);
});
test("voiture : estimation par la distance pour une commune inconnue", () => {
  const v = voitureEstimee({ lat: 48.804, lon: 2.13 }); // Versailles
  assert.ok(v >= 20 && v <= 35, "Versailles=" + v);
  const inconnue = ajouterTrajets({ ville: "Trifouillis" });
  assert.equal(inconnue.voitureMin, null);
  const precise = ajouterTrajets({ ville: "Trifouillis", lat: 48.72, lon: 2.25 });
  assert.ok(precise.voitureMin > 10 && precise.rerMin !== null);
});
test("Paris : loin en voiture, joignable en RER près d'une gare du B", () => {
  const chatelet = ajouterTrajets({ ville: "Paris", lat: 48.862, lon: 2.347 });
  assert.ok(chatelet.rerMin >= 48 && chatelet.rerMin <= 55);
  assert.ok(chatelet.voitureMin >= 35);
});

// ----- Lecture des pages -----
const PAGE = `<html><head><title>x</title><script>var a=1;</script></head><body>
<nav><a href="/menu">Menu</a></nav>
<div class="evt"><a href="/8-12655/agenda/fiche/marche-de-noel-2026.htm">March&eacute; de No&euml;l 2026</a><span>11 d&eacute;c.</span></div>
<script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"Event","name":"Match d&#39;impro","startDate":"2027-01-09T20:30:00+01:00","location":{"name":"MJC Cyrano","address":{"addressLocality":"Gif-sur-Yvette"}},"url":"https://exemple.fr/impro"}]}</script>
</body></html>`;
test("HTML → texte : liens absolus gardés, scripts et menus retirés", () => {
  const t = htmlEnTexte(PAGE, "https://www.ville-gif.fr/8/agenda.htm");
  assert.match(t, /Marché de Noël 2026 \(https:\/\/www\.ville-gif\.fr\/8-12655\/agenda\/fiche\/marche-de-noel-2026\.htm\)/);
  assert.match(t, /11 déc\./);
  assert.doesNotMatch(t, /var a|Menu/);
  assert.equal(empreinte(t), empreinte(t));
});
test("JSON-LD : événement lu sans IA", () => {
  const [e] = evenementsJsonLd(PAGE);
  assert.equal(e.titre, "Match d'impro");
  assert.equal(e.debut, "2027-01-09");
  assert.equal(e.heure, "20:30");
  assert.equal(e.ville, "Gif-sur-Yvette");
});
test("JSON-LD : liste d'événements d'une billetterie", () => {
  const page = `<script type="application/ld+json">{"@type":"ItemList","itemListElement":[{"@type":"ListItem","position":1,"item":{"@type":"Event","name":"Soirée jeux","startDate":"2026-12-18","endDate":"2026-12-18","location":{"name":"Bar à jeux","address":{"addressLocality":"Orsay"}},"image":"https://img.exemple.fr/a.jpg","url":"https://www.eventbrite.fr/e/1"}}]}</script>`;
  const [e] = evenementsJsonLd(page);
  assert.equal(e.titre, "Soirée jeux");
  assert.equal(e.ville, "Orsay");
  assert.equal(e.image, "https://img.exemple.fr/a.jpg");
});
test("réponse de l'IA : JSON retrouvé même entouré de texte", () => {
  assert.deepEqual(extraireJson('Voici :\n```json\n[{"titre":"a"}]\n```\nBonne soirée'), [{ titre: "a" }]);
  assert.throws(() => extraireJson("désolé"));
});

// ----- Nettoyage -----
const JOUR = "2026-12-10"; // un jeudi
const SRC = { id: "gif", nom: "Ville de Gif", url: "https://www.ville-gif.fr/8/agenda.htm", ville: "Gif-sur-Yvette" };
test("nettoyer : dates, valeurs par défaut, sorties passées écartées", () => {
  const s = nettoyer({ titre: "  Marché   de Noël ", debut: "2026-12-11", fin: "2026-12-13", heure: "9:30", categorie: "marche", public: "famille", url: "javascript:alert(1)" }, SRC, JOUR);
  assert.equal(s.titre, "Marché de Noël");
  assert.equal(s.heure, "09:30");
  assert.equal(s.ville, "Gif-sur-Yvette");
  assert.equal(s.url, SRC.url, "une adresse douteuse est remplacée par celle de la source");
  assert.equal(s.id.length, 12);
  assert.equal(nettoyer({ titre: "Vieux", debut: "2026-12-01" }, SRC, JOUR), null);
  assert.equal(nettoyer({ titre: "Sans date", debut: "bientôt" }, SRC, JOUR), null);
  assert.equal(nettoyer({ titre: "Trop loin", debut: "2027-09-01" }, SRC, JOUR), null);
  assert.equal(nettoyer({ titre: "Expo en cours", debut: "2026-10-16", fin: "2027-01-31" }, SRC, JOUR).categorie, "expo", "catégorie devinée d'après le titre");
});
test("complet : repéré dans le titre ou les conditions, pas dans la description", () => {
  assert.equal(nettoyer({ titre: "BÉNABAR - COMPLET", debut: "2026-12-11" }, SRC, JOUR).complet, true);
  assert.equal(nettoyer({ titre: "Bénabar", debut: "2026-12-11", conditions: "Complet, liste d'attente sur place" }, SRC, JOUR).complet, true);
  assert.equal(nettoyer({ titre: "Bénabar", debut: "2026-12-11", resume: "Le programme complet est en ligne" }, SRC, JOUR).complet, undefined);
});
test("doublons : même titre et même jour fusionnés, fiche la plus complète gardée", () => {
  const a = nettoyer({ titre: "Marché de Noël", debut: "2026-12-11" }, SRC, JOUR);
  const b = nettoyer({ titre: "MARCHE DE NOEL", debut: "2026-12-11", lieu: "Place du marché", resume: "Chalets et vin chaud", image: "https://x.fr/i.jpg" }, { ...SRC, id: "openagenda" }, JOUR);
  const fusion = dedoublonner([a, b]);
  assert.equal(fusion.length, 1);
  assert.equal(fusion[0].lieu, "Place du marché");
});
test("OpenAgenda : conversion d'une ligne", () => {
  const s = depuisOpenAgenda({ title_fr: "Contes de Noël", description_fr: "Pour les <b>enfants</b> dès 4 ans", firstdate_begin: "2026-12-19T14:30:00+00:00", lastdate_end: "2026-12-19T15:30:00+00:00", location_name: "Médiathèque", location_city: "Orsay", location_coordinates: { lat: 48.698, lon: 2.187 }, canonicalurl: "https://openagenda.com/x", conditions_fr: "Entrée libre" });
  assert.equal(s.debut, "2026-12-19");
  assert.equal(s.heure, "15:30", "14:30 UTC = 15:30 à Paris en hiver");
  assert.equal(s.public, "famille");
  assert.equal(s.gratuit, true);
  assert.equal(s.categorie, "spectacle");
});
test("OpenAgenda : prochaine séance d'un événement à plusieurs dates", () => {
  const t = (j, h = "11:00") => ({ begin: `${j}T${h}:00+01:00`, end: `${j}T13:00:00+01:00` });
  // Un atelier certains dimanches : la prochaine date seule, et le nombre de dates suivantes
  const atelier = prochaineSeance(JSON.stringify([t("2024-02-04"), t("2026-12-13"), t("2027-01-17"), t("2027-02-14")]), JOUR);
  assert.deepEqual(atelier, { debut: "2026-12-13", fin: "2026-12-13", heure: "11:00", autresDates: 2 });
  // Trois jours de suite : une seule période
  const fete = prochaineSeance([t("2026-12-11", "18:00"), t("2026-12-12", "10:00"), t("2026-12-13", "10:00")], JOUR);
  assert.deepEqual(fete, { debut: "2026-12-11", fin: "2026-12-13", heure: "18:00", autresDates: 0 });
  assert.equal(prochaineSeance(JSON.stringify([t("2024-02-04")]), JOUR), null, "tout est passé");
  assert.equal(prochaineSeance("pas du json", JOUR), null);
  const ligne = depuisOpenAgenda({ title_fr: "Dimanches au vert", firstdate_begin: "2024-02-04T10:00:00+00:00", lastdate_end: "2027-06-27T12:00:00+00:00", timings: JSON.stringify([t("2024-02-04"), t("2026-12-13")]), location_city: "Meudon" }, JOUR);
  assert.equal(ligne.debut, "2026-12-13");
  assert.equal(nettoyer(ligne, SRC, JOUR).fin, "2026-12-13");
});
test("Paris : seuls les spectacles et les sorties enfants sont gardés", () => {
  const base = { date_start: "2026-12-01T10:00:00+01:00", date_end: "2027-01-10T18:00:00+01:00", address_name: "Cité des sciences", lat_lon: { lat: 48.8956, lon: 2.3879 }, url: "https://www.paris.fr/evenements/x", cover_url: "https://cdn.paris.fr/x.jpg" };
  const atelier = depuisParis({ ...base, title: "Atelier petits chimistes", qfap_tags: ["Atelier", "Enfants"], audience: "Jeune public. À partir de 6 ans.", price_type: "gratuit", occurrences: "2026-12-12T14:00:00+01:00_2026-12-12T15:30:00+01:00;2026-12-19T14:00:00+01:00_2026-12-19T15:30:00+01:00" }, JOUR);
  assert.equal(atelier.public, "famille");
  assert.equal(atelier.debut, "2026-12-12");
  assert.equal(atelier.heure, "14:00");
  assert.equal(atelier.autresDates, 1);
  assert.equal(atelier.ageMin, 6);
  assert.equal(atelier.gratuit, true);
  const propre = nettoyer(atelier, { id: "paris", nom: "Que faire à Paris" }, JOUR);
  assert.equal(propre.zone, "paris");
  assert.equal(propre.image, "https://cdn.paris.fr/x.jpg");
  assert.equal(depuisParis({ ...base, title: "Cirque d'hiver", qfap_tags: ["Cirque"] }, JOUR).public, "tous");
  assert.equal(depuisParis({ ...base, title: "Conférence sur l'urbanisme", qfap_tags: ["Conférence"] }, JOUR), null);
});
test("catégories devinées", () => {
  assert.equal(devinerCategorie(normaliser("Concours de caisses à savon")), "fete");
  assert.equal(devinerCategorie(normaliser("Marché de Noël")), "marche");
  assert.equal(devinerCategorie(normaliser("Match d'improvisation")), "spectacle");
});
test("rendez-vous régulier : 5 jeudis sur 5 semaines", () => {
  const o = occurrences({ titre: "Quiz", jour: 4, heure: "20:30" }, JOUR);
  assert.equal(o.length, 5);
  assert.equal(o[0].debut, "2026-12-10");
  assert.ok(o.every((x) => jourSemaine(x.debut) === 4));
});
test("dates", () => {
  assert.equal(plusJours("2026-12-31", 1), "2027-01-01");
  assert.equal(jourSemaine("2026-12-13"), 7);
  assert.equal(aujourdhuiParis(new Date("2026-12-10T23:30:00Z")), "2026-12-11", "23h30 UTC = déjà demain à Paris");
  assert.equal(enIdentifiant("Le Pub d'Orsay"), "le-pub-d-orsay");
});

test("filtres : marchés de la semaine écartés, marchés de Noël gardés", () => {
  assert.equal(titreEcarte("Marché de Gif-Sur-Yvette - Parc"), true);
  assert.equal(titreEcarte("Marché d'Orsay - Centre-ville"), true);
  assert.equal(titreEcarte("Marché de Noël de Marcoussis"), false);
  assert.equal(titreEcarte("Marche de Noel"), false);
  assert.equal(titreEcarte("Marché des créateurs"), false);
  assert.equal(titreEcarte("Rando célibataires — De Massy à Palaiseau"), true);
  assert.equal(titreEcarte("Match d'improvisation"), false);
  assert.equal(nettoyer({ titre: "Marché des Ulis", debut: "2026-12-12" }, SRC, JOUR), null);
  assert.equal(devinerPublic(normaliser("Atelier Veggie Burger Parent-Enfant (6-12 ans)")), "famille");
  assert.equal(nettoyer({ titre: "Bourse aux jouets", debut: "2026-12-12" }, SRC, JOUR).categorie, "brocante");
  assert.equal(devinerCategorie(normaliser("Vide-greniers du printemps")), "brocante");
  assert.deepEqual(lieuEtAdresse("Rue de Limours", null), { lieu: null, adresse: "Rue de Limours" });
  assert.deepEqual(lieuEtAdresse("Théâtre de la Chouette", "2 rue de Limours"), { lieu: "Théâtre de la Chouette", adresse: "2 rue de Limours" });
  assert.ok(titresProches("Alea Moretti : l'aventure immersive", "Alea Moretti : l'aventure immersive à Verrières-le-Buisson"));
  assert.ok(!titresProches("Concert de Noël", "Marché de Noël"));
  assert.ok(!titresProches("Atelier codage 8-11 ans", "Atelier codage 11-15 ans"));
  assert.ok(titresProches("Marché de Noël de Marcoussis", "Marché de noël", "Marcoussis"));
  assert.equal(dedoublonner([{ titre: "Alea Moretti : l'aventure immersive", debut: "2026-12-11", ville: "Verrières-le-Buisson" },
    { titre: "Alea Moretti : l'aventure immersive à Verrières-le-Buisson", debut: "2026-12-11", ville: "Verrières-le-Buisson", image: "x.jpg" }]).length, 1);
  assert.equal(imageDeLaPage('<meta property="og:image" content="https://magny-les-hameaux.fr/sites/default/files/image/2026-11/179.jpg">', "https://magny-les-hameaux.fr/agenda/x"), "https://magny-les-hameaux.fr/sites/default/files/image/2026-11/179.jpg");
  assert.equal(imageDeLaPage('<header><img src="/logo.png"></header><main><h1>Fluo</h1><img src="/medias/affiche-fluo.jpg" alt=""></main>', "https://www.lesulis.fr/a/b.htm"), "https://www.lesulis.fr/medias/affiche-fluo.jpg");
  assert.equal(imageDeLaPage('<meta property="og:image" content="/img/affiche.jpg">', "https://ville.fr/agenda/x"), "https://ville.fr/img/affiche.jpg");
});

// ----- Mail du jeudi -----
test("week-end : vendredi soir → dimanche, limites de trajet", () => {
  assert.deepEqual(prochainWeekEnd("2026-12-10"), { vendredi: "2026-12-11", samedi: "2026-12-12", dimanche: "2026-12-13" });
  assert.equal(prochainWeekEnd("2026-12-13").samedi, "2026-12-12", "le dimanche, c'est encore le week-end en cours");
  const base = { fin: null, heure: null, voitureMin: 12, rerMin: null, public: "famille" };
  const mk = (x) => ({ ...base, ...x, fin: x.fin ?? x.debut });
  const sorties = [
    mk({ titre: "Samedi famille", debut: "2026-12-12" }),
    mk({ titre: "Soirée à deux", debut: "2026-12-11", heure: "20:30", public: "adultes" }),
    mk({ titre: "Concert tout public", debut: "2026-12-13", public: "tous" }),
    mk({ titre: "Vendredi matin", debut: "2026-12-11", heure: "10:00" }),
    mk({ titre: "Trop loin", debut: "2026-12-12", voitureMin: 50 }),
    mk({ titre: "Loin mais RER", debut: "2026-12-12", voitureMin: 50, rerMin: 18 }),
    mk({ titre: "Lundi", debut: "2026-12-14" }),
    mk({ titre: "Expo longue", debut: "2026-10-16", fin: "2027-01-31" }),
  ];
  const s = selection(sorties, "2026-12-10");
  assert.deepEqual(s.famille.map((x) => x.titre), ["Samedi famille", "Loin mais RER"]);
  assert.deepEqual(s.aDeux.map((x) => x.titre), ["Soirée à deux"]);
  assert.deepEqual(s.pourTous.map((x) => x.titre), ["Concert tout public"]);
  assert.deepEqual(s.enCours.map((x) => x.titre), ["Expo longue"]);
  assert.equal(aPortee({ voitureMin: null, rerMin: null }), false);
  const mail = composer({ sorties, jour: "2026-12-10" }, "2026-12-10");
  assert.match(mail.sujet, /4 idées/);
  assert.match(mail.html, /Samedi famille/);
});

console.log(`\n${n} vérifications réussies.`);
