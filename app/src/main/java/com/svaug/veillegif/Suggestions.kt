package com.svaug.veillegif

/**
 * Suggestions de filtres tirées de ce que la famille a masqué (pouce baissé ou balayage).
 *
 * L'idée : regarder les sorties masquées encore présentes dans les données du robot,
 * les comparer à celles qu'on a aimées, et repérer ce qui revient souvent :
 *  - une catégorie entière qu'on masque sans jamais l'aimer (« Brocante ») ;
 *  - des sorties trop loin (on masque surtout celles au-delà de X minutes) ;
 *  - un mot qui revient dans les titres masqués (« loto », « conférence »…).
 * Chaque suggestion sait s'appliquer elle-même (`appliquer`).
 */
object Suggestions {

    /** Une suggestion : une phrase à afficher, une explication courte, et l'action à faire si on l'accepte. */
    class Suggestion(val symbole: String, val phrase: String, val pourquoi: String, val appliquer: () -> Unit)

    /** Il faut au moins ce nombre de sorties masquées qui se ressemblent pour proposer quelque chose. */
    private const val MINIMUM = 3

    /** Petits mots sans intérêt pour repérer un thème (articles, prépositions, mots de l'agenda). */
    private val MOTS_VIDES = setOf(
        "avec", "pour", "dans", "les", "des", "une", "sur", "aux", "par", "chez", "entre", "sans",
        "atelier", "ateliers", "spectacle", "concert", "visite", "sortie", "soiree", "journee", "fete",
        "decembre", "janvier", "fevrier", "edition", "noel", "enfants", "famille", "public",
    )

    fun calculer(e: MainActivity): List<Suggestion> {
        val r = e.reglages
        val toutes = e.veille?.sorties ?: return emptyList()
        val masquees = toutes.filter { r.avis(it) == -1 }
        val aimees = toutes.filter { r.avis(it) == 1 }
        if (masquees.size < MINIMUM) return emptyList()
        val resultat = mutableListOf<Suggestion>()

        // --- 1. Catégories masquées au moins 3 fois et jamais aimées
        val categoriesAimees = aimees.map { it.categorie }.toSet()
        masquees.groupingBy { it.categorie }.eachCount()
            .filter { (cat, n) -> n >= MINIMUM && cat !in categoriesAimees && cat !in r.categoriesMasquees && cat != "autre" }
            .entries.sortedByDescending { it.value }
            .forEach { (cat, n) ->
                val h = Visuels.de(cat)
                resultat += Suggestion(h.symbole, "Cacher toute la catégorie « ${h.nom} »",
                    "$n sorties de ce genre masquées, aucune aimée") {
                    r.categoriesMasquees = r.categoriesMasquees + cat
                }
            }

        // --- 2. Le trajet : si la plupart des sorties masquées sont plus loin que tout ce qu'on aime
        val trajetsMasques = masquees.mapNotNull { it.voitureMin }
        val plusLoinAime = aimees.mapNotNull { it.voitureMin }.maxOrNull()
        if (trajetsMasques.size >= MINIMUM) {
            // Proposition : le trajet de la sortie aimée la plus lointaine, arrondi aux 5 minutes au-dessus,
            // ou, sans sortie aimée, la médiane des trajets masqués
            val trie = trajetsMasques.sorted()
            val cible = ((plusLoinAime ?: trie[trie.size / 2]) + 4) / 5 * 5
            val auDela = trajetsMasques.count { it > cible }
            if (cible in 10 until r.voitureMax && auDela * 2 >= trajetsMasques.size) {
                resultat += Suggestion("🚗", "Limiter le trajet en voiture à $cible min (au lieu de ${r.voitureMax})",
                    "$auDela des ${trajetsMasques.size} sorties masquées sont plus loin" +
                        (plusLoinAime?.let { ", et vos sorties aimées sont toutes à $it min ou moins" } ?: "")) {
                    r.voitureMax = cible
                }
            }
        }

        // --- 3. Les mots qui reviennent dans les titres masqués et jamais dans les titres aimés
        fun motsDe(s: Sortie) = Mots.aPlat(s.titre).split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in MOTS_VIDES && it.any { c -> c.isLetter() } }.toSet()
        val motsAimes = aimees.flatMap { motsDe(it) }.toSet()
        val dejaExclus = r.motsExclus.map { Mots.aPlat(it) }.toSet()
        masquees.flatMap { motsDe(it) }.groupingBy { it }.eachCount()
            .filter { (mot, n) -> n >= MINIMUM && mot !in motsAimes && mot !in dejaExclus }
            .entries.sortedByDescending { it.value }.take(5)
            .forEach { (mot, n) ->
                resultat += Suggestion("🚫", "Éviter les sorties avec le mot « $mot »",
                    "il revient dans $n titres masqués") {
                    r.motsExclus = r.motsExclus + mot
                }
            }

        // --- 4. Les sorties payantes : si on ne masque presque que du payant et qu'on n'aime que du gratuit
        val payantesMasquees = masquees.count { it.gratuit == false }
        if (!r.gratuitSeul && payantesMasquees >= MINIMUM && payantesMasquees * 4 >= masquees.size * 3
            && aimees.isNotEmpty() && aimees.all { it.gratuit == true }) {
            resultat += Suggestion("🎟️", "N'afficher que les sorties gratuites",
                "$payantesMasquees des ${masquees.size} sorties masquées sont payantes, vos sorties aimées sont gratuites") {
                r.gratuitSeul = true
            }
        }
        return resultat
    }
}
