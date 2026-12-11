package com.svaug.veillegif

import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.graphics.drawable.GradientDrawable
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import java.time.LocalDate

/**
 * Les feuilles qui montent du bas de l'écran : filtre, question à l'IA, signalement d'un oubli,
 * fiche d'une sortie. Elles sont assemblées avec les pièces de Briques.kt.
 * (Les réglages ont leur propre page : PageReglages.kt.)
 */
object Dialogues {

    /** Affiche un long texte dans une feuille (réponse de l'IA). */
    private fun afficherTexte(e: MainActivity, titre: String, contenu: String) {
        val zone = Briques.texte(e, contenu, 16f, R.color.text).apply { setTextIsSelectable(true) }
        Briques.feuille(e, titre, Briques.colonne(e).apply { addView(zone) }, "Fermer") { true }
    }

    // =====================================================================================
    // Le filtre : trajet, prix et places, genres
    // =====================================================================================

    /** Un curseur de 5 en 5 minutes, sans bulle (la valeur est écrite au-dessus). */
    private fun curseur(e: MainActivity, depuis: Float, valeur: Int, nom: String) = Slider(e).apply {
        valueFrom = depuis
        valueTo = 60f
        stepSize = 5f
        value = valeur.toFloat().coerceIn(depuis, 60f)
        isTickVisible = false
        labelBehavior = LabelFormatter.LABEL_GONE
        contentDescription = nom
    }

