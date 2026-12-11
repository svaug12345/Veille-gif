package com.svaug.veillegif

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/**
 * Balayer une sortie vers la gauche ou la droite pour la masquer (comme on archive un mail).
 *
 * ItemTouchHelper est l'outil d'Android qui suit le doigt sur une ligne de liste. On lui dit :
 *   - quelles lignes peuvent être balayées (les cartes de sortie, pas les en-têtes de jour ni « À l'affiche ») ;
 *   - quoi faire une fois la ligne partie (la masquer) ;
 *   - quoi dessiner derrière la carte pendant qu'elle glisse (un fond rouge « Masquer »).
 */
object Balayage {

    fun brancher(e: MainActivity, liste: RecyclerView, adaptateur: Adaptateur) {
        val rouge = ContextCompat.getColor(e, R.color.alerte)
        val fond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rouge }
        val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(e, R.color.onAccent)
            textSize = 15 * e.resources.displayMetrics.scaledDensity
            typeface = Typeface.DEFAULT_BOLD
        }
        val rayon = 22 * e.resources.displayMetrics.density
        val marge = 24 * e.resources.displayMetrics.density

        val regle = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            // Pas de glisser-déposer : on ne fait que balayer
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false

            // Seules les cartes de sortie se balaient
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
                if (vh is Adaptateur.VueCarte) super.getSwipeDirs(rv, vh) else 0

            // Il faut balayer franchement (40 % de la largeur), pour éviter les masquages par erreur
            override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 0.4f

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val sortie = adaptateur.sortieA(vh.bindingAdapterPosition)
                if (sortie != null) e.masquerParBalayage(sortie) else adaptateur.notifyItemChanged(vh.bindingAdapterPosition)
            }

            /** Dessine, sous la carte qui glisse, un fond rouge arrondi avec le mot « Masquer » du côté découvert. */
            override fun onChildDraw(c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, etat: Int, actif: Boolean) {
                if (etat == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
                    val v = vh.itemView
                    c.drawRoundRect(RectF(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat()), rayon, rayon, fond)
                    val mot = "Masquer"
                    val y = v.top + v.height / 2f - (texte.descent() + texte.ascent()) / 2
                    val x = if (dX > 0) v.left + marge else v.right - marge - texte.measureText(mot)
                    c.drawText(mot, x, y, texte)
                }
                super.onChildDraw(c, rv, vh, dX, dY, etat, actif)
            }
        }
        ItemTouchHelper(regle).attachToRecyclerView(liste)
    }
}
