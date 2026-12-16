package com.svaug.veillegif

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Une sortie, telle qu'elle est écrite par le robot dans data/evenements.json.
 * Les champs suivis d'un « ? » peuvent être absents (null) : le robot ne les invente jamais.
 */
data class Sortie(
    val id: String,
    val titre: String,
    val debut: LocalDate,
    val fin: LocalDate,
    val heure: String?,        // "20:30" ou null
    val lieu: String?,         // nom de la salle (« Théâtre de la Chouette »)
    val adresse: String?,      // la rue, si on la connaît
    val ville: String,
    val categorie: String,     // spectacle, concert, fete, marche…
    val publicVise: String,    // "famille", "adultes" ou "tous"
    val ageMin: Int?,
    val gratuit: Boolean?,
    val prix: String?,
    val resume: String?,
    val url: String?,
    val sourceId: String,
    val sourceNom: String,
    val voitureMin: Int?,      // temps de voiture estimé depuis Gif (null = inconnu)
    val rerMin: Int?,          // temps de RER estimé depuis la gare de Gif (null = pas de gare proche)
    val autresDates: Int?,     // nombre d'autres jours prévus plus tard (atelier qui revient chaque mois…)
    val image: String?,        // adresse de l'image de la sortie (affiche, photo), si la source en donne une
    val paris: Boolean,        // true = sortie de la rubrique « Paris »
    val complet: Boolean,      // true = la source annonce que c'est complet
    val pageAgenda: Boolean,   // true = « url » est la page d'agenda générale, pas une fiche propre à la sortie
    val lat: Double?,          // position du lieu, pour la carte (null = inconnue)
    val lon: Double?,
) {
    /** Durée en jours (0 = sur une seule journée). */
    val dureeJours: Long get() = ChronoUnit.DAYS.between(debut, fin)

    /** Une expo ou un événement de plus de 3 semaines : on le range à part (« Toujours en cours »). */
    val estLongue: Boolean get() = dureeJours > 21

    companion object {
        /** Lit une sortie dans le JSON ; renvoie null si une information indispensable manque. */
        fun depuisJson(o: JSONObject): Sortie? = try {
            val debut = LocalDate.parse(o.getString("debut"))
            Sortie(
                id = o.getString("id"),
                titre = o.getString("titre"),
                debut = debut,
                fin = o.texte("fin")?.let { LocalDate.parse(it) } ?: debut,
                heure = o.texte("heure"),
                lieu = o.texte("lieu"),
                adresse = o.texte("adresse"),
                ville = o.texte("ville") ?: "",
                categorie = o.texte("categorie") ?: "autre",
                publicVise = o.texte("public") ?: "tous",
                ageMin = o.entier("ageMin"),
                gratuit = if (o.isNull("gratuit")) null else o.optBoolean("gratuit"),
                prix = o.texte("prix"),
                resume = o.texte("resume"),
                url = o.texte("url"),
                sourceId = o.texte("source") ?: "",
                sourceNom = o.texte("sourceNom") ?: "",
                voitureMin = o.entier("voitureMin"),
                rerMin = o.entier("rerMin"),
                autresDates = o.entier("autresDates"),
                image = o.texte("image"),
                paris = o.texte("zone") == "paris",
                complet = o.optBoolean("complet", false),
                pageAgenda = o.optBoolean("pageAgenda", false),
                lat = if (o.isNull("lat")) null else o.optDouble("lat"),
                lon = if (o.isNull("lon")) null else o.optDouble("lon"),
            )
        } catch (e: Exception) {
            null   // une ligne abîmée ne doit pas empêcher d'afficher les autres
        }
    }
}

// ---------------------------------------------------------------------------------------
// Petites aides pour lire le JSON : en JSON, une valeur peut être « null », et la
// bibliothèque d'Android renverrait alors le texte "null" si on ne faisait pas attention.
// ---------------------------------------------------------------------------------------

/** Le texte d'un champ, ou null s'il est absent, vide ou « null ». */
fun JSONObject.texte(cle: String): String? =
    if (isNull(cle)) null else optString(cle).trim().takeIf { it.isNotEmpty() }

/** Le nombre entier d'un champ, ou null s'il est absent. */
fun JSONObject.entier(cle: String): Int? =
    if (isNull(cle)) null else optInt(cle)

/** L'état de chaque source lors de la dernière collecte (affiché dans les réglages). */
data class EtatSource(val nom: String, val etat: String, val nb: Int, val message: String)

/** Tout le contenu du fichier téléchargé. */
data class Veille(
    val jour: String?,                 // date de la dernière collecte, "2026-12-10"
    val sorties: List<Sortie>,
    val sources: List<EtatSource>,
)

/** Les rubriques proposées en haut de l'écran. */
enum class Periode(val titre: String) {
    WEEKEND("Ce week-end"),
    JOURS("Tous les jours"),   // chaque jour à venir, semaine comprise, sur trois mois
    SEMAINE("7 jours"),
    PLUS_TARD("À réserver"),
    PARIS("Paris"),           // spectacles et sorties enfants à Paris, sans filtre de trajet
    ENVIES("♥ Ça nous tente"), // les sorties qui ont reçu un pouce levé
    LIEUX("Par lieu"),         // les salles et lieux, avec leur nombre de sorties, à déplier
}

/** Outils de dates, en français. */
object Dates {
    private val FR = Locale.FRENCH
    private val JOUR_LONG = DateTimeFormatter.ofPattern("EEEE d MMMM", FR)
    private val JOUR_COURT = DateTimeFormatter.ofPattern("d MMM", FR)

