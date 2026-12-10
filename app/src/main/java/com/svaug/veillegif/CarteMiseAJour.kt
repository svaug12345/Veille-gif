package com.svaug.veillegif

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * La carte colorée qui montre l'état de la mise à jour et son bouton.
 *   - dans les réglages (`permanente`), elle est toujours là : version installée, « À jour »… ;
 *   - sur l'accueil, elle n'apparaît que s'il y a une nouvelle version, et se ferme avec la croix.
 */
@SuppressLint("ViewConstructor")   // créée uniquement par le code, jamais depuis un fichier XML
class CarteMiseAJour(private val e: MainActivity, private val permanente: Boolean) : LinearLayout(e) {

    private val titre = Briques.titre(e, "", 20f)
    private val detail = Briques.texte(e, "", 14f, R.color.surDegrade, margeHaut = 2)
    private val barre = LinearProgressIndicator(e).apply {
        max = 100
        trackThickness = Briques.dp(e, 8)
        trackCornerRadius = Briques.dp(e, 4)
        setIndicatorColor(ContextCompat.getColor(e, R.color.accent))
        trackColor = Color.parseColor("#40FFFFFF")
    }
    private val bouton = Briques.bouton(e, "", plein = true) { agir() }
    private val croix = TextView(e).apply {
        text = "✕"
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        contentDescription = "Plus tard"
        setOnClickListener { fermee = true; peindre(MiseAJour.etat) }
    }

    private val ecoute: (MiseAJour.Etat) -> Unit = { peindre(it) }

    init {
        orientation = VERTICAL
        val m = Briques.dp(e, 18)
        setPadding(m, Briques.dp(e, 16), m, m)
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(ContextCompat.getColor(e, R.color.degrade1), ContextCompat.getColor(e, R.color.degrade2)),
        ).apply { cornerRadius = Briques.dp(e, 22).toFloat() }

        val textes = LinearLayout(e).apply { orientation = VERTICAL; addView(titre); addView(detail) }
        addView(LinearLayout(e).apply {
            addView(textes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!permanente) addView(croix, LinearLayout.LayoutParams(Briques.dp(e, 44), Briques.dp(e, 44)).apply { marginEnd = -Briques.dp(e, 10); topMargin = -Briques.dp(e, 8) })
        })
        addView(barre, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Briques.dp(e, 16) })
        addView(bouton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Briques.dp(e, 14) })
        peindre(MiseAJour.etat)
    }

    // On n'écoute les changements que tant que la carte est à l'écran (sinon elle resterait en mémoire)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); MiseAJour.observer(ecoute) }
    override fun onDetachedFromWindow() { MiseAJour.retirer(ecoute); super.onDetachedFromWindow() }

    /** Ce que fait le bouton dépend de l'état : installer s'il y a une version, sinon vérifier. */
    private fun agir() {
        when (val etat = MiseAJour.etat) {
            is MiseAJour.Etat.Disponible -> MiseAJour.installer(e, etat.p)
            is MiseAJour.Etat.Echec -> if (etat.p != null) MiseAJour.installer(e, etat.p) else MiseAJour.verifier()
            else -> MiseAJour.verifier()
        }
    }

    private fun peindre(etat: MiseAJour.Etat) {
        val installee = "Version ${BuildConfig.VERSION_NAME}"
        var avancement: Int? = null      // null = pas de barre ; -1 = barre qui défile sans pourcentage
        var action: String? = null       // null = pas de bouton
        var concerneAccueil = true
        when (etat) {
            is MiseAJour.Etat.Inconnu -> { titre.text = "On sort ?"; detail.text = installee; action = "Chercher une mise à jour"; concerneAccueil = false }
            is MiseAJour.Etat.Recherche -> { titre.text = "On sort ?"; detail.text = "$installee. Recherche d'une mise à jour…"; avancement = -1; concerneAccueil = false }
            is MiseAJour.Etat.AJour -> { titre.text = "L'appli est à jour"; detail.text = installee; action = "Vérifier à nouveau"; concerneAccueil = false }
            is MiseAJour.Etat.Disponible -> {
                titre.text = "La version ${etat.p.version} est là"
                detail.text = "%.1f Mo. Tu gardes tes réglages et tes pouces.".format(java.util.Locale.FRANCE, etat.p.taille / 1_000_000.0)
                action = "Mettre à jour"
            }
            is MiseAJour.Etat.Telechargement -> { titre.text = "Téléchargement"; detail.text = "${etat.pourcent} %"; avancement = etat.pourcent }
            is MiseAJour.Etat.Installation -> { titre.text = "Installation"; detail.text = "L'appli va se fermer. Rouvre-la dans quelques secondes."; avancement = -1 }
            is MiseAJour.Etat.Echec -> { titre.text = "Mise à jour impossible"; detail.text = etat.message; action = "Réessayer"; concerneAccueil = etat.p != null }
        }

        val mode = avancement
        barre.visibility = if (mode == null) View.GONE else View.VISIBLE
        if (mode != null && barre.isIndeterminate != (mode < 0)) {
            // Le composant refuse de changer de mode quand il est visible : on le cache un instant
            barre.visibility = View.INVISIBLE
            barre.isIndeterminate = mode < 0
            barre.visibility = View.VISIBLE
        }
        if (mode != null && mode >= 0) barre.setProgressCompat(mode, true)

        bouton.visibility = if (action == null) View.GONE else View.VISIBLE
        bouton.text = action
        croix.visibility = if (action == null) View.GONE else View.VISIBLE
        visibility = if (permanente || (concerneAccueil && !fermee)) View.VISIBLE else View.GONE
    }

    companion object {
        /** La croix de l'accueil a été touchée : on n'insiste plus jusqu'au prochain lancement. */
        private var fermee = false
    }
}
