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
        "atelier" to h("Atelier", "#4C9F70", "#22573A", "✂️"),
        "conference" to h("Conférence", "#5C6B8A", "#2E3850", "🎤"),
        "sport" to h("Sport", "#1FA3C8", "#0D5870", "🏃"),
        "nature" to h("Nature", "#6A994E", "#35552A", "🌳"),
    )
    private val AUTRE = h("Sortie", "#3F6B70", "#1E3B3F", "✨")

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
