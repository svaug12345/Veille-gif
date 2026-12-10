package com.svaug.veillegif

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.TextView
import coil.dispose
import coil.load

/**
 * L'habillage d'une catégorie : son nom, ses deux couleurs (un dégradé) et son symbole.
 * Il sert de deux façons :
 *   - à colorer le nom de la catégorie sur chaque carte ;
 *   - à dessiner un « visuel maison » quand la sortie n'a pas d'image (ou le temps qu'elle arrive).
 */
data class Habillage(val nom: String, val clair: Int, val fonce: Int, val symbole: String)

object Visuels {

    private fun h(nom: String, clair: String, fonce: String, symbole: String) =
        Habillage(nom, Color.parseColor(clair), Color.parseColor(fonce), symbole)

    private val PAR_CATEGORIE = mapOf(
        "concert" to h("Concert", "#7B5CF0", "#3B2A8C", "🎵"),
        "spectacle" to h("Spectacle", "#E4572E", "#8C2A12", "🎭"),
        "cinema" to h("Cinéma", "#3A6EA5", "#1D3A5C", "🎬"),
        "expo" to h("Expo", "#C2478C", "#6E1F4C", "🖼️"),
        "fete" to h("Fête", "#F2B84B", "#B8791A", "🎉"),
        "marche" to h("Marché", "#C9722B", "#7A3E10", "🧺"),
        "brocante" to h("Brocante", "#A07A55", "#5A3F25", "🏺"),
        "atelier" to h("Atelier", "#4C9F70", "#22573A", "✂️"),
        "conference" to h("Conférence", "#5C6B8A", "#2E3850", "🎤"),
        "sport" to h("Sport", "#1FA3C8", "#0D5870", "🏃"),
        "nature" to h("Nature", "#6A994E", "#35552A", "🌳"),
    )
    private val AUTRE = h("Sortie", "#1D6B6E", "#0B4F55", "✨")   // teal SV

    /** Les catégories dans l'ordre où le filtre les propose : identifiant → nom affiché. */
    val CATEGORIES: List<Pair<String, String>> =
        PAR_CATEGORIE.map { it.key to it.value.nom } + ("autre" to "Autres sorties")

    fun de(categorie: String): Habillage = PAR_CATEGORIE[categorie] ?: AUTRE

    /**
     * Remplit le visuel d'une sortie.
     * `fond` reçoit le dégradé et le symbole de la catégorie ; `photo`, posée par-dessus, reçoit
     * l'image de la sortie. Si l'image manque ou ne se charge pas, la photo reste transparente
     * et on voit simplement le visuel maison : il n'y a jamais de case vide.
     */
    fun remplir(s: Sortie, fond: TextView, photo: ImageView) {
        val habillage = de(s.categorie)
        fond.text = habillage.symbole
        fond.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(habillage.clair, habillage.fonce))

        // Coil annule tout seul le chargement précédent quand la carte est réutilisée pour une autre sortie
        photo.dispose()
        photo.setImageDrawable(null)
        if (!s.image.isNullOrBlank()) {
            photo.load(s.image) { crossfade(true) }
        }
    }

    /** Le voile sombre posé en bas d'une grande image, pour que le texte blanc reste lisible. */
    fun voile(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, Color.parseColor("#330B0826"), Color.parseColor("#F00B0826")))
}

/**
 * La ligne d'infos pratiques d'une sortie : « En famille   🚗 20 min   🚆 32 min   Gratuit ».
 * C'est un seul texte, dont certains morceaux sont colorés (un « Spannable ») : il passe
 * tout seul à la ligne quand il est trop long, ce qu'une rangée de petites étiquettes ne ferait pas.
 */
fun infosPratiques(ctx: android.content.Context, s: Sortie): CharSequence {
    val texte = android.text.SpannableStringBuilder()

    /** Ajoute un morceau, éventuellement en couleur et en gras. */
    fun ajouter(morceau: String, couleur: Int? = null) {
        if (texte.isNotEmpty()) texte.append("    ")
        val debut = texte.length
        texte.append(morceau)
        if (couleur != null) {
            val drapeau = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            texte.setSpan(android.text.style.ForegroundColorSpan(androidx.core.content.ContextCompat.getColor(ctx, couleur)), debut, texte.length, drapeau)
            texte.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), debut, texte.length, drapeau)
        }
    }

    if (s.complet) ajouter("Complet", R.color.alerte)
    when (s.publicVise) {
        "famille" -> ajouter("En famille", R.color.famille)
        "adultes" -> ajouter("À deux", R.color.aDeux)
    }
    s.voitureMin?.let { ajouter("🚗 $it min") }
    s.rerMin?.let { ajouter("🚆 $it min") }
    if (s.gratuit == true) ajouter("Gratuit", R.color.accent) else s.prix?.let { ajouter(it) }
    s.ageMin?.let { ajouter("dès $it ans") }
    s.autresDates?.let { ajouter(if (it > 20) "régulier" else if (it > 1) "+ $it dates" else "+ 1 date") }
    return texte
}

/** « 20 h 30 », « jusqu'au 13 déc. », « du 11 au 13 déc. » — ou une chaîne vide. */
fun momentCourt(s: Sortie, aujourdhui: java.time.LocalDate): String = when {
    s.estLongue -> "jusqu'au ${Dates.court(s.fin)}"
    s.fin != s.debut && s.debut <= aujourdhui -> "jusqu'au ${Dates.court(s.fin)}"
    s.fin != s.debut -> "du ${s.debut.dayOfMonth} au ${Dates.court(s.fin)}"
    s.heure != null -> Dates.heure(s.heure)
    else -> ""
}
