// ============================================================================
// mail.mjs — le récapitulatif du jeudi soir : « Ce week-end autour de Gif »
// ----------------------------------------------------------------------------
// Lit data/evenements.json (écrit par collecte.mjs), garde les sorties du week-end
// qui sont à portée (temps de voiture OU de RER sous la limite), puis envoie un mail
// avec le service Resend.
//
// Réglages (onglet Settings → Secrets and variables → Actions du dépôt) :
//   secret   RESEND_API_KEY     la clé Resend (obligatoire pour envoyer)
//   variable MAIL_DEST          destinataire(s), séparés par des virgules
//   variable MAIL_EXPEDITEUR    ex. « On sort ? <veille@baiji.fr> » (domaine vérifié chez Resend)
//   variable MAIL_VOITURE_MAX   minutes de voiture maximum (30 par défaut)
//   variable MAIL_RER_MAX       minutes de RER maximum (20 par défaut)
//
// Pour voir le mail sans l'envoyer :   node robot/mail.mjs --apercu mail.html
// ============================================================================
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { aujourdhuiParis, plusJours, jourSemaine } from "./collecte.mjs";

const RACINE = fileURLToPath(new URL("..", import.meta.url));
const VOITURE_MAX = Number(process.env.MAIL_VOITURE_MAX || 30);
const RER_MAX = Number(process.env.MAIL_RER_MAX || 20);
const DUREE_LONGUE = 21; // une expo de plus de 3 semaines n'est pas « l'événement du week-end »

/** Les trois jours du prochain week-end (vendredi soir, samedi, dimanche) à partir d'une date. */
export function prochainWeekEnd(aujourdhui) {
  const j = jourSemaine(aujourdhui);               // 1 = lundi … 7 = dimanche
  const vendredi = plusJours(aujourdhui, j <= 5 ? 5 - j : j === 6 ? -1 : -2);
  return { vendredi, samedi: plusJours(vendredi, 1), dimanche: plusJours(vendredi, 2) };
}

/** true si la sortie est à portée : assez près en voiture OU assez près en RER. */
export const aPortee = (s, voitureMax = VOITURE_MAX, rerMax = RER_MAX) =>
  (s.voitureMin !== null && s.voitureMin <= voitureMax) || (s.rerMin !== null && s.rerMin <= rerMax);

/** Nombre de jours entre deux dates AAAA-MM-JJ. */
const ecartJours = (a, b) => Math.round((new Date(b + "T12:00:00Z") - new Date(a + "T12:00:00Z")) / 86400000);

/**
 * Choisit et range les sorties du week-end.
 * Renvoie { famille, pourTous, aDeux, enCours } : quatre listes déjà triées.
 */
export function selection(sorties, aujourdhui) {
  const { vendredi, dimanche } = prochainWeekEnd(aujourdhui);
  // Une sortie concerne le week-end si sa période [debut, fin] croise [vendredi, dimanche]
  const duWeekEnd = sorties.filter((s) => s.zone !== "paris" && s.debut <= dimanche && s.fin >= vendredi && aPortee(s))
    // Le vendredi, on ne garde que ce qui est en soirée (ou sans heure connue)
    .filter((s) => !(s.debut === vendredi && s.fin === vendredi && s.heure && s.heure < "17:00"));
  const longues = (s) => ecartJours(s.debut, s.fin) > DUREE_LONGUE;
  const ponctuelles = duWeekEnd.filter((s) => !longues(s));
  return {
    famille: ponctuelles.filter((s) => s.public === "famille"),
    pourTous: ponctuelles.filter((s) => s.public !== "famille" && s.public !== "adultes"),
    aDeux: ponctuelles.filter((s) => s.public === "adultes"),
    enCours: duWeekEnd.filter(longues),
  };
}

