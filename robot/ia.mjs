// ============================================================================
// ia.mjs — tout ce que le robot demande à l'IA (API Claude d'Anthropic)
// ----------------------------------------------------------------------------
// La clé de l'API n'est JAMAIS écrite dans le dépôt : elle est rangée dans les
// « secrets » GitHub (Settings → Secrets and variables → Actions → ANTHROPIC_API_KEY)
// et GitHub la donne au robot au moment où il tourne.
// Sans clé, le robot fonctionne quand même, mais seulement avec les sources
// déjà structurées (OpenAgenda, pages qui fournissent du JSON-LD).
// ============================================================================

const CLE = process.env.ANTHROPIC_API_KEY ?? "";
// Modèle rapide et économique par défaut : lire des agendas ne demande pas le plus gros modèle.
// Modifiable sans toucher au code avec la variable de dépôt MODELE_IA.
const MODELE = process.env.MODELE_IA || "claude-haiku-5-5";

/** true si une clé est disponible (sinon on saute les étapes IA). */
export const iaDisponible = () => CLE !== "";

/** Les catégories possibles d'une sortie (la même liste est connue de l'appli). */
export const CATEGORIES = ["spectacle", "concert", "cinema", "expo", "fete", "marche", "brocante", "atelier", "conference", "sport", "nature", "autre"];

// Pour qui cherche-t-on ? Le dépôt est public : la description précise de la famille n'est donc pas
// écrite ici. Elle peut être donnée dans la variable de dépôt PROFIL_FAMILLE (Settings → Variables).
const PROFIL = process.env.PROFIL_FAMILLE || "deux parents et leurs enfants, de l'école primaire au collège";

/** Consignes communes : ce qu'on veut garder, et comment remplir chaque champ. */
const CONSIGNES = `Tu aides une famille de Gif-sur-Yvette (${PROFIL}) à ne rien rater des sorties près de chez elle.

CE QU'ON GARDE : tout ce qui est une sortie possible, y compris les petits rendez-vous locaux et associatifs : spectacles, concerts, théâtre, matchs d'improvisation, cinéma en plein air ou ciné-club, expositions, fêtes de village, marchés de Noël, brocantes, lotos, concours de caisses à savon, carnavals, feux d'artifice, ateliers, conférences grand public, balades nature, événements sportifs à regarder ou à faire en famille, soirées jeux, animations d'un bar à jeux ou d'une ludothèque, quiz dans un bar. Les petits événements confidentiels comptent autant que les grands spectacles : ce sont souvent ceux qui plaisent le plus aux enfants.
CE QU'ON NE GARDE PAS : conseils municipaux, réunions publiques, permanences, collectes de sang, démarches administratives, vœux du maire, inscriptions scolaires, travaux, événements réservés à un public fermé (seniors d'une résidence, adhérents uniquement), événements en ligne.

CHAMPS :
- "categorie" : une valeur parmi ${CATEGORIES.join(", ")}. Théâtre, conte, comédie musicale, magie, cirque, danse, humour, impro → "spectacle". Vide-greniers, brocantes, foires à tout, bourses aux jouets ou aux vêtements → "brocante" (et non "marche", réservé aux marchés de Noël, de créateurs ou du terroir). "autre" seulement si rien ne convient.
- "lieu" : le NOM de la salle ou du lieu (« Théâtre de la Chouette », « Espace Jean Racine », « Parc de la mairie »), jamais une adresse. null si aucun nom n'est donné.
- "image" : l'adresse de l'affiche ou de la photo de CETTE sortie si la page en montre une (repères « [image : …] » placés juste avant ou après la sortie), sinon null. Jamais un logo.
- "adresse" : la rue (« 12 rue de Limours »), sinon null.
- "public" : "famille" si c'est bien avec des enfants (jeune public, tout public, fête, impro, atelier enfants…), "adultes" si c'est plutôt une sortie à deux (soirée tardive, sujet adulte, bar, conférence pointue), "tous" si les deux conviennent.
- "ageMin" : âge minimum conseillé s'il est indiqué, sinon null.
- "gratuit" : true, false, ou null si on ne sait pas. "prix" : texte court ("12 €", "de 8 à 20 €") ou null.
- "resume" : une ou deux phrases en français, 200 caractères maximum, qui donnent envie et disent l'essentiel.`;

/**
 * Un appel à l'API Claude : on envoie un texte, on reçoit un texte.
 * `outils` sert uniquement aux signalements (recherche web).
 */
