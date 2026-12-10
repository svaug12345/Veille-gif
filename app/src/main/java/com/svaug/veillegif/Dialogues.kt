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

        Briques.feuille(e, "Filtrer", boite, "Voir les sorties") {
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

    fun signaler(e: MainActivity) {
        val zone = Briques.champ(e, "", "Ex. : le bar à jeux d'Orsay fait une soirée jeux tous les vendredis", lignes = 4)
        val boite = Briques.colonne(e).apply {
            addView(Briques.texte(e, "Décris ce que tu as vu passer : le lieu, la ville, et si possible le jour. La nuit suivante, le robot l'ajoute et surveille ce lieu.", 15f))
            addView(Briques.champAvecMicro(e, zone, "Qu'est-ce que la veille a raté ?"))
            addView(Briques.texte(e, "L'envoi passe par GitHub : la page s'ouvre déjà remplie, il reste à toucher le bouton vert d'envoi.", 13f, margeHaut = 10))
        }
        Briques.feuille(e, "J'ai vu passer quelque chose", boite, "Envoyer") {
            val message = zone.text.toString().trim()
            if (message.isNotEmpty()) {
                // Le robot reconnaît les signalements à leur titre qui commence par [Oubli]
                val adresse = Uri.parse("https://github.com/${Reseau.DEPOT}/issues/new").buildUpon()
                    .appendQueryParameter("title", "[Oubli] " + message.take(70))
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
        val corps = LinearLayout(e).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Briques.dp(e, 20), Briques.dp(e, 16), Briques.dp(e, 20), Briques.dp(e, 28))
            addView(Briques.texte(e, quand, 14f, R.color.accent).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
            addView(Briques.titre(e, s.titre, 24f, margeHaut = 4))
            val lieu = listOfNotNull(s.lieu, s.ville.ifBlank { null }).distinct().joinToString(", ")
            if (lieu.isNotEmpty()) addView(Briques.texte(e, lieu, 15f, R.color.muted, margeHaut = 6))
            val infos = infosPratiques(e, s)
            if (infos.isNotEmpty()) addView(TextView(e).apply {
                text = infos
                textSize = 14f
                setTextColor(Briques.couleur(e, R.color.muted))
                setPadding(0, Briques.dp(e, 10), 0, 0)
            })
            if (s.resume != null) addView(Briques.texte(e, s.resume, 15f, R.color.text, margeHaut = 14))
            if (s.sourceNom.isNotEmpty()) addView(Briques.texte(e, "Repéré sur : ${s.sourceNom}", 12f, R.color.muted, margeHaut = 12))

            // --- Les actions, de la plus utile à la moins utile
            if (!s.url.isNullOrBlank()) {
                addView(View(e), LinearLayout.LayoutParams(1, Briques.dp(e, 16)))   // un peu d'air avant les boutons
                addView(Briques.bouton(e, if (s.complet) "Voir la page (annoncé complet)" else "Voir la page et réserver", plein = true) { e.ouvrir(s.url) })
            }
            if (r.actif(Reglages.F_POUCES)) {
                val tente = r.avis(s) == 1
                addView(Briques.rangee(e,
                    Briques.bouton(e, if (tente) "♥ Ça nous tente (retirer)" else "♥ Ça nous tente", plein = false) { feuille.dismiss(); e.pouceLeve(s) },
                    Briques.bouton(e, "Pas pour nous", plein = false) { feuille.dismiss(); e.pouceBaisse(s) },
                ))
            }
            val agenda = if (r.actif(Reglages.F_AGENDA)) Briques.bouton(e, "Mettre à l'agenda", plein = false) { e.ajouterAgenda(s) } else null
            val partage = if (r.actif(Reglages.F_PARTAGE)) Briques.bouton(e, "Partager", plein = false) { e.partager(s) } else null
            if (agenda != null && partage != null) addView(Briques.rangee(e, agenda, partage))
            else (agenda ?: partage)?.let { seul ->
                addView(View(e), LinearLayout.LayoutParams(1, Briques.dp(e, 10)))
                addView(seul)
            }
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
}
