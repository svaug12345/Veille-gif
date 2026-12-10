package com.svaug.veillegif

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Les petites briques d'interface partagées par toutes les fenêtres : textes, champs, boutons,
 * interrupteurs, cartes, et la « feuille » qui monte du bas de l'écran.
 * Changer une brique ici change toutes les fenêtres d'un coup : c'est ce qui garde l'appli cohérente.
 */
object Briques {

    private const val LARGE = ViewGroup.LayoutParams.MATCH_PARENT
    private const val AJUSTE = ViewGroup.LayoutParams.WRAP_CONTENT

    /** Convertit des « dp » (unité indépendante de l'écran) en pixels. */
    fun dp(e: MainActivity, valeur: Int) = (valeur * e.resources.displayMetrics.density).toInt()

    fun couleur(e: MainActivity, c: Int) = ContextCompat.getColor(e, c)

    fun texte(e: MainActivity, contenu: CharSequence, taille: Float = 14f, couleur: Int = R.color.muted, margeHaut: Int = 0) =
        TextView(e).apply {
            text = contenu
            textSize = taille
            setTextColor(Briques.couleur(e, couleur))
            setLineSpacing(dp(e, 2).toFloat(), 1f)
            setPadding(0, dp(e, margeHaut), 0, 0)
        }

    /** Un titre, dans la police de l'appli. */
    fun titre(e: MainActivity, contenu: String, taille: Float, margeHaut: Int = 0, margeBas: Int = 0) = TextView(e).apply {
        text = contenu
        textSize = taille
        typeface = ResourcesCompat.getFont(e, R.font.bricolage_extrabold)
        setTextColor(couleur(e, R.color.text))
        setPadding(0, dp(e, margeHaut), 0, dp(e, margeBas))
    }

    private fun arrondi(e: MainActivity, rayon: Int, fond: Int, contour: Int? = null) = GradientDrawable().apply {
        cornerRadius = dp(e, rayon).toFloat()
        setColor(fond)
        if (contour != null) setStroke(dp(e, 1).coerceAtLeast(1), contour)
    }