    /** Une ligne « 🚗 En voiture ……… 30 min max » ; on renvoie aussi le texte de droite, à mettre à jour. */
    private fun ligneValeur(e: MainActivity, nom: String): Pair<View, TextView> {
        val valeur = Briques.titre(e, "", 18f).apply { setTextColor(Briques.couleur(e, R.color.accent)) }
        val ligne = LinearLayout(e).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Briques.dp(e, 10), 0, 0)
            addView(Briques.texte(e, nom, 16f, R.color.text), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valeur)
        }
        return ligne to valeur
    }

    fun filtre(e: MainActivity) {
        val r = e.reglages
        val boite = Briques.colonne(e)

        // --- Temps de trajet
        val (ligneVoiture, valeurVoiture) = ligneValeur(e, "🚗  En voiture")
        val (ligneRer, valeurRer) = ligneValeur(e, "🚆  En RER, marche comprise")
        val voiture = curseur(e, 5f, r.voitureMax, "Temps de voiture maximum")
        val rer = curseur(e, 0f, r.rerMax, "Temps de RER maximum")      // 0 = on ne compte pas le RER
        fun ecrire() {
            valeurVoiture.text = "${voiture.value.toInt()} min"
            valeurRer.text = if (rer.value == 0f) "non" else "${rer.value.toInt()} min"
        }
        voiture.addOnChangeListener { _, _, _ -> ecrire() }
        rer.addOnChangeListener { _, _, _ -> ecrire() }
        ecrire()

        var avecInconnu = r.avecTrajetInconnu
        var gratuitSeul = r.gratuitSeul
        var masquerComplets = r.masquerComplets
        boite.addView(Briques.texte(e, "Depuis Gif. Il suffit qu'une sortie soit assez près en voiture ou en RER. Temps estimés ; Paris n'est pas concerné."))
        boite.addView(ligneVoiture)
        boite.addView(voiture)
        boite.addView(ligneRer)
        boite.addView(rer)
        boite.addView(Briques.interrupteur(e, "Garder aussi celles sans trajet connu", avecInconnu) { avecInconnu = it })

        // --- Prix et places
        boite.addView(Briques.titre(e, "Prix et places", 19f, margeHaut = 18))
        boite.addView(Briques.interrupteur(e, "Seulement ce qui est gratuit", gratuitSeul) { gratuitSeul = it })
        boite.addView(Briques.interrupteur(e, "Cacher ce qui est annoncé complet", masquerComplets) { masquerComplets = it })

        // --- Genres : des pastilles colorées ; on éteint ce qu'on ne veut plus voir
        boite.addView(Briques.titre(e, "Genres de sortie", 19f, margeHaut = 18))
        boite.addView(Briques.texte(e, "Touche un genre pour l'éteindre ou le rallumer.").apply { setPadding(0, 0, 0, Briques.dp(e, 6)) })
        val masquees = r.categoriesMasquees.toMutableSet()
        val genres = ChipGroup(e).apply { chipSpacingHorizontal = Briques.dp(e, 8); chipSpacingVertical = 0 }
        Visuels.CATEGORIES.forEach { (identifiant, nom) -> genres.addView(pastille(e, identifiant, nom, masquees)) }
        boite.addView(genres)

        // --- Mots à éviter : « brocante », « loto »… (aussi proposés après un pouce baissé)
        boite.addView(Briques.titre(e, "Mots à éviter", 19f, margeHaut = 18))
        boite.addView(Briques.texte(e, "Toute sortie qui contient l'un de ces mots est cachée. Touche un mot pour le retirer.").apply { setPadding(0, 0, 0, Briques.dp(e, 6)) })
        val mots = r.motsExclus.toMutableSet()
        val groupeMots = ChipGroup(e)
        fun ajouterPastille(mot: String) = groupeMots.addView(Chip(e).apply {
            text = "$mot  ✕"
            textSize = 14f
            chipBackgroundColor = ColorStateList.valueOf(Briques.couleur(e, R.color.track))
            setTextColor(Briques.couleur(e, R.color.text))
            setOnClickListener { mots.remove(mot); groupeMots.removeView(this) }
        })
        mots.sorted().forEach { ajouterPastille(it) }
        boite.addView(groupeMots)
        val nouveauMot = Briques.champ(e, "", "Ajouter un mot (ex. : brocante)")
        nouveauMot.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        nouveauMot.setOnEditorActionListener { _, _, _ ->
            val mot = nouveauMot.text.toString().trim().lowercase()
            if (mot.length >= 3 && mots.add(mot)) ajouterPastille(mot)
            nouveauMot.setText("")
            true
        }
        boite.addView(nouveauMot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Briques.dp(e, 6) })

        Briques.feuille(e, "Filtrer", boite, "Voir les sorties") {
            // Un mot tapé sans valider compte quand même
            nouveauMot.text.toString().trim().lowercase().takeIf { it.length >= 3 }?.let { mots.add(it) }
            r.motsExclus = mots.toSet()
            r.voitureMax = voiture.value.toInt()
            r.rerMax = rer.value.toInt()
            r.avecTrajetInconnu = avecInconnu
            r.gratuitSeul = gratuitSeul
            r.masquerComplets = masquerComplets
            r.categoriesMasquees = masquees.toSet()
            e.afficher()
            true
        }
    }

    /** La pastille d'un genre : pleine et colorée quand il est montré, vide quand il est caché. */
    private fun pastille(e: MainActivity, identifiant: String, nom: String, masquees: MutableSet<String>) = Chip(e).apply {
        val habillage = Visuels.de(identifiant)
        // Une « ColorStateList » donne une couleur par état : ici allumé, puis éteint
        fun selonEtat(allume: Int, eteint: Int) =
            ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(allume, eteint))
        text = "${habillage.symbole}  $nom"
        textSize = 14f
        isCheckable = true
        isCheckedIconVisible = false
        isChecked = identifiant !in masquees
        chipCornerRadius = Briques.dp(e, 20).toFloat()
        chipMinHeight = Briques.dp(e, 38).toFloat()
        chipStrokeWidth = Briques.dp(e, 1).toFloat()
        chipBackgroundColor = selonEtat(habillage.fonce, Color.TRANSPARENT)
        chipStrokeColor = selonEtat(habillage.clair, Briques.couleur(e, R.color.track))
        setTextColor(selonEtat(Color.WHITE, Briques.couleur(e, R.color.muted)))
        setOnCheckedChangeListener { _, allume -> if (allume) masquees.remove(identifiant) else masquees.add(identifiant) }
    }

    // =====================================================================================
    // ✨ Demander une idée à l'IA
    // =====================================================================================

    fun demanderIa(e: MainActivity) {
        if (e.reglages.cleClaude.isBlank()) {
            MaterialAlertDialogBuilder(e)
                .setTitle("Il manque la clé de l'IA")
                .setMessage("Pour poser des questions à l'IA, colle ta clé API Claude dans les réglages. Elle reste sur ce téléphone.")
                .setNegativeButton("Plus tard", null)
                .setPositiveButton("Ouvrir les réglages") { _, _ -> PageReglages.ouvrir(e) }
                .show()
            return
        }
        val zone = Briques.champ(e, "", "Ex. : qu'est-ce qu'on fait samedi après-midi avec les enfants ?", lignes = 3)
        val boite = Briques.colonne(e).apply {
            addView(Briques.texte(e, "L'IA cherche dans les sorties de la veille, dans ton périmètre de trajet.", 15f))
            addView(Briques.champAvecMicro(e, zone, "Quelle sortie cherches-tu ?"))
        }
        Briques.feuille(e, "Une idée de sortie ?", boite, "Demander à l'IA") {
            val question = zone.text.toString().trim()
            if (question.isNotEmpty()) envoyerQuestion(e, question)
            question.isNotEmpty()      // sans question, la feuille reste ouverte
        }
    }

    private fun envoyerQuestion(e: MainActivity, question: String) {
        val aujourdhui = LocalDate.now(MainActivity.PARIS)
        // On ne donne à l'IA que les 30 prochains jours et 150 lignes au plus : assez pour bien
        // répondre, et une question coûte ainsi une fraction de centime.
        val lignes = e.sortiesAPortee()
            .filter { it.debut <= aujourdhui.plusDays(30) }
            .sortedBy { Dates.plusTardif(it.debut, aujourdhui) }
            .take(150)
            .joinToString("\n") { s ->
                listOfNotNull(
                    if (s.debut == s.fin) "${s.debut}" else "du ${s.debut} au ${s.fin}",
                    s.heure,
                    s.titre,
                    listOfNotNull(s.lieu, s.ville).joinToString(", "),
                    when (s.publicVise) { "famille" -> "en famille"; "adultes" -> "plutôt adultes"; else -> "tout public" },
                    s.voitureMin?.let { "voiture $it min" },
                    s.rerMin?.let { "RER $it min" },
                    if (s.gratuit == true) "gratuit" else s.prix,
                    s.resume?.take(110),
                ).joinToString(" | ")
            }
        val profil = e.reglages.profil.ifBlank { "une famille avec des enfants, qui habite Gif-sur-Yvette" }
        val demande = """Tu conseilles des sorties à $profil. Nous sommes le $aujourdhui (${Dates.titreJour(aujourdhui, aujourdhui.minusDays(9))}).
Réponds à la question en t'appuyant UNIQUEMENT sur la liste ci-dessous : n'invente aucune sortie, aucune date, aucun prix.
Propose 3 à 5 sorties au plus, la meilleure en premier. Pour chacune : le titre, le jour et l'heure, le lieu, le temps de trajet, et une phrase qui dit pourquoi elle convient.
Si rien ne convient vraiment, dis-le simplement. Réponds en français, en texte simple, sans tableau ni symboles de mise en forme.

QUESTION : $question

SORTIES CONNUES :
$lignes"""

        val attente = MaterialAlertDialogBuilder(e).setMessage("L'IA parcourt les sorties…").setCancelable(false).show()
        Reseau.enArrierePlan(e, { Reseau.demanderIa(e.reglages, demande) }) { resultat ->
            attente.dismiss()
            resultat.onSuccess { afficherTexte(e, "Idées de sortie", it) }
                .onFailure { Toast.makeText(e, it.message ?: "L'IA n'a pas répondu", Toast.LENGTH_LONG).show() }
        }
    }

    // =====================================================================================
    // Signaler une sortie ou un lieu que la veille a raté
    // =====================================================================================

    /**
     * Deux façons d'aider la veille, dans la même feuille :
     *   - « Une sortie ou un lieu » : on décrit en mots, le robot cherche le lieu et son site ([Oubli]) ;
     *   - « Un site à surveiller » : on colle l'adresse d'une page d'agenda, le robot l'ajoute telle quelle ([Source]).
     * `source` = true ouvre directement le second onglet (depuis les réglages).
     */
    fun signaler(e: MainActivity, source: Boolean = false) {
        var modeSource = source
        val zone = Briques.champ(e, "", "", lignes = 4)
        val explication = Briques.texte(e, "", 15f)
        fun peindre() {
            zone.hint = if (modeSource) "Ex. : https://magny-les-hameaux.fr/espace-culture\n(une adresse par ligne)"
                        else "Ex. : le bar à jeux d'Orsay fait une soirée jeux tous les vendredis"
            explication.text = if (modeSource) "Colle l'adresse de la page où un lieu annonce ses spectacles ou son agenda. Dès la nuit suivante, le robot la lira chaque jour."
                               else "Décris ce que tu as vu passer : le lieu, la ville, et si possible le jour. La nuit suivante, le robot l'ajoute et surveille ce lieu."
        }
        // Deux pastilles pour choisir
        val choix = ChipGroup(e).apply { isSingleSelection = true; isSelectionRequired = true }
        listOf("Une sortie ou un lieu" to false, "Un site à surveiller" to true).forEach { (nom, estSource) ->
            choix.addView(Chip(e).apply {
                text = nom
                isCheckable = true
                isCheckedIconVisible = false
                isChecked = estSource == modeSource
                chipBackgroundColor = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(Briques.couleur(e, R.color.accent), Briques.couleur(e, R.color.track)))
                setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(Briques.couleur(e, R.color.onAccent), Briques.couleur(e, R.color.text))))
                setOnCheckedChangeListener { _, coche -> if (coche) { modeSource = estSource; peindre() } }
            })
        }
        peindre()
        val boite = Briques.colonne(e).apply {
            addView(choix)
            addView(explication.apply { setPadding(0, Briques.dp(e, 8), 0, 0) })
            addView(Briques.champAvecMicro(e, zone, "Qu'est-ce que la veille a raté ?"))
            addView(Briques.texte(e, "L'envoi passe par GitHub : la page s'ouvre déjà remplie, il reste à toucher le bouton vert d'envoi.", 13f, margeHaut = 10))
        }
        Briques.feuille(e, "Aider la veille", boite, "Envoyer") {
            val message = zone.text.toString().trim()
            // Une adresse collée dans le mauvais onglet part quand même comme source
            val estSource = modeSource || Regex("^https?://\\S+$").matches(message)
            if (message.isNotEmpty()) {
                // Le robot reconnaît les demandes à leur titre : [Oubli] ou [Source]
                val adresse = Uri.parse("https://github.com/${Reseau.DEPOT}/issues/new").buildUpon()
                    .appendQueryParameter("title", (if (estSource) "[Source] " else "[Oubli] ") + message.lines().first().take(70))
                    .appendQueryParameter("body", message)
                    .build()
                e.ouvrir(adresse.toString())
            }
            message.isNotEmpty()
        }
    }

    // =====================================================================================
    // La fiche d'une sortie : elle monte du bas de l'écran quand on touche une carte
    // =====================================================================================

    fun fiche(e: MainActivity, s: Sortie) {
        val r = e.reglages
        val aujourdhui = LocalDate.now(MainActivity.PARIS)
        val feuille = BottomSheetDialog(e)

        // --- Le visuel en grand : photo de la sortie par-dessus le visuel maison de sa catégorie
        val fond = TextView(e).apply { gravity = Gravity.CENTER; textSize = 84f }
        val photo = ImageView(e).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        Visuels.remplir(s, fond, photo)
        val visuel = FrameLayout(e).apply {
            addView(fond, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(photo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        // --- Le texte
        val jour = Dates.titreJour(Dates.plusTardif(s.debut, aujourdhui), aujourdhui)
        val quand = when {
            s.fin != s.debut -> "$jour, ${momentCourt(s, aujourdhui)}"
            s.heure != null -> "$jour à ${Dates.heure(s.heure)}"
            else -> jour
        }
        val habillage = Visuels.de(s.categorie)
        val corps = LinearLayout(e).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Briques.dp(e, 20), Briques.dp(e, 16), Briques.dp(e, 20), Briques.dp(e, 28))
            // Le genre en premier : on sait tout de suite de quoi il s'agit (théâtre, concert, brocante…)
            addView(TextView(e).apply {
                text = "${habillage.symbole}  ${if (s.categorie == "autre") "Sortie" else habillage.nom}".uppercase()
                textSize = 12f
                letterSpacing = 0.08f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(android.graphics.Color.WHITE)
                background = GradientDrawable().apply { cornerRadius = Briques.dp(e, 6).toFloat(); setColor(habillage.fonce) }
                setPadding(Briques.dp(e, 10), Briques.dp(e, 5), Briques.dp(e, 10), Briques.dp(e, 5))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Briques.dp(e, 10) })
            addView(Briques.texte(e, quand, 14f, R.color.accent).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
            addView(Briques.titre(e, s.titre, 24f, margeHaut = 4))

            // Où : le nom de la salle en clair, puis l'adresse et la ville
            if (!s.lieu.isNullOrBlank()) addView(Briques.texte(e, "📍  ${s.lieu}", 16f, R.color.text, margeHaut = 8).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
            val ou = listOfNotNull(s.adresse, s.ville.ifBlank { null }).distinct().joinToString(", ")
            if (ou.isNotEmpty()) addView(Briques.texte(e, if (s.lieu.isNullOrBlank()) "📍  $ou" else ou, 15f, R.color.muted, margeHaut = if (s.lieu.isNullOrBlank()) 8 else 2))

            val infos = infosPratiques(e, s)
            if (infos.isNotEmpty()) addView(TextView(e).apply {
                text = infos
                textSize = 14f
                setTextColor(Briques.couleur(e, R.color.muted))
                setPadding(0, Briques.dp(e, 10), 0, 0)
            })
            if (s.resume != null) addView(Briques.texte(e, s.resume, 15f, R.color.text, margeHaut = 14))
            if (s.sourceNom.isNotEmpty()) addView(Briques.texte(e, "Repéré sur : ${s.sourceNom}", 12f, R.color.muted, margeHaut = 12))

            // --- Les actions : la page de réservation, puis trois boutons ronds (pouces, partage)
            addView(View(e), LinearLayout.LayoutParams(1, Briques.dp(e, 18)))
            val ronds = LinearLayout(e).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            if (!s.url.isNullOrBlank()) {
                ronds.addView(Briques.bouton(e, if (s.complet) "Voir (annoncé complet)" else "Voir et réserver", plein = true) { e.ouvrir(s.url) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Briques.dp(e, 6) })
            }
            if (r.actif(Reglages.F_POUCES)) {
                val tente = r.avis(s) == 1
                ronds.addView(Briques.rond(e, R.drawable.ic_thumb_up, if (tente) "Retirer de « Ça nous tente »" else "Ça nous tente", actif = tente) { feuille.dismiss(); e.pouceLeve(s) })
                ronds.addView(Briques.rond(e, R.drawable.ic_thumb_down, "Pas pour nous", actif = false) { feuille.dismiss(); e.pouceBaisse(s) })
            }
            if (r.actif(Reglages.F_PARTAGE)) ronds.addView(Briques.rond(e, R.drawable.ic_share, "Partager", actif = false) { e.partager(s) })
            addView(ronds)
            if (r.actif(Reglages.F_POUCES)) addView(Briques.texte(e, "👍 ça nous tente   ·   👎 pas pour nous", 12f, R.color.muted, margeHaut = 8).apply { gravity = android.view.Gravity.END })
        }

        val page = LinearLayout(e).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Briques.couleur(e, R.color.surface))
            addView(visuel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Briques.dp(e, 210)))
            addView(corps)
        }
        feuille.setContentView(NestedScrollView(e).apply { addView(page) })
        // Les coins arrondis de la feuille découpent aussi la photo
        feuille.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.clipToOutline = true
        Briques.ouvrirEnGrand(feuille)
    }

    // =====================================================================================
    // « Pas pour nous » : la sortie est cachée ; faut-il cacher aussi ce qui lui ressemble ?
    // =====================================================================================

    fun pasPourNous(e: MainActivity, s: Sortie) {
        val r = e.reglages
        val habillage = Visuels.de(s.categorie)
        val boite = Briques.colonne(e)
        var feuille: BottomSheetDialog? = null

        /** Une grande ligne cliquable : un symbole, une phrase. */
        fun choix(symbole: String, libelle: String, action: () -> Unit) = boite.addView(Briques.ligneChoix(e, symbole, libelle) {
            action()
            feuille?.dismiss()
        })

        boite.addView(Briques.texte(e, "« ${s.titre} » ne s'affichera plus. Veux-tu cacher aussi ce qui lui ressemble ?", 15f, R.color.text).apply { setPadding(0, 0, 0, Briques.dp(e, 10)) })
        if (s.categorie != "autre") choix(habillage.symbole, "Tout le genre « ${habillage.nom} »") {
            r.categoriesMasquees = r.categoriesMasquees + s.categorie
            e.afficher(); e.message("Genre « ${habillage.nom} » caché. Il se rallume dans Filtrer.")
        }
        Mots.candidats(s.titre).forEach { mot ->
            choix("🚫", "Tout ce qui parle de « $mot »") {
                r.motsExclus = r.motsExclus + mot
                e.afficher(); e.message("« $mot » ajouté aux mots à éviter (dans Filtrer).")
            }
        }
        choix("↩️", "Annuler : la remettre dans la liste") { e.annulerPouceBaisse(s) }

        feuille = Briques.feuille(e, "Pas pour nous", boite, "Juste celle-ci") { true }
    }
}
