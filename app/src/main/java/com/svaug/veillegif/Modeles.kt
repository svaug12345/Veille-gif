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
    val lieu: String?,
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

/** Les trois périodes proposées en haut de l'écran. */
enum class Periode(val titre: String) {
    WEEKEND("Ce week-end"),
    SEMAINE("7 jours"),
    PLUS_TARD("À réserver"),
}

/** Les trois choix de public. */
enum class Public(val titre: String) {
    TOUS("Tout"),
    FAMILLE("En famille"),
    A_DEUX("À deux"),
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

    /** « 13 déc. » */
    fun court(jour: LocalDate): String = JOUR_COURT.format(jour)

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
        Periode.PLUS_TARD -> aujourdhui.plusDays(7) to aujourdhui.plusDays(120)
    }
}
