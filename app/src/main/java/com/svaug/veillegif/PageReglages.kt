package com.svaug.veillegif

import android.app.Dialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Les réglages, en plein écran. Du plus utile au plus rare :
 * mise à jour, goûts et IA, fonctions affichées, puis l'état de la veille.
 */
object PageReglages {

    fun ouvrir(e: MainActivity) {
        val r = e.reglages
        val fenetre = Dialog(e, R.style.Theme_VeilleGif_PleinEcran)
        val large = ViewGroup.LayoutParams.MATCH_PARENT
        val ajuste = ViewGroup.LayoutParams.WRAP_CONTENT

        val corps = Briques.colonne(e).apply { setPadding(Briques.dp(e, 16), Briques.dp(e, 12), Briques.dp(e, 16), Briques.dp(e, 32)) }

        /** Ajoute un titre de rubrique puis une carte, et renvoie la carte à remplir. */
        fun rubrique(nom: String): LinearLayout {
            corps.addView(Briques.titre(e, nom, 20f, margeHaut = 26, margeBas = 10))
            return Briques.carte(e).also { corps.addView(it, LinearLayout.LayoutParams(large, ajuste)) }
        }

        // ----- L'appli et sa mise à jour -----
        corps.addView(CarteMiseAJour(e, permanente = true), LinearLayout.LayoutParams(large, ajuste))

        // ----- Nos goûts -----
        val gouts = rubrique("Nos goûts")
        fun phraseAvis() = when (val n = r.nombreAvis()) {
            0 -> "Aucun avis pour l'instant. Ouvre une sortie et dis si elle vous tente : celles qui lui ressemblent remonteront."
            1 -> "1 avis donné. Les sorties qui vous ressemblent remontent dans la liste."
            else -> "$n avis donnés. Les sorties qui vous ressemblent remontent dans la liste."
        }
        val compteur = Briques.texte(e, phraseAvis(), 15f, R.color.text)
        gouts.addView(compteur)
        if (r.nombreAvis() > 0) gouts.addView(Briques.lien(e, "Tout oublier") { lien ->
            // L'effacement est définitif : on demande confirmation
            MaterialAlertDialogBuilder(e)
                .setTitle("Oublier tous les avis ?")
                .setMessage("Les sorties masquées reviendront et la rubrique « Ça nous tente » sera vidée.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Tout oublier") { _, _ ->
                    r.oublierAvis()
                    compteur.text = phraseAvis()
                    lien.visibility = View.GONE
                }
                .show()
        })

        // ----- IA -----
        val ia = rubrique("Les idées de l'IA")
        val profil = Briques.champ(e, r.profil, "Ex. : deux parents et trois enfants de 7 à 14 ans", lignes = 2)
        val cle = Briques.champ(e, r.cleClaude, "sk-ant-…", secret = true)
        val modele = Briques.champ(e, r.modeleClaude, "Modèle")
        ia.addView(Briques.champNomme(e, "Pour qui cherche-t-on ?", profil, margeHaut = 0))
        ia.addView(Briques.champNomme(e, "Clé API Claude", cle))
        ia.addView(Briques.champNomme(e, "Modèle", modele))
        ia.addView(Briques.texte(e, "Ces informations sont enregistrées sur ce téléphone et servent au bouton ✨.", 13f, margeHaut = 12))

        // ----- Administration : les fonctions, groupées par endroit où on les voit -----
        Reglages.FONCTIONS.groupBy { it.groupe }.forEach { (groupe, fonctions) ->
            val carte = rubrique(groupe)
            carte.setPadding(Briques.dp(e, 14), Briques.dp(e, 8), Briques.dp(e, 14), Briques.dp(e, 8))
            fonctions.forEach { f ->
                carte.addView(Briques.interrupteur(e, f.nom, r.actif(f.id), f.detail, f.symbole) { r.activer(f.id, it) })
            }
        }

        // ----- État de la veille -----
        val etat = rubrique("La veille")
        remplirVeille(e, etat)

        // ----- En-tête : retour, titre, guirlande -----
        val entete = LinearLayout(e).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Briques.dp(e, 16), Briques.dp(e, 10), Briques.dp(e, 16), Briques.dp(e, 8))
            addView(ImageButton(e).apply {
                setImageResource(R.drawable.ic_back)
                setBackgroundResource(R.drawable.rond_bg)
                contentDescription = "Retour"
                setOnClickListener { fenetre.dismiss() }
            }, LinearLayout.LayoutParams(Briques.dp(e, 44), Briques.dp(e, 44)).apply { marginEnd = Briques.dp(e, 14) })
            addView(Briques.titre(e, "Réglages", 28f))
        }
        val page = Briques.colonne(e).apply {
            setBackgroundColor(Briques.couleur(e, R.color.bg))
            addView(entete)
            addView(ImageView(e).apply { setImageResource(R.drawable.guirlande); scaleType = ImageView.ScaleType.FIT_XY },
                LinearLayout.LayoutParams(large, Briques.dp(e, 16)))
            addView(NestedScrollView(e).apply { addView(corps) }, LinearLayout.LayoutParams(large, 0, 1f))
            // Empêche le premier champ de prendre le focus (et d'ouvrir le clavier) à l'ouverture
            isFocusableInTouchMode = true
        }
        // Mêmes marges que l'écran principal : rien sous la barre d'état, ni sous le clavier
        ViewCompat.setOnApplyWindowInsetsListener(page) { vue, insets ->
            val bords = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            vue.setPadding(bords.left, bords.top, bords.right, bords.bottom)
            insets
        }

        fenetre.setContentView(page)
        @Suppress("DEPRECATION")
        fenetre.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // Tout est enregistré à la fermeture, quelle que soit la façon de fermer
        fenetre.setOnDismissListener {
            r.cleClaude = cle.text.toString()
            r.modeleClaude = modele.text.toString()
            r.profil = profil.text.toString()
            e.afficher()
        }
        fenetre.show()
        page.requestFocus()

        // On regarde tout de suite s'il y a du neuf, sauf si on le sait déjà
        if (MiseAJour.etat !is MiseAJour.Etat.Disponible) MiseAJour.verifier()
    }

    /** Le résumé de la collecte ; la longue liste des sources ne s'ouvre que si on la demande. */
    private fun remplirVeille(e: MainActivity, carte: LinearLayout) {
        val veille = e.veille
        if (veille?.jour == null) {
            carte.addView(Briques.texte(e, "Pas encore de collecte reçue.", 15f, R.color.text))
        } else {
            val jour = runCatching { Dates.court(java.time.LocalDate.parse(veille.jour)) }.getOrDefault(veille.jour)
            carte.addView(Briques.titre(e, "${veille.sorties.size} sorties connues", 18f))
            carte.addView(Briques.texte(e, "Dernière collecte : $jour", 14f))
            val attente = veille.sources.count { it.etat == "attente" }
            if (attente > 0) carte.addView(Briques.texte(e, "$attente sources sur ${veille.sources.size} attendent la clé IA du robot pour être lues.", 14f, R.color.accent, margeHaut = 8))
        }

        val detail = Briques.colonne(e).apply { visibility = View.GONE }
        veille?.sources?.sortedByDescending { it.nb }?.forEach { s ->
            detail.addView(LinearLayout(e).apply {
                setPadding(0, Briques.dp(e, 5), 0, Briques.dp(e, 5))
                addView(Briques.texte(e, s.nom, 14f, R.color.text), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Briques.dp(e, 12) })
                val (mot, teinte) = when (s.etat) {
                    "ok" -> "${s.nb}" to R.color.famille
                    "attente" -> "en attente" to R.color.muted
                    else -> "en panne" to R.color.alerte
                }
                addView(Briques.texte(e, mot, 14f, teinte))
            })
        }
        if (!veille?.sources.isNullOrEmpty()) carte.addView(Briques.lien(e, "Voir les sources") { lien: TextView ->
            val ouvrir = detail.visibility != View.VISIBLE
            detail.visibility = if (ouvrir) View.VISIBLE else View.GONE
            lien.text = if (ouvrir) "Cacher les sources" else "Voir les sources"
        })
        carte.addView(detail)
        carte.addView(Briques.lien(e, "Actualiser les sorties") { e.actualiser(bavard = true) })
    }
}
