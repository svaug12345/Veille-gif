package com.svaug.veillegif

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * L'écran principal : la liste des sorties.
 *
 * De haut en bas :
 *   - le nom de l'appli et trois boutons ronds (✨ IA, signaler un oubli, réglages) ;
 *   - les rubriques en « pilules » (ce week-end / 7 jours / à réserver / Paris / ♥ ça nous tente) ;
 *   - le public (tout / en famille / à deux) et le bouton de filtre ;
 *   - la liste : une grande carte « À l'affiche », puis les sorties rangées par jour.
 *
 * Un appui sur une carte ouvre sa fiche (grande image, résumé, pouces, agenda, partage).
 * Les fenêtres sont dans Dialogues.kt, l'habillage des catégories dans Visuels.kt.
 */
class MainActivity : AppCompatActivity() {

    lateinit var reglages: Reglages
    val dictee = Dictee(this)                 // doit être créée avant l'affichage de l'écran
    var veille: Veille? = null                // les données du robot (null tant qu'on n'a rien)

    private var periode = Periode.WEEKEND
    private var publicChoisi = Public.TOUS
    private var dernierChargement = 0L        // heure du dernier téléchargement réussi (en millisecondes)

    /** Les sorties actuellement listées à l'écran : c'est ce que montre la carte. */
    var sortiesAffichees: List<Sortie> = emptyList()
        private set
    val rubriqueParis: Boolean get() = periode == Periode.PARIS
    private val adaptateur = Adaptateur(this)

    private lateinit var racine: View
    private lateinit var texteFiltre: TextView
    private lateinit var vide: TextView
    private lateinit var liste: RecyclerView
    private lateinit var pilulesRubriques: Pilules
    private lateinit var pilulesPublic: Pilules

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reglages = Reglages(this)
        setContentView(R.layout.activity_main)

        racine = findViewById(R.id.racine)
        texteFiltre = findViewById(R.id.texteFiltre)
        vide = findViewById(R.id.vide)
        liste = findViewById(R.id.liste)

        // Depuis Android 15, l'appli s'étend sous la barre d'état et la barre de navigation :
        // on ajoute des marges pour que rien ne passe dessous (ni sous le clavier).
        ViewCompat.setOnApplyWindowInsetsListener(racine) { vue, insets ->
            val bords = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            vue.setPadding(bords.left, bords.top, bords.right, bords.bottom)
            insets
        }

        liste.layoutManager = LinearLayoutManager(this)
        liste.adapter = adaptateur

        // ----- Rubriques et public : des pilules cliquables -----
        pilulesRubriques = Pilules(findViewById(R.id.rubriques), plein = true) { position ->
            periode = rubriquesVisibles()[position]
            afficher()
            liste.scrollToPosition(0)
        }
        pilulesPublic = Pilules(findViewById(R.id.publics), plein = false) { position ->
            publicChoisi = Public.values()[position]
            pilulesPublic.remplir(Public.values().map { it.titre }, position)   // repeint la pilule choisie
            afficher()
            liste.scrollToPosition(0)
        }
        pilulesPublic.remplir(Public.values().map { it.titre }, 0)

        // ----- Boutons -----
        texteFiltre.setOnClickListener { Dialogues.filtre(this) }
        findViewById<View>(R.id.btnCarte).setOnClickListener { Carte.ouvrir(this) }
        findViewById<View>(R.id.btnIa).setOnClickListener { Dialogues.demanderIa(this) }
        findViewById<View>(R.id.btnSignaler).setOnClickListener { Dialogues.signaler(this) }
        findViewById<View>(R.id.btnReglages).setOnClickListener { Dialogues.reglages(this) }
        vide.setOnClickListener { Dialogues.filtre(this) }