// ----- Mise en forme -----
const echapper = (t) => String(t ?? "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const NOM_JOUR = ["", "Lun.", "Mar.", "Mer.", "Jeu.", "Ven.", "Sam.", "Dim."];
const jourCourt = (date) => `${NOM_JOUR[jourSemaine(date)]} ${Number(date.slice(8))}`;

function quand(s) {
  const jours = s.debut === s.fin ? jourCourt(s.debut) : `${jourCourt(s.debut)} → ${jourCourt(s.fin)}`;
  return s.heure ? `${jours} · ${s.heure.replace(":", " h ")}` : jours;
}

function trajet(s) {
  const morceaux = [];
  if (s.voitureMin !== null) morceaux.push(`🚗 ≈ ${s.voitureMin} min`);
  if (s.rerMin !== null) morceaux.push(`🚆 ≈ ${s.rerMin} min`);
  return morceaux.join(" · ");
}

function carte(s) {
  const details = [quand(s), [s.lieu, s.ville].filter(Boolean).join(", "), trajet(s), s.gratuit ? "Gratuit" : s.prix].filter(Boolean).map(echapper).join(" &nbsp;·&nbsp; ");
  return `<tr><td style="padding:12px 0;border-bottom:1px solid #e3ecec">
    <a href="${echapper(s.url ?? "#")}" style="font-size:16px;font-weight:bold;color:#0f7c7b;text-decoration:none">${echapper(s.titre)}</a>
    <div style="font-size:13px;color:#4a6062;margin-top:3px">${details}</div>
    ${s.resume ? `<div style="font-size:14px;color:#1c2b2d;margin-top:5px">${echapper(s.resume)}</div>` : ""}
  </td></tr>`;
}

function rubrique(titre, liste) {
  if (!liste.length) return "";
  return `<h2 style="font-size:18px;color:#1c2b2d;margin:26px 0 4px">${titre} <span style="color:#7a9092;font-weight:normal">(${liste.length})</span></h2>
  <table width="100%" cellpadding="0" cellspacing="0">${liste.map(carte).join("")}</table>`;
}

/** Fabrique le mail complet : { sujet, html, total }. */
export function composer(donnees, aujourdhui) {
  const { famille, pourTous, aDeux, enCours } = selection(donnees.sorties, aujourdhui);
  const { samedi, dimanche } = prochainWeekEnd(aujourdhui);
  const total = famille.length + pourTous.length + aDeux.length;
  const sujet = `Ce week-end autour de Gif : ${total} idée${total > 1 ? "s" : ""} de sortie`;
  const html = `<!doctype html><html lang="fr"><body style="margin:0;background:#f2f7f7;font-family:Arial,Helvetica,sans-serif">
<div style="max-width:620px;margin:0 auto;padding:22px 18px;background:#ffffff">
  <div style="font-size:13px;color:#0f7c7b;font-weight:bold;letter-spacing:.5px">ON SORT ?</div>
  <h1 style="font-size:24px;color:#1c2b2d;margin:4px 0 6px">Ce week-end autour de Gif</h1>
  <div style="font-size:14px;color:#4a6062">Samedi ${Number(samedi.slice(8))} et dimanche ${Number(dimanche.slice(8))} · à moins de ${VOITURE_MAX} min de voiture ou ${RER_MAX} min de RER</div>
  ${total === 0 ? `<p style="font-size:15px;color:#1c2b2d;margin-top:22px">Rien de particulier repéré pour ce week-end dans ce périmètre.</p>` : ""}
  ${rubrique("En famille", famille)}
  ${rubrique("Pour tous", pourTous)}
  ${rubrique("À deux", aDeux)}
  ${rubrique("Toujours en cours", enCours.slice(0, 8))}
  <p style="font-size:12px;color:#7a9092;margin-top:28px">Veille mise à jour le ${echapper(donnees.jour ?? "")}. Les temps de trajet sont des estimations.
  Une sortie manque ? Signale-la depuis l'appli (bouton « J'ai vu passer quelque chose »).</p>
</div></body></html>`;
  return { sujet, html, total };
}

// ----- Envoi -----
async function principal() {
  const donnees = JSON.parse(readFileSync(RACINE + "data/evenements.json", "utf8"));
  const { sujet, html, total } = composer(donnees, aujourdhuiParis());

  const apercu = process.argv.indexOf("--apercu");
  if (apercu > 0) { writeFileSync(process.argv[apercu + 1], html); console.log(`Aperçu écrit (${total} sorties) : ${sujet}`); return; }

  const cle = process.env.RESEND_API_KEY ?? "";
  if (!cle) { console.log(`Pas de secret RESEND_API_KEY : mail non envoyé. Il aurait eu pour objet « ${sujet} ».`); return; }

  const destinataires = (process.env.MAIL_DEST || "").split(",").map((a) => a.trim()).filter(Boolean);
  if (!destinataires.length) { console.log("Pas de destinataire (MAIL_DEST) : mail non envoyé."); return; }

  const r = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: { authorization: `Bearer ${cle}`, "content-type": "application/json" },
    body: JSON.stringify({
      from: process.env.MAIL_EXPEDITEUR || "On sort ? <veille@baiji.fr>",
      to: destinataires,
      subject: sujet,
      html,
    }),
  });
  if (!r.ok) throw new Error(`Resend ${r.status} : ${(await r.text()).slice(0, 300)}`);
  console.log(`Mail envoyé : ${sujet}`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  principal().catch((e) => { console.error(e); process.exit(1); });
}