async function demander(question, { maxTokens = 32000, outils = null } = {}) {
  if (!iaDisponible()) throw new Error("Pas de clé ANTHROPIC_API_KEY");
  // Le modèle « réfléchit » avant de répondre, et cette réflexion compte dans max_tokens : avec une limite
  // trop basse, la réponse est coupée au milieu. On prévoit donc large (on ne paie que ce qui est utilisé)
  // et on demande un effort réduit, suffisant pour recopier un agenda.
  const corps = { model: MODELE, max_tokens: maxTokens, output_config: { effort: "low" }, messages: [{ role: "user", content: question }] };
  if (outils) corps.tools = outils;

  // 3 essais : l'API peut répondre « surchargée » (529) ou « trop de demandes » (429) quelques secondes
  for (let essai = 1; ; essai++) {
    const r = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: { "x-api-key": CLE, "anthropic-version": "2023-06-01", "content-type": "application/json" },
      body: JSON.stringify(corps),
    });
    if (r.ok) {
      const json = await r.json();
      if (json.stop_reason === "max_tokens") throw new Error("Réponse de l'IA coupée (trop longue)");
      // La réponse est une liste de blocs ; on ne garde que le texte
      return json.content.filter((b) => b.type === "text").map((b) => b.text).join("");
    }
    const detail = (await r.text()).slice(0, 300);
    if (essai >= 3 || ![429, 500, 502, 503, 529].includes(r.status)) throw new Error(`IA ${r.status} : ${detail}`);
    await new Promise((ok) => setTimeout(ok, 5000 * essai));
  }
}

/**
 * L'IA répond parfois avec une phrase autour du JSON, ou dans un bloc ```json.
 * On récupère la partie qui va du premier [ ou { jusqu'au dernier ] ou }.
 */