        // ----- Données : d'abord ce qu'on a en mémoire (affichage immédiat), puis la version à jour -----
        veille = Reseau.enMemoire(this)
        afficher()
        if (reglages.actif(Reglages.F_MAJ_AUTO)) verifierMiseAJour(bavard = false)
    }

    /** À chaque retour dans l'appli : on retélécharge la liste si elle date de plus d'une demi-heure. */
    override fun onResume() {
        super.onResume()
        if (System.currentTimeMillis() - dernierChargement > 30 * 60 * 1000L) actualiser(bavard = false)
    }

    /** Les rubriques affichées : certaines peuvent être coupées dans l'administration. */
    private fun rubriquesVisibles(): List<Periode> = Periode.values().filter {
        when (it) {
            Periode.PARIS -> reglages.actif(Reglages.F_PARIS)
            Periode.ENVIES -> reglages.actif(Reglages.F_POUCES)
            else -> true
        }
    }

    // =====================================================================================
    // Chargement
    // =====================================================================================

    /** Télécharge la liste à jour. `bavard` : afficher un message même quand tout va bien. */
    fun actualiser(bavard: Boolean) {
        if (bavard) Toast.makeText(this, "Actualisation…", Toast.LENGTH_SHORT).show()
        Reseau.enArrierePlan(this, { Reseau.actualiser(this) }) { resultat ->
            resultat.onSuccess {
                veille = it
                dernierChargement = System.currentTimeMillis()
                afficher()
                if (bavard) Toast.makeText(this, "${it.sorties.size} sorties connues", Toast.LENGTH_SHORT).show()
            }.onFailure {
                // Sans réseau, on garde simplement la dernière liste connue
                if (bavard || veille == null) Toast.makeText(this, "Pas de mise à jour possible : ${it.message}", Toast.LENGTH_LONG).show()
                afficher()
            }
        }
    }

    /** Compare la version installée à la dernière publiée sur GitHub. */
    fun verifierMiseAJour(bavard: Boolean) {
        Reseau.enArrierePlan(this, { Reseau.derniereVersion() }) { resultat ->
            resultat.onSuccess { derniere ->
                if (Reseau.comparerVersions(derniere, BuildConfig.VERSION_NAME) > 0) {
                    Snackbar.make(racine, "Version $derniere disponible", Snackbar.LENGTH_INDEFINITE)
                        .setAction("Télécharger") { ouvrir(Reseau.URL_RELEASES) }
                        .show()
                } else if (bavard) {
                    Toast.makeText(this, "L'appli est à jour (version ${BuildConfig.VERSION_NAME})", Toast.LENGTH_LONG).show()
                }
            }.onFailure {
                if (bavard) Toast.makeText(this, "Vérification impossible : ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // =====================================================================================
    // Filtres
    // =====================================================================================

    /**
     * Le filtre de trajet : une sortie passe si elle est assez près en voiture OU assez près en RER.
     * Celles dont on ne connaît pas le lieu passent seulement si l'option est cochée.
     */
    fun trajetOk(s: Sortie): Boolean {
        if (s.voitureMin == null && s.rerMin == null) return reglages.avecTrajetInconnu
        val enVoiture = s.voitureMin != null && s.voitureMin <= reglages.voitureMax
        val enRer = s.rerMin != null && reglages.rerMax > 0 && s.rerMin <= reglages.rerMax
        return enVoiture || enRer
    }

    private fun publicOk(s: Sortie) = when (publicChoisi) {
        Public.TOUS -> true
        Public.FAMILLE -> s.publicVise != "adultes"
        Public.A_DEUX -> s.publicVise != "famille"
    }

    /** Les filtres de la fenêtre « Filtrer », hors trajet : genres décochés, gratuit, complet. */
    private fun filtresOk(s: Sortie): Boolean {
        val categorie = if (Visuels.CATEGORIES.any { it.first == s.categorie }) s.categorie else "autre"
        if (categorie in reglages.categoriesMasquees) return false
        if (reglages.gratuitSeul && s.gratuit != true) return false
        if (reglages.masquerComplets && s.complet) return false
        return true
    }

    /** Les sorties à venir autour de Gif qui passent le filtre de trajet (sert à l'IA). */
    fun sortiesAPortee(): List<Sortie> {
        val aujourdhui = LocalDate.now(PARIS)
        return (veille?.sorties ?: emptyList()).filter { !it.paris && it.fin >= aujourdhui && trajetOk(it) && reglages.avis(it) != -1 }
    }

    // =====================================================================================
    // Affichage
    // =====================================================================================

    /** Recalcule tout l'écran à partir des données et des filtres. À appeler après chaque changement. */
    fun afficher() {
        // Les éléments que l'administration peut masquer
        findViewById<View>(R.id.btnIa).visibility = if (reglages.actif(Reglages.F_IA)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnSignaler).visibility = if (reglages.actif(Reglages.F_SIGNALER)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnCarte).visibility = if (reglages.actif(Reglages.F_CARTE)) View.VISIBLE else View.GONE
        val rubriques = rubriquesVisibles()
        if (periode !in rubriques) periode = Periode.WEEKEND
        pilulesRubriques.remplir(rubriques.map { it.titre }, rubriques.indexOf(periode))

        val aujourdhui = LocalDate.now(PARIS)
        val (du, au) = Dates.bornes(periode, aujourdhui)
        val avecGouts = reglages.actif(Reglages.F_POUCES)

        // 1. Les sorties de la rubrique qui passent les filtres
        val retenues = (veille?.sorties ?: emptyList()).filter { s ->
            val dansLaRubrique = when (periode) {
                // Paris : pas de filtre de trajet (on sait que c'est loin), sur 45 jours
                Periode.PARIS -> s.paris && s.debut <= aujourdhui.plusDays(45)
                // Ça nous tente : tout ce qui a reçu un pouce levé, où que ce soit
                Periode.ENVIES -> reglages.avis(s) == 1
                // « À réserver » : uniquement ce qui n'a pas encore commencé
                Periode.PLUS_TARD -> !s.paris && trajetOk(s) && s.debut >= du
                else -> !s.paris && trajetOk(s)
            }
            dansLaRubrique && s.debut <= au && s.fin >= du && publicOk(s) && filtresOk(s)
                && reglages.avis(s) != -1 && !dejaFinie(s, aujourdhui)
        }

        // 2. Les sorties « ponctuelles » sont rangées par jour ; les longues (expos) vont à la fin
        val longues = retenues.filter { it.estLongue && periode != Periode.PLUS_TARD }
        val ponctuelles = retenues - longues.toSet()
        val notes = retenues.associate { it.id to if (avecGouts) reglages.note(it) else 0 }

        val lignes = mutableListOf<Ligne>()

        // 3. « À l'affiche » : la sortie la plus prometteuse de la rubrique, en grand
        val affiche = if (reglages.actif(Reglages.F_AFFICHE) && periode != Periode.ENVIES && ponctuelles.size >= 4) {
            ponctuelles.filter { !it.image.isNullOrBlank() && !it.complet }
                .sortedWith(
                    compareByDescending<Sortie> { notes[it.id] ?: 0 }      // d'abord nos goûts
                        .thenByDescending { poidsAffiche(it) }              // puis les « vraies » sorties
                        .thenBy { it.debut }                                // puis la plus proche
                ).firstOrNull()
        } else null
        if (affiche != null) lignes += Ligne.Affiche(affiche)

        ponctuelles
            // Une sortie sur plusieurs jours apparaît à son premier jour dans la période
            .groupBy { Dates.plusTardif(it.debut, du) }
            .toList()
            .sortedBy { it.first }
            .forEach { (jour, sortiesDuJour) ->
                lignes += Ligne.Jour(
                    numero = jour.dayOfMonth.toString(),
                    jour = Dates.jourSemaine(jour, aujourdhui),
                    mois = Dates.mois(jour),
                    compte = pluriel(sortiesDuJour.size),
                )
                // Dans une journée : ce qui est complet en dernier, puis nos goûts, puis l'heure
                sortiesDuJour.sortedWith(
                    compareBy<Sortie> { it.complet }.thenByDescending { notes[it.id] ?: 0 }.thenBy { it.heure ?: "99" }
                ).forEach { lignes += Ligne.Carte(it) }
            }
        if (longues.isNotEmpty() && reglages.actif(Reglages.F_EN_COURS)) {
            lignes += Ligne.Jour(numero = "", jour = "Toujours en cours", mois = "expositions et rendez-vous de longue durée", compte = pluriel(longues.size))
            longues.sortedBy { it.fin }.forEach { lignes += Ligne.Carte(it) }
        }
        adaptateur.remplacer(lignes)
        sortiesAffichees = lignes.filterIsInstance<Ligne.Carte>().map { it.sortie }

        // 4. Le bouton de filtre : il rappelle les limites de trajet et le nombre d'autres filtres actifs
        val enPlus = reglages.filtresEnPlus()
        val rer = if (reglages.rerMax > 0) "  🚆 ${reglages.rerMax}" else ""
        texteFiltre.text = "🚗 ${reglages.voitureMax}$rer min" + (if (enPlus > 0) "  +$enPlus" else "") + "  ▾"

        // 5. Le message quand il n'y a rien : il dit toujours quoi faire
        val nombre = lignes.count { it is Ligne.Carte }
        vide.visibility = if (nombre == 0) View.VISIBLE else View.GONE
        vide.text = when {
            veille == null -> "Chargement des sorties…\n\nSi rien ne vient, vérifie la connexion."
            veille?.sorties.isNullOrEmpty() -> "Aucune sortie reçue pour l'instant.\nLe robot passe chaque nuit."
            periode == Periode.ENVIES -> "Rien ici pour l'instant.\n\nOuvre une sortie et touche « Ça nous tente » : elle sera rangée ici."
            periode == Periode.PARIS -> "Aucune sortie à Paris avec ces filtres.\n\nTouche ici pour les modifier."
            else -> "Rien dans ce périmètre pour cette période.\n\nTouche ici pour élargir le temps de trajet ou les filtres."
        }
    }

    private fun pluriel(n: Int) = if (n > 1) "$n sorties" else "1 sortie"

    /** Pour choisir l'affiche : un spectacle ou une fête « fait » plus affiche qu'un atelier régulier. */
    private fun poidsAffiche(s: Sortie): Int = when {
        s.autresDates != null && s.autresDates > 5 -> -1
        s.categorie in setOf("spectacle", "concert", "fete") -> 2
        s.categorie == "marche" -> 1
        else -> 0
    }

    /** Une sortie d'aujourd'hui dont l'heure est passée depuis plus de 3 heures : inutile de la proposer. */
    private fun dejaFinie(s: Sortie, aujourdhui: LocalDate): Boolean {
        if (s.fin != aujourdhui || s.debut != aujourdhui || s.heure == null) return false
        val debut = try { LocalTime.parse(s.heure) } catch (e: Exception) { return false }
        val maintenant = LocalTime.now(PARIS)
        return debut.plusHours(3).isBefore(maintenant) && debut.hour < 21   // (après 21 h, +3 h passerait minuit)
    }

    // =====================================================================================
    // Actions sur une sortie (appelées depuis sa fiche)
    // =====================================================================================

    /** Ouvre une adresse web dans le navigateur. */
    fun ouvrir(url: String?) {
        if (url.isNullOrBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Impossible d'ouvrir le lien", Toast.LENGTH_SHORT).show()
        }
    }

    /** Ouvre l'agenda du téléphone avec la sortie pré-remplie (on choisit ensuite l'agenda « Famille »). */
    fun ajouterAgenda(s: Sortie) {
        val heure = try { s.heure?.let { LocalTime.parse(it) } } catch (e: Exception) { null }
        val jour = Dates.plusTardif(s.debut, LocalDate.now(PARIS))
        val debut = jour.atTime(heure ?: LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intention = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, s.titre)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, listOfNotNull(s.lieu, s.ville.ifBlank { null }).joinToString(", "))
            .putExtra(CalendarContract.Events.DESCRIPTION, listOfNotNull(s.resume, s.prix, s.url).joinToString("\n\n"))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, debut)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, debut + 2 * 3600 * 1000L)   // 2 heures par défaut
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, heure == null)
        try {
            startActivity(intention)
        } catch (e: Exception) {
            Toast.makeText(this, "Aucune appli d'agenda trouvée", Toast.LENGTH_SHORT).show()
        }
    }

    /** Propose d'envoyer la sortie par WhatsApp, SMS, mail… (Android affiche la liste des applis). */
    fun partager(s: Sortie) {
        val aujourdhui = LocalDate.now(PARIS)
        val quand = listOf(Dates.titreJour(Dates.plusTardif(s.debut, aujourdhui), aujourdhui), s.heure?.let { Dates.heure(it) }).filterNotNull().joinToString(" à ")
        val message = listOfNotNull(
            "On sort ? ${s.titre}",
            quand,
            listOfNotNull(s.lieu, s.ville.ifBlank { null }).joinToString(", ").ifBlank { null },
            s.url,
        ).joinToString("\n")
        val envoi = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
        try {
            startActivity(Intent.createChooser(envoi, "Proposer cette sortie"))
        } catch (e: Exception) {
            Toast.makeText(this, "Aucune appli pour partager", Toast.LENGTH_SHORT).show()
        }
    }

    /** Pouce levé : la sortie va dans « Ça nous tente », et ce qui lui ressemble remontera. */
    fun pouceLeve(s: Sortie) {
        val avis = reglages.donnerAvis(s, 1)
        Toast.makeText(this, if (avis == 1) "Rangée dans « Ça nous tente »" else "Retirée de « Ça nous tente »", Toast.LENGTH_SHORT).show()
        afficher()
    }

    /** Pouce baissé : la sortie disparaît (avec un bouton « Annuler » pendant quelques secondes). */
    fun pouceBaisse(s: Sortie) {
        if (reglages.avis(s) != -1) reglages.donnerAvis(s, -1)
        afficher()
        Snackbar.make(racine, "Sortie masquée", Snackbar.LENGTH_LONG)
            .setAction("Annuler") {
                reglages.donnerAvis(s, -1)   // le même pouce une deuxième fois annule l'avis
                afficher()
            }
            .show()
    }

    companion object {
        /** Toutes les dates de l'appli sont comptées à l'heure de Paris. */
        val PARIS: ZoneId = ZoneId.of("Europe/Paris")
    }
}

