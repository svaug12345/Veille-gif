package com.svaug.veillegif

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.view.View
import android.widget.ImageButton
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
import com.google.android.material.tabs.TabLayout
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * L'écran principal : la liste des sorties.
 *
 * De haut en bas :
 *   - la barre de titre et ses boutons (✨ IA, signaler un oubli, actualiser, réglages) ;
 *   - les onglets de période (ce week-end / 7 jours / à réserver) ;
 *   - les onglets de public (tout / en famille / à deux) ;
 *   - le résumé du filtre de trajet (on le touche pour régler les curseurs) ;
 *   - la liste, rangée par jour.
 *
 * Les boîtes de dialogue (filtre, IA, signalement, réglages) sont dans Dialogues.kt
 * pour que ce fichier reste lisible.
 */
class MainActivity : AppCompatActivity() {

    lateinit var reglages: Reglages
    val dictee = Dictee(this)                 // doit être créée avant l'affichage de l'écran
    var veille: Veille? = null                // les données du robot (null tant qu'on n'a rien)

    private var periode = Periode.WEEKEND
    private var publicChoisi = Public.TOUS
    private val adaptateur = Adaptateur(this)

    private lateinit var racine: View
    private lateinit var texteFiltre: TextView
    private lateinit var vide: TextView
    private lateinit var liste: RecyclerView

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

        // ----- Onglets -----
        val ongletsPeriode = findViewById<TabLayout>(R.id.ongletsPeriode)
        Periode.values().forEach { ongletsPeriode.addTab(ongletsPeriode.newTab().setText(it.titre)) }
        ongletsPeriode.addOnTabSelectedListener(auChoix { position ->
            periode = Periode.values()[position]
            afficher()
            liste.scrollToPosition(0)
        })

        val ongletsPublic = findViewById<TabLayout>(R.id.ongletsPublic)
        Public.values().forEach { ongletsPublic.addTab(ongletsPublic.newTab().setText(it.titre)) }
        ongletsPublic.addOnTabSelectedListener(auChoix { position ->
            publicChoisi = Public.values()[position]
            afficher()
            liste.scrollToPosition(0)
        })

        // ----- Boutons -----
        findViewById<View>(R.id.zoneFiltre).setOnClickListener { Dialogues.filtre(this) }
        findViewById<View>(R.id.btnIa).setOnClickListener { Dialogues.demanderIa(this) }
        findViewById<View>(R.id.btnSignaler).setOnClickListener { Dialogues.signaler(this) }
        findViewById<View>(R.id.btnActualiser).setOnClickListener { actualiser(bavard = true) }
        findViewById<View>(R.id.btnReglages).setOnClickListener { Dialogues.reglages(this) }
        vide.setOnClickListener { Dialogues.filtre(this) }

