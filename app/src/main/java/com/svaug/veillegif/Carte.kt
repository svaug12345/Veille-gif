package com.svaug.veillegif

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.time.LocalDate

/**
 * La carte : les sorties de la liste en cours, posées là où elles ont lieu.
 *
 * Le fond de carte vient d'OpenStreetMap (gratuit, sans clé à demander), affiché par la
 * bibliothèque osmdroid. Plusieurs sorties ont souvent lieu au même endroit (une salle, une place) :
 * on pose donc UN repère par lieu, et un appui dessus liste les sorties qui s'y passent.
 */
object Carte {

    fun ouvrir(e: MainActivity) {
        // On ne peut placer que les sorties dont le robot connaît la position
        val placees = e.sortiesAffichees.filter { it.lat != null && it.lon != null }
        if (placees.isEmpty()) {
            Toast.makeText(e, "Aucune sortie de cette liste n'a de position connue", Toast.LENGTH_LONG).show()
            return
        }

        // osmdroid garde les morceaux de carte déjà vus dans le stockage de l'appli,
        // et se présente aux serveurs d'OpenStreetMap avec le nom de l'appli (c'est leur règle d'usage).
        Configuration.getInstance().load(e, e.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = e.packageName

        val d = e.resources.displayMetrics.density
        val carte = MapView(e).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)          // zoom avec deux doigts
            // Centre : Paris pour la rubrique Paris, sinon Gif
            val centre = if (e.rubriqueParis) GeoPoint(48.8566, 2.3522) else GeoPoint(48.7016, 2.1340)
            controller.setZoom(if (e.rubriqueParis) 12.5 else 11.5)
            controller.setCenter(centre)
        }

        // Une fenêtre plein écran (on lui donne le thème de l'appli plutôt qu'un thème de petite fenêtre)
        val fenetre = Dialog(e, R.style.Theme_VeilleGif)

        // Un repère par lieu : on regroupe les sorties dont la position est la même à ~50 m près
        placees.groupBy { "%.3f,%.3f".format(it.lat, it.lon) }.values.forEach { auMemeEndroit ->
            val premiere = auMemeEndroit.first()
            val repere = Marker(carte)
            repere.position = GeoPoint(premiere.lat ?: 0.0, premiere.lon ?: 0.0)
            repere.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            repere.title = premiere.lieu ?: premiere.ville
            repere.setOnMarkerClickListener { _, _ ->
                if (auMemeEndroit.size == 1) {
                    Dialogues.fiche(e, premiere)
                } else {
                    choisir(e, premiere.lieu ?: premiere.ville, auMemeEndroit)
                }
                true   // « true » = on a géré l'appui, osmdroid n'a rien d'autre à faire
            }
            carte.overlays.add(repere)
        }

        // « Chez nous » : un repère turquoise, posé en dernier pour passer au-dessus des autres
        e.reglages.maison?.let { (lat, lon) ->
            carte.overlays.add(Marker(carte).apply {
                position = GeoPoint(lat, lon)
                icon = ContextCompat.getDrawable(e, R.drawable.ic_home)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = "Chez nous"
                setOnMarkerClickListener { m, _ -> m.showInfoWindow(); true }
            })
            // Hors rubrique Paris, la carte s'ouvre centrée sur la maison
            if (!e.rubriqueParis) carte.controller.setCenter(GeoPoint(lat, lon))
        }

        /** Une petite étiquette arrondie posée par-dessus la carte. */
        fun etiquette(texte: String, plein: Boolean) = TextView(e).apply {
            text = texte
            textSize = if (plein) 15f else 12f
            setTypeface(typeface, if (plein) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(e, if (plein) R.color.onAccent else R.color.text))
            setPadding((16 * d).toInt(), (9 * d).toInt(), (16 * d).toInt(), (9 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 24 * d
                setColor(ContextCompat.getColor(e, if (plein) R.color.accent else R.color.bg))
            }
        }

        val contenu = FrameLayout(e)
        contenu.addView(carte, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // En haut : combien de sorties sont montrées (certaines n'ont pas de position)
        val resume = etiquette("${placees.size} sorties sur la carte · © OpenStreetMap", plein = false)
        contenu.addView(resume, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (48 * d).toInt() })

        // En bas : le bouton pour revenir à la liste
        val fermer = etiquette("Revenir à la liste", plein = true)
        fermer.setOnClickListener { fenetre.dismiss() }
        contenu.addView(fermer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (56 * d).toInt() })

        fenetre.setContentView(contenu)
        fenetre.setOnDismissListener { carte.onDetach() }   // libère la mémoire de la carte
        fenetre.show()
    }

    /** Plusieurs sorties au même endroit : on en fait choisir une. */
    private fun choisir(e: MainActivity, lieu: String, sorties: List<Sortie>) {
        val aujourdhui = LocalDate.now(MainActivity.PARIS)
        val triees = sorties.sortedBy { Dates.plusTardif(it.debut, aujourdhui) }
        val libelles = triees.map { s ->
            val jour = Dates.court(Dates.plusTardif(s.debut, aujourdhui))
            "$jour   ${s.titre}"
        }.toTypedArray()
        MaterialAlertDialogBuilder(e)
            .setTitle(lieu)
            .setItems(libelles) { _, position -> Dialogues.fiche(e, triees[position]) }
            .setNegativeButton("Fermer", null)
            .show()
    }
}