// =========================================================================================
// Les pilules : une rangée de choix dont un seul est actif (rubriques, public)
// =========================================================================================

/**
 * Remplit un conteneur avec des boutons arrondis.
 * `plein` : le choix actif est rempli en teal (rubriques) ; sinon il est simplement entouré (public).
 */
class Pilules(private val conteneur: LinearLayout, private val plein: Boolean, private val auChoix: (Int) -> Unit) {

    private var titres: List<String> = emptyList()
    private var choisi = 0

    fun remplir(nouveauxTitres: List<String>, choix: Int) {
        // Rien n'a changé : on ne reconstruit pas (ça évite un clignotement à chaque affichage)
        if (nouveauxTitres == titres && choix == choisi && conteneur.childCount > 0) return
        titres = nouveauxTitres
        choisi = choix.coerceIn(0, maxOf(0, titres.size - 1))
        conteneur.removeAllViews()
        val ctx = conteneur.context
        val d = ctx.resources.displayMetrics.density
        titres.forEachIndexed { i, titre ->
            val actif = i == choisi
            val vue = TextView(ctx).apply {
                text = titre
                textSize = if (plein) 14f else 13f
                setTypeface(typeface, if (actif) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                val (horizontal, vertical) = if (plein) 15 to 9 else 12 to 6
                setPadding((horizontal * d).toInt(), (vertical * d).toInt(), (horizontal * d).toInt(), (vertical * d).toInt())
                val fond = GradientDrawable().apply { cornerRadius = 22 * d }
                if (plein) {
                    fond.setColor(ContextCompat.getColor(ctx, if (actif) R.color.accent else R.color.surface))
                    setTextColor(ContextCompat.getColor(ctx, if (actif) R.color.onAccent else R.color.muted))
                } else {
                    fond.setColor(android.graphics.Color.TRANSPARENT)
                    fond.setStroke((1 * d).toInt().coerceAtLeast(1), ContextCompat.getColor(ctx, if (actif) R.color.text else R.color.track))
                    setTextColor(ContextCompat.getColor(ctx, if (actif) R.color.text else R.color.muted))
                }
                background = fond
                setOnClickListener {
                    if (i != choisi) auChoix(i)
                }
            }
            val marges = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            marges.marginEnd = (6 * d).toInt()
            conteneur.addView(vue, marges)
        }
    }
}

// =========================================================================================
// La liste : trois sortes de lignes
// =========================================================================================

sealed class Ligne {
    /** La grande carte « À l'affiche ». */
    data class Affiche(val sortie: Sortie) : Ligne()
    /** L'en-tête d'une journée (numéro vide = rubrique sans date, « Toujours en cours »). */
    data class Jour(val numero: String, val jour: String, val mois: String, val compte: String) : Ligne()
    /** Une sortie. */
    data class Carte(val sortie: Sortie) : Ligne()
}

/**
 * L'« adaptateur » fait le lien entre la liste de lignes et ce qui est dessiné à l'écran.
 * RecyclerView ne crée que les quelques cartes visibles et les réutilise quand on fait défiler :
 * c'est ce qui rend une liste de 500 sorties aussi fluide qu'une liste de 10.
 */
class Adaptateur(private val ecran: MainActivity) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var lignes: List<Ligne> = emptyList()