    /** Ajoute à un fond l'onde qui répond au doigt. */
    private fun avecOnde(e: MainActivity, fond: GradientDrawable, rayon: Int) =
        RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), fond, arrondi(e, rayon, Color.WHITE))

    /** Un gros bouton arrondi. `plein` : rempli en teal (action principale) ; sinon simplement entouré. */
    fun bouton(e: MainActivity, libelle: String, plein: Boolean, action: () -> Unit) = TextView(e).apply {
        text = libelle
        textSize = 15f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(couleur(e, if (plein) R.color.onAccent else R.color.text))
        minHeight = dp(e, 50)
        setPadding(dp(e, 12), dp(e, 8), dp(e, 12), dp(e, 8))
        val fond = if (plein) arrondi(e, 25, couleur(e, R.color.accent)) else arrondi(e, 25, Color.TRANSPARENT, couleur(e, R.color.muted))
        background = avecOnde(e, fond, 25)
        setOnClickListener { action() }
    }

    /** Un bouton rond avec une icône (pouces, partage). `actif` : rempli en teal. */
    fun rond(e: MainActivity, icone: Int, description: String, actif: Boolean, action: () -> Unit) = ImageButton(e).apply {
        setImageResource(icone)
        contentDescription = description
        setColorFilter(couleur(e, if (actif) R.color.onAccent else R.color.text))
        val fond = if (actif) arrondi(e, 25, couleur(e, R.color.accent)) else arrondi(e, 25, Color.TRANSPARENT, couleur(e, R.color.muted))
        background = avecOnde(e, fond, 25)
        setPadding(dp(e, 13), dp(e, 13), dp(e, 13), dp(e, 13))
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(e, 50), dp(e, 50)).apply { marginStart = dp(e, 6) }
        setOnClickListener { action() }
    }

    /** Une grande ligne de choix (symbole dans une pastille + phrase), dans une carte. */
    fun ligneChoix(e: MainActivity, symbole: String, libelle: String, action: () -> Unit) = LinearLayout(e).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(e, 58)
        setPadding(dp(e, 12), dp(e, 6), dp(e, 12), dp(e, 6))
        background = avecOnde(e, arrondi(e, 14, couleur(e, R.color.bg)), 14)
        addView(TextView(e).apply { text = symbole; textSize = 18f; gravity = Gravity.CENTER; background = arrondi(e, 12, couleur(e, R.color.track)) },
            LinearLayout.LayoutParams(dp(e, 40), dp(e, 40)).apply { marginEnd = dp(e, 14) })
        addView(texte(e, libelle, 16f, R.color.text), LinearLayout.LayoutParams(0, AJUSTE, 1f))
        layoutParams = LinearLayout.LayoutParams(LARGE, AJUSTE).apply { bottomMargin = dp(e, 8) }
        setOnClickListener { action() }
    }

    /** Une ligne de texte teal sur laquelle on peut appuyer. */
    fun lien(e: MainActivity, libelle: String, action: (TextView) -> Unit) = TextView(e).apply {
        text = libelle
        textSize = 15f
        setTextColor(couleur(e, R.color.accent))
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(e, 48)
        setOnClickListener { action(this) }
    }

    /** Deux vues côte à côte, de même largeur. */
    fun rangee(e: MainActivity, gauche: View, droite: View) = LinearLayout(e).apply {
        val moitie = { LinearLayout.LayoutParams(0, LARGE, 1f) }
        addView(gauche, moitie().apply { marginEnd = dp(e, 5) })
        addView(droite, moitie().apply { marginStart = dp(e, 5) })
        setPadding(0, dp(e, 10), 0, 0)
    }

    /** Une carte : un bloc arrondi, un peu plus clair que le fond de l'écran. */
    fun carte(e: MainActivity) = LinearLayout(e).apply {
        orientation = LinearLayout.VERTICAL
        background = arrondi(e, 22, couleur(e, R.color.surface))
        setPadding(dp(e, 18), dp(e, 14), dp(e, 18), dp(e, 14))
    }

    // ----- Champs de texte -----

    fun champ(e: MainActivity, valeur: String, indice: String, lignes: Int = 1, secret: Boolean = false) =
        EditText(e).apply {
            setText(valeur)
            hint = indice
            textSize = 15f
            setTextColor(couleur(e, R.color.text))
            setHintTextColor(couleur(e, R.color.muted))
            minHeight = dp(e, 50)
            setPadding(dp(e, 14), dp(e, 12), dp(e, 14), dp(e, 12))
            val repos = arrondi(e, 14, couleur(e, R.color.bg), couleur(e, R.color.track))
            val actif = arrondi(e, 14, couleur(e, R.color.bg), couleur(e, R.color.accent))
            background = repos
            if (lignes > 1) {
                minLines = lignes
                gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            // Une clé est masquée par des points, sauf pendant qu'on la modifie
            if (secret) transformationMethod = PasswordTransformationMethod.getInstance()
            setOnFocusChangeListener { _, aLeFocus ->
                background = if (aLeFocus) actif else repos
                if (secret) transformationMethod = if (aLeFocus) null else PasswordTransformationMethod.getInstance()
            }
        }

    /** Un champ précédé de son nom. */
    fun champNomme(e: MainActivity, nom: String, zone: EditText, margeHaut: Int = 14) = LinearLayout(e).apply {
        orientation = LinearLayout.VERTICAL
        addView(texte(e, nom, 13f, R.color.muted, margeHaut).apply { setPadding(0, dp(e, margeHaut), 0, dp(e, 6)) })
        addView(zone, LinearLayout.LayoutParams(LARGE, AJUSTE))
    }

    /** Un champ avec un bouton micro posé dans son coin droit (dictée). */
    fun champAvecMicro(e: MainActivity, zone: EditText, invite: String) = FrameLayout(e).apply {
        zone.setPadding(dp(e, 14), dp(e, 12), dp(e, 54), dp(e, 12))
        val micro = ImageButton(e).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(couleur(e, R.color.accent))
            background = null
            contentDescription = "Dicter"
            setOnClickListener {
                e.dictee.ecouter(invite) { dit ->
                    // Ce qui est dicté s'ajoute à ce qui est déjà écrit
                    val avant = zone.text.toString().trim()
                    zone.setText(if (avant.isEmpty()) dit else "$avant $dit")
                    zone.setSelection(zone.text.length)
                }
            }
        }
        setPadding(0, dp(e, 14), 0, 0)
        addView(zone, FrameLayout.LayoutParams(LARGE, AJUSTE))
        addView(micro, FrameLayout.LayoutParams(dp(e, 50), dp(e, 50), Gravity.END or Gravity.TOP))
    }

    // ----- Interrupteurs -----

    /**
     * Une ligne avec un interrupteur : symbole dans une pastille (facultatif), nom, explication (facultative).
     * Toute la ligne est cliquable, pas seulement l'interrupteur.
     */
    fun interrupteur(
        e: MainActivity, nom: String, coche: Boolean,
        detail: String? = null, symbole: String? = null, auChangement: (Boolean) -> Unit,
    ): View {
        val bascule = MaterialSwitch(e).apply {
            isChecked = coche
            contentDescription = nom
            setOnCheckedChangeListener { _, valeur -> auChangement(valeur) }
        }
        return LinearLayout(e).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(e, 56)
            setPadding(0, dp(e, 5), 0, dp(e, 5))
            if (symbole != null) addView(TextView(e).apply {
                text = symbole
                textSize = 19f
                gravity = Gravity.CENTER
                background = arrondi(e, 13, couleur(e, R.color.track))
            }, LinearLayout.LayoutParams(dp(e, 42), dp(e, 42)).apply { marginEnd = dp(e, 14) })
            addView(LinearLayout(e).apply {
                orientation = LinearLayout.VERTICAL
                addView(texte(e, nom, 16f, R.color.text))
                if (detail != null) addView(texte(e, detail, 13f, R.color.muted))
            }, LinearLayout.LayoutParams(0, AJUSTE, 1f).apply { marginEnd = dp(e, 12) })
            addView(bascule)
            setOnClickListener { bascule.toggle() }
        }
    }

    // ----- La feuille qui monte du bas de l'écran -----

    /** Ouvre une feuille en grand tout de suite (sinon Android la laisse à mi-hauteur). */
    fun ouvrirEnGrand(feuille: BottomSheetDialog) {
        feuille.behavior.skipCollapsed = true
        feuille.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        feuille.show()
    }

    /**
     * Une feuille complète : un titre, un contenu qui défile, et un bouton toujours visible en bas.
     * `action` renvoie true si la feuille peut se fermer.
     */
    fun feuille(e: MainActivity, titre: String, contenu: View, libelle: String, action: () -> Boolean): BottomSheetDialog {
        val feuille = BottomSheetDialog(e)
        val marge = dp(e, 20)
        val page = LinearLayout(e).apply {
            orientation = LinearLayout.VERTICAL
            // La poignée, qui montre qu'on peut faire glisser la feuille vers le bas
            addView(View(e).apply { background = arrondi(e, 2, couleur(e, R.color.track)) },
                LinearLayout.LayoutParams(dp(e, 40), dp(e, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(e, 12) })
            addView(Briques.titre(e, titre, 26f).apply { setPadding(marge, dp(e, 14), marge, dp(e, 6)) })
            addView(NestedScrollView(e).apply {
                contenu.setPadding(marge, 0, marge, dp(e, 8))
                addView(contenu)
            }, LinearLayout.LayoutParams(LARGE, AJUSTE, 1f))
            addView(bouton(e, libelle, plein = true) { if (action()) feuille.dismiss() },
                LinearLayout.LayoutParams(LARGE, AJUSTE).apply { setMargins(marge, dp(e, 10), marge, dp(e, 18)) })
        }
        feuille.setContentView(page)
        ouvrirEnGrand(feuille)
        return feuille
    }

    fun colonne(e: MainActivity) = LinearLayout(e).apply { orientation = LinearLayout.VERTICAL }
}