    /** « Samedi 12 décembre » (avec « Aujourd'hui » et « Demain » pour les deux premiers jours). */
    fun titreJour(jour: LocalDate, aujourdhui: LocalDate): String {
        val texte = JOUR_LONG.format(jour).replaceFirstChar { it.uppercase(FR) }
        return when (jour) {
            aujourdhui -> "Aujourd'hui · $texte"
            aujourdhui.plusDays(1) -> "Demain · $texte"
            else -> texte
        }
    }

    /**
     * La plus tardive de deux dates.
     * (On n'utilise pas maxOf() : en Kotlin il rendrait un type de date plus général que LocalDate,
     * et le compilateur refuserait ensuite de s'en servir comme d'une date ordinaire.)
     */
    fun plusTardif(a: LocalDate, b: LocalDate): LocalDate = if (a.isAfter(b)) a else b

    private val SEMAINE = DateTimeFormatter.ofPattern("EEEE", FR)
    private val MOIS = DateTimeFormatter.ofPattern("MMMM", FR)

    /** « samedi » (ou « Aujourd'hui », « Demain »). */
    fun jourSemaine(jour: LocalDate, aujourdhui: LocalDate): String = when (jour) {
        aujourdhui -> "Aujourd'hui"
        aujourdhui.plusDays(1) -> "Demain"
        else -> SEMAINE.format(jour).replaceFirstChar { it.uppercase(FR) }
    }

    /** « décembre » */
    fun mois(jour: LocalDate): String = MOIS.format(jour)

    /** « 13 déc. » */
    fun court(jour: LocalDate): String = JOUR_COURT.format(jour)

    /** « Aujourd'hui », « Demain », sinon « Sam. 12 déc. » — pour les cartes qui portent leur date. */
    fun titreJourCourt(jour: LocalDate, aujourdhui: LocalDate): String = when (jour) {
        aujourdhui -> "Aujourd'hui"
        aujourdhui.plusDays(1) -> "Demain"
        else -> DateTimeFormatter.ofPattern("EEE d MMM", FR).format(jour).replaceFirstChar { it.uppercase() }
    }

    /** « 20:30 » → « 20 h 30 », « 14:00 » → « 14 h » */
    fun heure(h: String): String {
        val (hh, mm) = h.split(":").let { it[0].toIntOrNull() to it.getOrNull(1) }
        return if (hh == null) h else if (mm == null || mm == "00") "$hh h" else "$hh h $mm"
    }

    /**
     * Les bornes [premier jour, dernier jour] d'une période, à partir d'aujourd'hui.
     * - Ce week-end : du vendredi au dimanche de la semaine en cours (ou ce qu'il en reste) ;
     * - 7 jours : d'aujourd'hui à dans 6 jours ;
     * - À réserver : de dans 7 jours à dans 4 mois.
     */
    fun bornes(periode: Periode, aujourdhui: LocalDate): Pair<LocalDate, LocalDate> = when (periode) {
        Periode.WEEKEND -> {
            // Lundi = 1 … dimanche = 7. On recule ou on avance jusqu'au vendredi de cette semaine.
            val vendredi = aujourdhui.plusDays((DayOfWeek.FRIDAY.value - aujourdhui.dayOfWeek.value).toLong())
            val dimanche = vendredi.plusDays(2)
            plusTardif(vendredi, aujourdhui) to dimanche
        }
        Periode.SEMAINE -> aujourdhui to aujourdhui.plusDays(6)
        Periode.JOURS -> aujourdhui to aujourdhui.plusDays(90)
        Periode.PLUS_TARD -> aujourdhui.plusDays(7) to aujourdhui.plusDays(120)
        // Paris et « Ça nous tente » : tout ce qui est à venir
        Periode.PARIS, Periode.ENVIES, Periode.LIEUX -> aujourdhui to aujourdhui.plusDays(120)
    }
}

/**
 * Comparaison de mots « à plat » : sans accents, sans majuscules, tirets et apostrophes remplacés par des espaces.
 * Ainsi « Vide-greniers », « VIDE GRENIER » et « vide grenier » se reconnaissent.
 */
object Mots {
    fun aPlat(texte: String): String =
        java.text.Normalizer.normalize(texte, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")           // enlève les accents
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    /**
     * true si `texte` (déjà à plat) contient le mot `mot`, au singulier comme au pluriel :
     * « brocante » attrape aussi « brocantes », « vide grenier » attrape « vide greniers ».
     */
    fun contient(texte: String, mot: String): Boolean {
        val m = aPlat(mot)
        if (m.isEmpty()) return false
        return Regex("\\b" + Regex.escape(m).removeSuffix("s") + "s?\\b").containsMatchIn(texte)
    }

    /** Petits mots sans intérêt pour un filtre. */
    private val VIDES = setOf("avec", "pour", "dans", "chez", "sous", "entre", "des", "les", "une", "aux", "sur", "par",
        "la", "le", "du", "de", "et", "en", "au", "noel", "fete", "grand", "grande", "petit", "petite", "edition", "saison",
        "2026", "2027", "spectacle", "soiree", "journee")

    /** Les mots d'un titre qui pourraient servir de filtre (« Vide-greniers de Bures » → « vide greniers », « bures »). */
    fun candidats(titre: String): List<String> {
        val liste = mutableListOf<String>()
        // Les expressions composées connues passent en premier, en un seul morceau (accents gardés pour l'affichage)
        Regex("vide[- ]?greniers?|foire à tout|bourses? aux \\w+|marché de noël", RegexOption.IGNORE_CASE).find(titre)?.let { liste += it.value.lowercase() }
        titre.lowercase().split(Regex("[^\\p{L}0-9]+"))
            .filter { it.length >= 5 && aPlat(it) !in VIDES && it.none(Char::isDigit) }
            .forEach { mot -> if (liste.none { aPlat(it).contains(aPlat(mot)) }) liste += mot }
        return liste.distinct().take(4)
    }
}