    fun remplacer(nouvelles: List<Ligne>) {
        lignes = nouvelles
        notifyDataSetChanged()
    }

    class VueAffiche(vue: View) : RecyclerView.ViewHolder(vue) {
        val fond: TextView = vue.findViewById(R.id.fond)
        val photo: ImageView = vue.findViewById(R.id.photo)
        val voile: View = vue.findViewById(R.id.voile)
        val quand: TextView = vue.findViewById(R.id.quand)
        val titre: TextView = vue.findViewById(R.id.titre)
        val ou: TextView = vue.findViewById(R.id.ou)
        init {
            vue.clipToOutline = true            // les coins arrondis du fond découpent aussi la photo
            voile.background = Visuels.voile()
        }
    }

    class VueJour(vue: View) : RecyclerView.ViewHolder(vue) {
        val numero: TextView = vue.findViewById(R.id.numero)
        val jour: TextView = vue.findViewById(R.id.jour)
        val mois: TextView = vue.findViewById(R.id.mois)
        val compte: TextView = vue.findViewById(R.id.compte)
    }

    class VueCarte(vue: View) : RecyclerView.ViewHolder(vue) {
        val fond: TextView = vue.findViewById(R.id.fond)
        val photo: ImageView = vue.findViewById(R.id.photo)
        val quand: TextView = vue.findViewById(R.id.quand)
        val categorie: TextView = vue.findViewById(R.id.categorie)
        val coeur: TextView = vue.findViewById(R.id.coeur)
        val titre: TextView = vue.findViewById(R.id.titre)
        val ou: TextView = vue.findViewById(R.id.ou)
        val infos: TextView = vue.findViewById(R.id.infos)
        init { vue.clipToOutline = true }
    }