        // ----- Données : d'abord ce qu'on a en mémoire (affichage immédiat), puis la version à jour -----
        veille = Reseau.enMemoire(this)
        afficher()
        actualiser(bavard = false)
        if (reglages.actif(Reglages.F_MAJ_AUTO)) verifierMiseAJour(bavard = false)
    }

    /** Petit raccourci : TabLayout demande trois fonctions, on n'a besoin que de « onglet choisi ». */
    private fun auChoix(action: (Int) -> Unit) = object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab) { action(tab.position) }
        override fun onTabUnselected(tab: TabLayout.Tab) {}
        override fun onTabReselected(tab: TabLayout.Tab) {}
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

    /** Les sorties à venir qui passent le filtre de trajet (sert aussi à l'IA). */
    fun sortiesAPortee(): List<Sortie> {
        val aujourdhui = LocalDate.now(PARIS)
        return (veille?.sorties ?: emptyList()).filter { it.fin >= aujourdhui && trajetOk(it) && reglages.avis(it) != -1 }
    }

    // =====================================================================================
    // Affichage
    // =====================================================================================

    /** Recalcule tout l'écran à partir des données et des filtres. À appeler après chaque changement. */
    fun afficher() {
        // Les boutons que l'administration peut masquer
        findViewById<View>(R.id.btnIa).visibility = if (reglages.actif(Reglages.F_IA)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnSignaler).visibility = if (reglages.actif(Reglages.F_SIGNALER)) View.VISIBLE else View.GONE

        val aujourdhui = LocalDate.now(PARIS)
        val (du, au) = Dates.bornes(periode, aujourdhui)
        val avecGouts = reglages.actif(Reglages.F_POUCES)

        // 1. Les sorties de la période qui passent les filtres
        val retenues = (veille?.sorties ?: emptyList()).filter { s ->
            s.debut <= au && s.fin >= du && trajetOk(s) && publicOk(s) && reglages.avis(s) != -1
                && !dejaFinie(s, aujourdhui)
                // « À réserver » : uniquement ce qui n'a pas encore commencé
                && (periode != Periode.PLUS_TARD || s.debut >= du)
        }

        // 2. Les sorties « ponctuelles » sont rangées par jour ; les longues (expos) vont à la fin
        val longues = retenues.filter { it.estLongue && periode != Periode.PLUS_TARD }
        val ponctuelles = retenues - longues.toSet()
        val notes = retenues.associate { it.id to if (avecGouts) reglages.note(it) else 0 }

        val lignes = mutableListOf<Ligne>()
        ponctuelles
            // Une sortie sur plusieurs jours apparaît à son premier jour dans la période
            .groupBy { Dates.plusTardif(it.debut, du) }
            .toList()
            .sortedBy { it.first }
            .forEach { (jour, sortiesDuJour) ->
                lignes += Ligne.Jour(Dates.titreJour(jour, aujourdhui))
                // Dans une journée : d'abord ce qui nous ressemble, puis par heure
                sortiesDuJour.sortedWith(compareByDescending<Sortie> { notes[it.id] ?: 0 }.thenBy { it.heure ?: "99" })
                    .forEach { lignes += Ligne.Carte(it) }
            }
        if (longues.isNotEmpty() && reglages.actif(Reglages.F_EN_COURS)) {
            lignes += Ligne.Jour("Toujours en cours")
            longues.sortedBy { it.fin }.forEach { lignes += Ligne.Carte(it) }
        }
        adaptateur.remplacer(lignes)

        // 3. Le résumé du filtre et le message quand il n'y a rien
        val nombre = lignes.count { it is Ligne.Carte }
        val rer = if (reglages.rerMax > 0) " ou 🚆 ≤ ${reglages.rerMax} min" else ""
        texteFiltre.text = "🚗 ≤ ${reglages.voitureMax} min$rer  ·  $nombre sortie${if (nombre > 1) "s" else ""}"

        vide.visibility = if (nombre == 0) View.VISIBLE else View.GONE
        vide.text = when {
            veille == null -> "Chargement de la veille…\n\nSi rien ne vient, vérifie la connexion puis touche ↻."
            veille?.sorties.isNullOrEmpty() -> "La veille n'a encore rien ramené.\nLe robot passe chaque nuit."
            else -> "Rien dans ce périmètre pour cette période.\n\nTouche ici pour élargir le temps de trajet."
        }
    }

    /** Une sortie d'aujourd'hui dont l'heure est passée depuis plus de 3 heures : inutile de la proposer. */
    private fun dejaFinie(s: Sortie, aujourdhui: LocalDate): Boolean {
        if (s.fin != aujourdhui || s.debut != aujourdhui || s.heure == null) return false
        val debut = try { LocalTime.parse(s.heure) } catch (e: Exception) { return false }
        val maintenant = LocalTime.now(PARIS)
        return debut.plusHours(3).isBefore(maintenant) && debut.hour < 21   // (après 21 h, +3 h passerait minuit)
    }

    // =====================================================================================
    // Actions sur une carte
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
        val debut = s.debut.atTime(heure ?: LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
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

    /** Pouce levé : la sortie reste, et ce qui lui ressemble remontera. */
    fun pouceLeve(s: Sortie) {
        val avis = reglages.donnerAvis(s, 1)
        if (avis == 1) Toast.makeText(this, "Noté : on en verra plus dans ce genre", Toast.LENGTH_SHORT).show()
        afficher()
    }

    /** Pouce baissé : la sortie disparaît (avec un bouton « Annuler » pendant quelques secondes). */
    fun pouceBaisse(s: Sortie) {
        reglages.donnerAvis(s, -1)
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
// La liste : deux sortes de lignes (un titre de journée, ou une carte de sortie)
// =========================================================================================

sealed class Ligne {
    data class Jour(val titre: String) : Ligne()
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

    class VueJour(vue: View) : RecyclerView.ViewHolder(vue) {
        val titre: TextView = vue.findViewById(R.id.titreJour)
    }

    class VueCarte(vue: View) : RecyclerView.ViewHolder(vue) {
        val quand: TextView = vue.findViewById(R.id.quand)
        val titre: TextView = vue.findViewById(R.id.titre)
        val ou: TextView = vue.findViewById(R.id.ou)
        val resume: TextView = vue.findViewById(R.id.resume)
        val badges: LinearLayout = vue.findViewById(R.id.badges)
        val source: TextView = vue.findViewById(R.id.source)
        val btnAgenda: ImageButton = vue.findViewById(R.id.btnAgenda)
        val btnPlus: ImageButton = vue.findViewById(R.id.btnPlus)
        val btnMoins: ImageButton = vue.findViewById(R.id.btnMoins)
    }

    override fun getItemCount() = lignes.size

    override fun getItemViewType(position: Int) = if (lignes[position] is Ligne.Jour) TYPE_JOUR else TYPE_CARTE

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val gonfleur = android.view.LayoutInflater.from(parent.context)
        return if (viewType == TYPE_JOUR) VueJour(gonfleur.inflate(R.layout.item_jour, parent, false))
        else VueCarte(gonfleur.inflate(R.layout.item_sortie, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val ligne = lignes[position]) {
            is Ligne.Jour -> (holder as VueJour).titre.text = ligne.titre
            is Ligne.Carte -> remplir(holder as VueCarte, ligne.sortie)
        }
    }

    /** Remplit une carte avec une sortie. */
    private fun remplir(v: VueCarte, s: Sortie) {
        val ctx = v.itemView.context
        val reglages = ecran.reglages

        // --- Quand : « Concert · 20 h 30 », « Marché · du 11 au 13 déc. », « Expo · jusqu'au 31 janv. »
        val moment = when {
            s.estLongue -> "jusqu'au ${Dates.court(s.fin)}"
            s.fin != s.debut -> "du ${s.debut.dayOfMonth} au ${Dates.court(s.fin)}"
            s.heure != null -> Dates.heure(s.heure)
            else -> null
        }
        v.quand.text = listOfNotNull(NOM_CATEGORIE[s.categorie], moment).joinToString("  ·  ")
        v.quand.visibility = if (v.quand.text.isEmpty()) View.GONE else View.VISIBLE

        v.titre.text = s.titre
        v.ou.text = listOfNotNull(s.lieu, s.ville.ifBlank { null }).distinct().joinToString(" · ")
        v.ou.visibility = if (v.ou.text.isEmpty()) View.GONE else View.VISIBLE
        v.resume.text = s.resume ?: ""
        v.resume.visibility = if (s.resume == null) View.GONE else View.VISIBLE
        v.source.text = s.sourceNom

        // --- Badges
        v.badges.removeAllViews()
        when (s.publicVise) {
            "famille" -> badge(v.badges, "En famille", R.color.famille)
            "adultes" -> badge(v.badges, "À deux", R.color.aDeux)
        }
        s.voitureMin?.let { badge(v.badges, "🚗 ≈ $it min", R.color.text) }
        s.rerMin?.let { badge(v.badges, "🚆 ≈ $it min", R.color.text) }
        if (s.gratuit == true) badge(v.badges, "Gratuit", R.color.accent)
        else s.prix?.let { badge(v.badges, it, R.color.text) }
        s.ageMin?.let { badge(v.badges, "dès $it ans", R.color.text) }
        // Au-delà de 20 autres dates, le nombre n'apprend plus rien : on dit simplement « régulier »
        s.autresDates?.let { badge(v.badges, if (it > 20) "régulier" else if (it > 1) "+ $it autres dates" else "+ 1 autre date", R.color.muted) }

        // --- Boutons (masqués si la fonction est désactivée dans l'administration)
        val pouces = reglages.actif(Reglages.F_POUCES)
        v.btnPlus.visibility = if (pouces) View.VISIBLE else View.GONE
        v.btnMoins.visibility = if (pouces) View.VISIBLE else View.GONE
        v.btnAgenda.visibility = if (reglages.actif(Reglages.F_AGENDA)) View.VISIBLE else View.GONE
        // Le pouce levé passe en teal quand la sortie nous plaît
        val couleurPouce = if (reglages.avis(s) == 1) R.color.accent else R.color.muted
        v.btnPlus.setColorFilter(ContextCompat.getColor(ctx, couleurPouce))

        v.itemView.setOnClickListener { ecran.ouvrir(s.url) }
        v.btnAgenda.setOnClickListener { ecran.ajouterAgenda(s) }
        v.btnPlus.setOnClickListener { ecran.pouceLeve(s) }
        v.btnMoins.setOnClickListener { ecran.pouceBaisse(s) }
    }

    /** Ajoute une petite étiquette arrondie dans la rangée de badges. */
    private fun badge(rangee: LinearLayout, texte: String, couleurTexte: Int) {
        val ctx = rangee.context
        val densite = ctx.resources.displayMetrics.density
        val vue = TextView(ctx).apply {
            text = texte
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, couleurTexte))
            setPadding((9 * densite).toInt(), (3 * densite).toInt(), (9 * densite).toInt(), (3 * densite).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 10 * densite
                setColor(ContextCompat.getColor(ctx, R.color.tealSoft))
            }
        }
        val marges = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        marges.marginEnd = (6 * densite).toInt()
        rangee.addView(vue, marges)
    }

    companion object {
        private const val TYPE_JOUR = 0
        private const val TYPE_CARTE = 1

        /** Le nom affiché de chaque catégorie du robot. */
        val NOM_CATEGORIE = mapOf(
            "spectacle" to "Spectacle", "concert" to "Concert", "cinema" to "Cinéma", "expo" to "Expo",
            "fete" to "Fête", "marche" to "Marché · brocante", "atelier" to "Atelier",
            "conference" to "Conférence", "sport" to "Sport", "nature" to "Nature",
        )
    }
}