export function extraireJson(texte) {
  const sansBloc = texte.replace(/```(?:json)?/gi, "");
  const debut = sansBloc.search(/[\[{]/);
  const fin = Math.max(sansBloc.lastIndexOf("]"), sansBloc.lastIndexOf("}"));
  if (debut < 0 || fin <= debut) throw new Error("Réponse de l'IA sans JSON");
  return JSON.parse(sansBloc.slice(debut, fin + 1));
}

/**
 * Lit le texte d'une page d'agenda et en sort la liste des sorties.
 * `aujourdhui` (AAAA-MM-JJ) sert à deviner l'année quand la page écrit juste « 12 déc. ».
 */
export async function extraireSorties(textePage, source, aujourdhui) {
  const question = `${CONSIGNES}

Voici le texte de la page d'agenda « ${source.nom} » (${source.url}). Nous sommes le ${aujourdhui}.
Liste toutes les sorties à venir (ou en cours) qu'elle annonce.

RÈGLES :
- Dates au format AAAA-MM-JJ. Si l'année manque, prends la prochaine date possible à partir d'aujourd'hui. Pour un événement qui dure sans interruption (exposition, festival, marché de Noël sur un week-end), "debut" et "fin" encadrent la période ; sinon "fin" = "debut".
- Un spectacle joué à plusieurs dates séparées (ex. « 25 novembre et 12 décembre ») n'est PAS une période : fais une entrée par date, avec "fin" = "debut".
- "heure" : "HH:MM" de début si elle est indiquée, sinon null.
- "ville" : la commune où ça se passe. Si la page ne la précise pas, mets "${source.ville ?? ""}".
- "url" : l'adresse de la fiche de l'événement telle qu'elle apparaît entre parenthèses dans le texte, sinon null. N'invente jamais d'adresse.
- N'invente rien : si une information n'est pas dans le texte, mets null.

Réponds UNIQUEMENT par un tableau JSON, sans texte autour :
[{"titre":"","debut":"","fin":"","heure":null,"lieu":null,"adresse":null,"ville":"","categorie":"","public":"","ageMin":null,"gratuit":null,"prix":null,"resume":"","url":null,"image":null}]

TEXTE DE LA PAGE :
${textePage}`;
  const liste = extraireJson(await demander(question));
  return Array.isArray(liste) ? liste : [];
}

/**
 * « Temps forts » : la page d'un événement à tiroirs (marché de Noël, fête de ville, festival)
 * cache souvent des moments à part — un feu d'artifice, un concert, une parade — avec leur propre heure.
 * La page d'agenda n'en parle pas : on lit donc la fiche de l'événement et on en sort ces moments.
 * Renvoie une liste (souvent vide) au même format que extraireSorties.
 */
export async function extraireTempsForts(textePage, parent, aujourdhui) {
  const question = `${CONSIGNES}

Voici la page de l'événement « ${parent.titre} » à ${parent.ville} (du ${parent.debut} au ${parent.fin}). Nous sommes le ${aujourdhui}.
Repère les TEMPS FORTS qui méritent d'être signalés à part, avec leur propre date et heure :
feu d'artifice, spectacle, concert, parade, défilé, illuminations, arrivée du Père Noël, show son et lumière…
Ne liste PAS les simples horaires d'ouverture, les stands, les ateliers permanents ni l'événement lui-même.
S'il n'y a aucun temps fort, réponds [].

RÈGLES :
- Dates AAAA-MM-JJ ; "fin" = "debut". "heure" : "HH:MM" si indiquée, sinon null.
- "titre" : court et clair, avec le nom de l'événement (ex. « Feu d'artifice du marché de Noël »).
- "lieu" : l'endroit précis si indiqué, sinon "${parent.lieu ?? ""}". "ville" : "${parent.ville}".
- N'invente rien. Au plus 6 temps forts.

Réponds UNIQUEMENT par un tableau JSON :
[{"titre":"","debut":"","fin":"","heure":null,"lieu":null,"ville":"","categorie":"","public":"","gratuit":null,"resume":""}]

TEXTE DE LA PAGE :
${textePage}`;
  const liste = extraireJson(await demander(question, { maxTokens: 8000 }));
  return Array.isArray(liste) ? liste : [];
}

/**
 * Classe des sorties déjà structurées (OpenAgenda) : famille / adultes / tous + catégorie.
 * On envoie seulement un numéro, le titre et un bout de description pour limiter le coût.
 * Renvoie un dictionnaire { numéro: { public, categorie } }.
 */
export async function classer(sorties) {
  const lignes = sorties.map((s, i) => `${i} | ${s.titre} | ${s.lieu ?? ""} | ${(s.resume ?? "").slice(0, 160)}`).join("\n");
  const question = `${CONSIGNES}

Classe chaque sortie ci-dessous (format : numéro | titre | lieu | description).
Ajoute "garder": false pour celles qui ne sont PAS une sortie selon les règles ci-dessus.
Réponds UNIQUEMENT par un tableau JSON : [{"n":0,"public":"famille","categorie":"spectacle","garder":true}]

${lignes}`;
  const liste = extraireJson(await demander(question));
  const parNumero = {};
  for (const x of Array.isArray(liste) ? liste : []) parNumero[x.n] = x;
  return parNumero;
}

/**
 * Comprend un signalement écrit par Sébastien (« tel pub fait un quiz le jeudi »).
 * L'IA peut chercher sur le web pour retrouver le site du lieu.
 * Renvoie { lieu, ville, url, sorties: [...], recurrence: {...} | null, commentaire }.
 */
export async function comprendreSignalement(texte, aujourdhui) {
  const question = `${CONSIGNES}

Sébastien signale une sortie ou un lieu que la veille a raté. Nous sommes le ${aujourdhui}.
Son message : « ${texte} »

1. Identifie le lieu (nom, commune). Si tu peux chercher sur le web, retrouve son site officiel et, mieux, la page où il annonce ses événements. Ne donne une adresse que si tu l'as réellement trouvée.
2. Si le message décrit une sortie précise et datée, décris-la dans "sorties".
3. Si c'est un rendez-vous régulier (ex. « tous les jeudis »), remplis "recurrence" : "jour" de 1 (lundi) à 7 (dimanche), "heure" ou null.

Réponds UNIQUEMENT par un objet JSON :
{"lieu":"","ville":"","url":null,"sorties":[{"titre":"","debut":"AAAA-MM-JJ","fin":"AAAA-MM-JJ","heure":null,"categorie":"","public":"","gratuit":null,"prix":null,"resume":""}],"recurrence":null,"commentaire":"une phrase pour dire à Sébastien ce que tu as compris et fait"}
Exemple de "recurrence" : {"titre":"Quiz du jeudi","jour":4,"heure":"20:30","categorie":"autre","public":"adultes","resume":"Quiz par équipes au pub."}`;

  // Premier essai avec l'outil de recherche web d'Anthropic ; s'il n'est pas disponible
  // (modèle ou compte qui ne l'autorise pas), on recommence sans, plutôt que d'échouer.
  let reponse;
  try {
    reponse = await demander(question, { maxTokens: 16000, outils: [{ type: "web_search_20250305", name: "web_search", max_uses: 3 }] });
  } catch (e) {
    console.log(`  (recherche web indisponible : ${e.message.slice(0, 120)})`);
    reponse = await demander(question, { maxTokens: 16000 });
  }
  return extraireJson(reponse);
}
