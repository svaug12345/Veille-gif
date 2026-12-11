// ============================================================================
// texte.mjs — petits outils pour lire une page web sans navigateur
// ----------------------------------------------------------------------------
// Une page HTML contient surtout du « bruit » (menus, scripts, styles). Avant de
// la donner à l'IA, on la réduit à son texte utile : ça coûte beaucoup moins cher
// et l'IA se trompe moins.
// ============================================================================
import { createHash } from "node:crypto";

/** Remplace les codes HTML les plus courants (&amp; &eacute; &#233; …) par le vrai caractère. */
export function decoderEntites(t) {
  const table = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " ", eacute: "é", egrave: "è", ecirc: "ê", agrave: "à", acirc: "â", ccedil: "ç", ocirc: "ô", ucirc: "û", ugrave: "ù", icirc: "î", iuml: "ï", euml: "ë", rsquo: "’", lsquo: "‘", laquo: "«", raquo: "»", hellip: "…", ndash: "–", mdash: "—", euro: "€", deg: "°", oelig: "œ" };
  return t
    .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)))
    .replace(/&([a-z]+);/gi, (m, nom) => table[nom] ?? m);
}

/**
 * Transforme du HTML en texte lisible.
 * Les liens sont gardés sous la forme « texte (adresse) » : c'est ce qui permet à l'IA
 * de retrouver l'adresse de la fiche détaillée de chaque événement.
 */
export function htmlEnTexte(html, adresseDeBase) {
  let t = html
    // 1. On jette ce qui n'est jamais du contenu
    .replace(/<!--[\s\S]*?-->/g, " ")
    .replace(/<(script|style|noscript|svg|head|nav|footer|form|iframe)\b[\s\S]*?<\/\1>/gi, " ")
    // 2. Les liens : <a href="/fiche.htm">Marché de Noël</a>  →  Marché de Noël (https://…/fiche.htm)
    .replace(/<a\b[^>]*?href\s*=\s*["']([^"'#]+)["'][^>]*>([\s\S]*?)<\/a>/gi, (_, href, contenu) => {
      const libelle = contenu.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
      if (!libelle) return " ";
      let url = href;
      try { url = new URL(href, adresseDeBase).href; } catch { /* adresse bizarre : on la laisse telle quelle */ }
      if (/^(mailto|tel|javascript):/i.test(url)) return libelle;
      return `${libelle} (${url}) `;
    })
    // 2 bis. Les images du contenu : <img src="/affiche.jpg">  →  [image : https://…/affiche.jpg]
    //        L'IA peut ainsi rattacher chaque affiche à sa sortie (logos et icônes écartés)
    .replace(/<img\b[^>]*>/gi, (balise) => {
      const src = /\s(?:data-src|data-lazy-src|src)\s*=\s*["']([^"']+)["']/i.exec(balise)?.[1]
        ?? /\ssrcset\s*=\s*["']([^"'\s,]+)/i.exec(balise)?.[1];
      if (!src || src.startsWith("data:")) return " ";
      let url = src;
      try { url = new URL(src.replace(/&amp;/g, "&"), adresseDeBase).href; } catch { return " "; }
      const fichier = url.split("?")[0].split("/").pop() ?? "";
      if (/logo|favicon|icon|picto|sprite|blank|pixel|avatar|\.svg$|\.gif$/i.test(fichier)) return " ";
      return ` [image : ${url}] `;
    })
    // 3. Les fins de blocs deviennent des retours à la ligne
    .replace(/<\/(p|div|li|tr|h[1-6]|article|section|time|span)>/gi, "\n")
    .replace(/<br\s*\/?>/gi, "\n")
    // 4. On enlève toutes les balises qui restent
    .replace(/<[^>]+>/g, " ");

  t = decoderEntites(t);
  // 5. On tasse les espaces et on supprime les lignes vides ou répétées
  const lignes = [];
  for (const brute of t.split("\n")) {
    const ligne = brute.replace(/[ \t ]+/g, " ").trim();
    if (ligne && ligne !== lignes[lignes.length - 1]) lignes.push(ligne);
  }
  return lignes.join("\n");
}

/** Empreinte courte d'un texte : si elle n'a pas changé depuis hier, la page non plus. */
export function empreinte(texte) {
  return createHash("sha256").update(texte).digest("hex").slice(0, 16);
}

/**
 * Cherche dans la page des événements décrits « proprement » pour les moteurs de recherche
 * (format JSON-LD de schema.org). Quand un site en fournit, on peut lire ses événements
 * SANS IA : c'est gratuit et fiable. Renvoie une liste (souvent vide).
 */
export function evenementsJsonLd(html) {
  const trouves = [];
  const blocs = html.matchAll(/<script[^>]+type\s*=\s*["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi);
  for (const [, contenu] of blocs) {
    let donnees;
    try { donnees = JSON.parse(contenu.trim()); } catch { continue; }
    // Le JSON-LD peut être un objet, une liste, ou un objet avec une liste "@graph"
    const pile = Array.isArray(donnees) ? [...donnees] : [donnees];
    while (pile.length) {
      const o = pile.pop();
      if (!o || typeof o !== "object") continue;
      if (Array.isArray(o["@graph"])) pile.push(...o["@graph"]);
      // Les billetteries rangent souvent leurs événements dans une liste : { itemListElement: [{ item: {…} }] }
      if (Array.isArray(o.itemListElement)) pile.push(...o.itemListElement);
      if (o.item && typeof o.item === "object") pile.push(o.item);
      const type = [].concat(o["@type"] ?? []).join(" ");
      if (!/Event/i.test(type) || !o.name || !o.startDate) continue;
      const lieu = Array.isArray(o.location) ? o.location[0] : o.location;
      trouves.push({
        titre: decoderEntites(String(o.name)).trim(),
        debut: String(o.startDate).slice(0, 10),
        fin: String(o.endDate ?? o.startDate).slice(0, 10),
        heure: /T(\d{2}:\d{2})/.exec(String(o.startDate))?.[1] ?? null,
        lieu: lieu?.name ?? null,
        ville: lieu?.address?.addressLocality ?? null,
        resume: o.description ? decoderEntites(String(o.description)).replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim().slice(0, 220) : null,
        url: typeof o.url === "string" ? o.url : null,
        image: typeof o.image === "string" ? o.image : Array.isArray(o.image) ? o.image[0] : o.image?.url ?? null,
      });
    }
  }
  return trouves;
}
