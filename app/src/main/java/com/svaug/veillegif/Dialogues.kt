package com.svaug.veillegif

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.time.LocalDate

/**
 * Les fenêtres de l'appli : filtre de trajet, question à l'IA, signalement d'un oubli, réglages.
 * Elles sont construites directement en code : pour quelques textes, curseurs et interrupteurs,
 * c'est plus court et plus lisible qu'un fichier XML par fenêtre.
 */
object Dialogues {

    // =====================================================================================
    // Petites briques réutilisées par toutes les fenêtres
    // =====================================================================================

    /** Convertit des « dp » (unité indépendante de l'écran) en pixels. */
    private fun dp(e: MainActivity, valeur: Int) = (valeur * e.resources.displayMetrics.density).toInt()

    /** Une colonne avec des marges, qui sert de contenu à une fenêtre. */
    private fun colonne(e: MainActivity) = LinearLayout(e).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(e, 22), dp(e, 10), dp(e, 22), dp(e, 6))
    }

    private fun texte(e: MainActivity, contenu: String, taille: Float = 14f, couleur: Int = R.color.muted, margeHaut: Int = 0) =
        TextView(e).apply {
            text = contenu
            textSize = taille
            setTextColor(ContextCompat.getColor(e, couleur))
            setLineSpacing(dp(e, 2).toFloat(), 1f)
            setPadding(0, dp(e, margeHaut), 0, 0)
        }

    /** Titre de rubrique dans les réglages. */
    private fun rubrique(e: MainActivity, titre: String) = TextView(e).apply {
        text = titre
        textSize = 13f
        setTextColor(ContextCompat.getColor(e, R.color.accent))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(e, 22), 0, dp(e, 6))
    }

    private fun champ(e: MainActivity, valeur: String, indice: String, lignes: Int = 1, secret: Boolean = false) =
        EditText(e).apply {
            setText(valeur)
            hint = indice
            textSize = 15f
            setTextColor(ContextCompat.getColor(e, R.color.text))
            setHintTextColor(ContextCompat.getColor(e, R.color.muted))
            if (lignes > 1) {
                minLines = lignes
                gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else if (secret) {
                // La clé reste lisible (on la colle une fois), mais sans correction automatique
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
        }

    private fun interrupteur(e: MainActivity, libelle: String, coche: Boolean, auChangement: (Boolean) -> Unit) =
        SwitchCompat(e).apply {
            text = libelle
            textSize = 15f
            setTextColor(ContextCompat.getColor(e, R.color.text))
            isChecked = coche
            minHeight = dp(e, 48)            // 48 dp : la hauteur conseillée pour toucher sans viser
            setOnCheckedChangeListener { _, valeur -> auChangement(valeur) }
        }

    /** Un champ de texte avec un bouton micro à droite (dictée). */
    private fun champAvecMicro(e: MainActivity, zone: EditText, invite: String): LinearLayout {
        val micro = ImageButton(e).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(ContextCompat.getColor(e, R.color.accent))
            background = null
            contentDescription = "Dicter"
            setPadding(dp(e, 10), dp(e, 10), dp(e, 10), dp(e, 10))
            setOnClickListener {
                e.dictee.ecouter(invite) { dit ->
                    // Ce qui est dicté s'ajoute à ce qui est déjà écrit
                    val avant = zone.text.toString().trim()
                    zone.setText(if (avant.isEmpty()) dit else "$avant $dit")
                    zone.setSelection(zone.text.length)
                }
            }
        }
        return LinearLayout(e).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(zone, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(micro, LinearLayout.LayoutParams(dp(e, 48), dp(e, 48)))
        }
    }

    /** Affiche un long texte dans une fenêtre qui défile (réponse de l'IA). */
    private fun afficherTexte(e: MainActivity, titre: String, contenu: String) {
        val zone = texte(e, contenu, 15f, R.color.text).apply { setTextIsSelectable(true) }
        val defilement = ScrollView(e).apply { addView(colonne(e).apply { addView(zone) }) }
        AlertDialog.Builder(e).setTitle(titre).setView(defilement).setPositiveButton("Fermer", null).show()
    }

    // =====================================================================================
    // Filtre de trajet : deux curseurs, voiture et RER
    // =====================================================================================

    fun filtre(e: MainActivity) {
        val r = e.reglages
        val boite = colonne(e)

        // --- Voiture : de 5 à 60 minutes, par pas de 5
        val titreVoiture = texte(e, "", 16f, R.color.text, margeHaut = 8)
        val curseurVoiture = SeekBar(e).apply { max = 11; progress = r.voitureMax / 5 - 1 }
        // --- RER : de 0 (non compté) à 60 minutes, par pas de 5
        val titreRer = texte(e, "", 16f, R.color.text, margeHaut = 20)
        val curseurRer = SeekBar(e).apply { max = 12; progress = r.rerMax / 5 }

        fun rafraichir() {
            titreVoiture.text = "🚗  En voiture : ${(curseurVoiture.progress + 1) * 5} min maximum"
            titreRer.text = if (curseurRer.progress == 0) "🚆  En RER : non compté" else "🚆  En RER : ${curseurRer.progress * 5} min maximum"
        }
        val ecoute = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) = rafraichir()
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        }
        curseurVoiture.setOnSeekBarChangeListener(ecoute)
        curseurRer.setOnSeekBarChangeListener(ecoute)
        rafraichir()

        var avecInconnu = r.avecTrajetInconnu
        var gratuitSeul = r.gratuitSeul
        var masquerComplets = r.masquerComplets
        val masquees = r.categoriesMasquees.toMutableSet()
        boite.addView(rubrique(e, "TEMPS DE TRAJET"))
        boite.addView(texte(e, "Une sortie est gardée si elle est assez près en voiture OU assez près en RER, depuis Gif."))
        boite.addView(titreVoiture)
        boite.addView(curseurVoiture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(e, 44)))
        boite.addView(titreRer)
        boite.addView(curseurRer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(e, 44)))
        boite.addView(texte(e, "Temps de train depuis la gare de Gif, marche comprise jusqu'au lieu (1,2 km au plus).", 12f))
        boite.addView(interrupteur(e, "Montrer aussi les sorties sans trajet connu", avecInconnu) { avecInconnu = it })
        boite.addView(texte(e, "Les temps sont des estimations, pas un calcul d'itinéraire. La rubrique Paris ne tient pas compte du trajet.", 12f))

        // --- Prix et places
        boite.addView(rubrique(e, "PRIX ET PLACES"))
        boite.addView(interrupteur(e, "Seulement ce qui est gratuit", gratuitSeul) { gratuitSeul = it })
        boite.addView(interrupteur(e, "Cacher ce qui est annoncé complet", masquerComplets) { masquerComplets = it })

        // --- Genres : on décoche ce qu'on ne veut plus voir
        boite.addView(rubrique(e, "GENRES DE SORTIE"))
        Visuels.CATEGORIES.forEach { (identifiant, nom) ->
            boite.addView(interrupteur(e, nom, identifiant !in masquees) { coche ->
                if (coche) masquees.remove(identifiant) else masquees.add(identifiant)
            })
        }

        AlertDialog.Builder(e)
            .setTitle("Filtrer")
            .setView(ScrollView(e).apply { addView(boite) })
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Appliquer") { _, _ ->
                r.voitureMax = (curseurVoiture.progress + 1) * 5
                r.rerMax = curseurRer.progress * 5
                r.avecTrajetInconnu = avecInconnu
                r.gratuitSeul = gratuitSeul
                r.masquerComplets = masquerComplets
                r.categoriesMasquees = masquees.toSet()
                e.afficher()
            }
            .show()
    }

    // =====================================================================================
    // ✨ Demander une idée à l'IA
    // =====================================================================================

    fun demanderIa(e: MainActivity) {
        if (e.reglages.cleClaude.isBlank()) {
            AlertDialog.Builder(e)
                .setTitle("Il manque la clé de l'IA")
                .setMessage("Pour poser des questions à l'IA, colle ta clé API Claude dans les réglages. Elle reste sur ce téléphone.")
                .setNegativeButton("Plus tard", null)
                .setPositiveButton("Ouvrir les réglages") { _, _ -> reglages(e) }
                .show()
            return
        }
        val zone = champ(e, "", "Ex. : qu'est-ce qu'on fait samedi après-midi avec les enfants ?", lignes = 3)
        val boite = colonne(e).apply {
            addView(texte(e, "L'IA cherche dans les sorties de la veille, dans ton périmètre de trajet."))
            addView(champAvecMicro(e, zone, "Quelle sortie cherches-tu ?"))
        }
        AlertDialog.Builder(e)
            .setTitle("Une idée de sortie ?")
            .setView(boite)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Demander") { _, _ ->
                val question = zone.text.toString().trim()
                if (question.isNotEmpty()) envoyerQuestion(e, question)
            }
            .show()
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

        val attente = AlertDialog.Builder(e).setMessage("L'IA parcourt les sorties…").setCancelable(false).show()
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
        val zone = champ(e, "", "Ex. : le bar à jeux d'Orsay fait une soirée jeux tous les vendredis", lignes = 4)
        val boite = colonne(e).apply {
            addView(texte(e, "Décris ce que tu as vu passer : le lieu, la ville, et si possible le jour. La nuit suivante, le robot l'ajoute et surveille ce lieu."))
            addView(champAvecMicro(e, zone, "Qu'est-ce que la veille a raté ?"))
            addView(texte(e, "L'envoi passe par GitHub : la page s'ouvre déjà remplie, il reste à toucher le bouton vert d'envoi.", 12f, margeHaut = 6))
        }
        AlertDialog.Builder(e)
            .setTitle("J'ai vu passer quelque chose")
            .setView(boite)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Envoyer") { _, _ ->
                val message = zone.text.toString().trim()
                if (message.isEmpty()) return@setPositiveButton
                // Le robot reconnaît les signalements à leur titre qui commence par [Oubli]
                val adresse = Uri.parse("https://github.com/${Reseau.DEPOT}/issues/new").buildUpon()
                    .appendQueryParameter("title", "[Oubli] " + message.take(70))
                    .appendQueryParameter("body", message)
                    .build()
                e.ouvrir(adresse.toString())
            }
            .show()
    }

    // =====================================================================================
    // Réglages (dont l'administration : activer ou désactiver des fonctions)
    // =====================================================================================

    fun reglages(e: MainActivity) {
        val r = e.reglages
        val boite = colonne(e)

        // ----- État de la veille -----
        val veille = e.veille
        boite.addView(rubrique(e, "LA VEILLE"))
        boite.addView(texte(e, if (veille?.jour != null) "Dernière collecte : ${veille.jour} · ${veille.sorties.size} sorties connues" else "Pas encore de collecte reçue.", 14f, R.color.text))
        veille?.sources?.forEach { s ->
            val signe = when (s.etat) { "ok" -> "✔"; "attente" -> "⏳"; else -> "✘" }
            boite.addView(texte(e, "$signe  ${s.nom} : ${s.nb}", 13f, margeHaut = 4))
        }
        boite.addView(lien(e, "Actualiser maintenant") { e.actualiser(bavard = true) })
        if (veille?.sources?.any { it.etat == "attente" } == true) {
            boite.addView(texte(e, "⏳ = page bien reçue, mais le robot attend sa clé IA pour la lire.", 12f, margeHaut = 6))
        }

        // ----- IA -----
        boite.addView(rubrique(e, "INTELLIGENCE ARTIFICIELLE"))
        val cle = champ(e, r.cleClaude, "Clé API Claude (sk-ant-…)", secret = true)
        val modele = champ(e, r.modeleClaude, "Modèle")
        val profil = champ(e, r.profil, "Pour qui ? Ex. : deux parents et trois enfants de 7 à 14 ans", lignes = 2)
        boite.addView(cle)
        boite.addView(modele)
        boite.addView(profil)
        boite.addView(texte(e, "La clé et le profil restent sur ce téléphone. Ils servent au bouton ✨.", 12f))

        // ----- Administration -----
        boite.addView(rubrique(e, "ADMINISTRATION : FONCTIONS ACTIVÉES"))
        Reglages.FONCTIONS.forEach { (identifiant, libelle) ->
            boite.addView(interrupteur(e, libelle, r.actif(identifiant)) { r.activer(identifiant, it) })
        }

        // ----- Avis -----
        boite.addView(rubrique(e, "NOS GOÛTS"))
        val compteur = texte(e, "${r.nombreAvis()} avis donnés avec les pouces.", 14f, R.color.text)
        boite.addView(compteur)
        boite.addView(lien(e, "Tout oublier (et revoir les sorties masquées)") {
            r.oublierAvis()
            compteur.text = "0 avis donnés avec les pouces."
        })

        // ----- Mises à jour -----
        boite.addView(rubrique(e, "L'APPLI"))
        boite.addView(texte(e, "On sort ? version ${BuildConfig.VERSION_NAME}", 14f, R.color.text))
        boite.addView(lien(e, "Vérifier les mises à jour") { e.verifierMiseAJour(bavard = true) })

        val defilement = ScrollView(e).apply { addView(boite) }
        AlertDialog.Builder(e)
            .setTitle("Réglages")
            .setView(defilement)
            .setPositiveButton("Fermer", null)
            // Tout est enregistré à la fermeture, quelle que soit la façon de fermer
            .setOnDismissListener {
                r.cleClaude = cle.text.toString()
                r.modeleClaude = modele.text.toString()
                r.profil = profil.text.toString()
                e.afficher()
            }
            .show()
    }

    // =====================================================================================
    // La fiche d'une sortie : elle monte du bas de l'écran quand on touche une carte
    // =====================================================================================

    /** Un gros bouton arrondi. `plein` : rempli en jaune (action principale) ; sinon simplement entouré. */
    private fun bouton(e: MainActivity, libelle: String, plein: Boolean, action: () -> Unit) = TextView(e).apply {
        text = libelle
        textSize = 15f
        gravity = Gravity.CENTER
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(ContextCompat.getColor(e, if (plein) R.color.onAccent else R.color.text))
        minHeight = dp(e, 48)
        setPadding(dp(e, 10), dp(e, 8), dp(e, 10), dp(e, 8))
        background = GradientDrawable().apply {
            cornerRadius = dp(e, 24).toFloat()
            if (plein) setColor(ContextCompat.getColor(e, R.color.accent))
            else setStroke(dp(e, 1), ContextCompat.getColor(e, R.color.muted))
        }
        setOnClickListener { action() }
    }

    /** Deux boutons côte à côte, de même largeur. */
    private fun rangee(e: MainActivity, gauche: View, droite: View) = LinearLayout(e).apply {
        orientation = LinearLayout.HORIZONTAL
        val moitie = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        addView(gauche, moitie().apply { marginEnd = dp(e, 5) })
        addView(droite, moitie().apply { marginStart = dp(e, 5) })
        setPadding(0, dp(e, 10), 0, 0)
    }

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
            setPadding(dp(e, 20), dp(e, 16), dp(e, 20), dp(e, 28))
            addView(texte(e, quand, 14f, R.color.accent).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
            addView(TextView(e).apply {
                text = s.titre
                textSize = 24f
                typeface = ResourcesCompat.getFont(e, R.font.bricolage_extrabold)
                setTextColor(ContextCompat.getColor(e, R.color.text))
                setPadding(0, dp(e, 4), 0, 0)
            })
            val lieu = listOfNotNull(s.lieu, s.ville.ifBlank { null }).distinct().joinToString(", ")
            if (lieu.isNotEmpty()) addView(texte(e, lieu, 15f, R.color.muted, margeHaut = 6))
            val infos = infosPratiques(e, s)
            if (infos.isNotEmpty()) addView(TextView(e).apply {
                text = infos
                textSize = 14f
                setTextColor(ContextCompat.getColor(e, R.color.muted))
                setPadding(0, dp(e, 10), 0, 0)
            })
            if (s.resume != null) addView(texte(e, s.resume, 15f, R.color.text, margeHaut = 14))
            if (s.sourceNom.isNotEmpty()) addView(texte(e, "Repéré sur : ${s.sourceNom}", 12f, R.color.muted, margeHaut = 12))

            // --- Les actions, de la plus utile à la moins utile
            if (!s.url.isNullOrBlank()) {
                addView(View(e), LinearLayout.LayoutParams(1, dp(e, 16)))   // un peu d'air avant les boutons
                addView(bouton(e, if (s.complet) "Voir la page (annoncé complet)" else "Voir la page et réserver", plein = true) { e.ouvrir(s.url) })
            }
            if (r.actif(Reglages.F_POUCES)) {
                val tente = r.avis(s) == 1
                addView(rangee(e,
                    bouton(e, if (tente) "♥ Ça nous tente (retirer)" else "♥ Ça nous tente", plein = false) { feuille.dismiss(); e.pouceLeve(s) },
                    bouton(e, "Pas pour nous", plein = false) { feuille.dismiss(); e.pouceBaisse(s) },
                ))
            }
            val agenda = if (r.actif(Reglages.F_AGENDA)) bouton(e, "Mettre à l'agenda", plein = false) { e.ajouterAgenda(s) } else null
            val partage = if (r.actif(Reglages.F_PARTAGE)) bouton(e, "Partager", plein = false) { e.partager(s) } else null
            if (agenda != null && partage != null) addView(rangee(e, agenda, partage))
            else (agenda ?: partage)?.let { seul ->
                addView(View(e), LinearLayout.LayoutParams(1, dp(e, 10)))
                addView(seul)
            }
        }

        val page = LinearLayout(e).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(e, R.color.surface))
            addView(visuel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(e, 210)))
            addView(corps)
        }
        feuille.setContentView(ScrollView(e).apply { addView(page) })
        feuille.show()
    }

    /** Une ligne de texte teal sur laquelle on peut appuyer. */
    private fun lien(e: MainActivity, libelle: String, action: () -> Unit): View = TextView(e).apply {
        text = libelle
        textSize = 15f
        setTextColor(ContextCompat.getColor(e, R.color.accent))
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(e, 48)
        setOnClickListener { action() }
    }
}