    override fun getItemCount() = lignes.size

    override fun getItemViewType(position: Int) = when (lignes[position]) {
        is Ligne.Affiche -> TYPE_AFFICHE
        is Ligne.Jour -> TYPE_JOUR
        is Ligne.Carte -> TYPE_CARTE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val gonfleur = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_AFFICHE -> VueAffiche(gonfleur.inflate(R.layout.item_affiche, parent, false))
            TYPE_JOUR -> VueJour(gonfleur.inflate(R.layout.item_jour, parent, false))
            else -> VueCarte(gonfleur.inflate(R.layout.item_sortie, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val ligne = lignes[position]) {
            is Ligne.Affiche -> remplirAffiche(holder as VueAffiche, ligne.sortie)
            is Ligne.Jour -> remplirJour(holder as VueJour, ligne)
            is Ligne.Carte -> remplirCarte(holder as VueCarte, ligne.sortie)
        }
    }

    private fun lieu(s: Sortie) = listOfNotNull(s.lieu, s.ville.ifBlank { null }).distinct().joinToString(", ")

    private fun remplirAffiche(v: VueAffiche, s: Sortie) {
        val aujourdhui = LocalDate.now(MainActivity.PARIS)
        Visuels.remplir(s, v.fond, v.photo)
        val jour = Dates.titreJour(Dates.plusTardif(s.debut, aujourdhui), aujourdhui)
        v.quand.text = if (s.heure != null && s.debut == s.fin) "$jour à ${Dates.heure(s.heure)}" else jour
        v.titre.text = s.titre
        val trajet = s.voitureMin?.let { "   🚗 $it min" } ?: ""
        v.ou.text = lieu(s) + trajet
        v.itemView.setOnClickListener { Dialogues.fiche(ecran, s) }
    }

    private fun remplirJour(v: VueJour, l: Ligne.Jour) {
        v.numero.text = l.numero
        v.numero.visibility = if (l.numero.isEmpty()) View.GONE else View.VISIBLE
        v.jour.text = l.jour
        v.mois.text = l.mois
        v.compte.text = l.compte
    }

    private fun remplirCarte(v: VueCarte, s: Sortie) {
        val ctx = v.itemView.context
        val habillage = Visuels.de(s.categorie)
        Visuels.remplir(s, v.fond, v.photo)

        // Ligne 1 : l'heure (ou la période), la catégorie dans sa couleur, le cœur
        val moment = momentCourt(s, LocalDate.now(MainActivity.PARIS))
        v.quand.text = moment
        v.quand.visibility = if (moment.isEmpty()) View.GONE else View.VISIBLE
        v.categorie.text = habillage.nom
        v.categorie.setTextColor(habillage.clair)
        v.coeur.visibility = if (ecran.reglages.avis(s) == 1) View.VISIBLE else View.GONE

        v.titre.text = s.titre
        v.ou.text = lieu(s)
        v.ou.visibility = if (v.ou.text.isEmpty()) View.GONE else View.VISIBLE
        val infos = infosPratiques(ctx, s)
        v.infos.text = infos
        v.infos.visibility = if (infos.isEmpty()) View.GONE else View.VISIBLE

        // Une sortie complète est un peu estompée
        v.itemView.alpha = if (s.complet) 0.6f else 1f
        v.itemView.setOnClickListener { Dialogues.fiche(ecran, s) }
    }

    companion object {
        private const val TYPE_AFFICHE = 0
        private const val TYPE_JOUR = 1
        private const val TYPE_CARTE = 2
    }
}
