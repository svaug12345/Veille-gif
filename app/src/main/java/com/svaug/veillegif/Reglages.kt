package com.svaug.veillegif

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Tout ce que l'appli retient sur le téléphone (rien n'est envoyé ailleurs) :
 *  - les limites de trajet choisies avec les curseurs ;
 *  - la clé de l'API Claude pour le bouton ✨ ;
 *  - les avis donnés avec les pouces, et les « goûts » qu'on en déduit.
 */
class Reglages(ctx: Context) {

    private val prefs: SharedPreferences = ctx.getSharedPreferences("veillegif", Context.MODE_PRIVATE)

    // ----- Filtre de trajet -----

    /** Temps de voiture maximum, en minutes. */
    var voitureMax: Int
        get() = prefs.getInt("voitureMax", 30)
        set(v) = prefs.edit().putInt("voitureMax", v).apply()

    /** Temps de RER maximum, en minutes (0 = on ne compte pas le RER). */
    var rerMax: Int
        get() = prefs.getInt("rerMax", 20)
        set(v) = prefs.edit().putInt("rerMax", v).apply()

    /** Montrer aussi les sorties dont on ne connaît pas le temps de trajet. */
    var avecTrajetInconnu: Boolean
        get() = prefs.getBoolean("avecTrajetInconnu", true)
        set(v) = prefs.edit().putBoolean("avecTrajetInconnu", v).apply()

    // ----- Autres filtres (fenêtre « Filtrer ») -----

    /** Ne montrer que les sorties gratuites. */
    var gratuitSeul: Boolean
        get() = prefs.getBoolean("gratuitSeul", false)
        set(v) = prefs.edit().putBoolean("gratuitSeul", v).apply()

    /** Cacher les sorties annoncées complètes. */
    var masquerComplets: Boolean
        get() = prefs.getBoolean("masquerComplets", false)
        set(v) = prefs.edit().putBoolean("masquerComplets", v).apply()

    /** Les catégories décochées dans le filtre (vide = on montre tout). */
    var categoriesMasquees: Set<String>
        get() = prefs.getStringSet("categoriesMasquees", emptySet()) ?: emptySet()
        set(v) = prefs.edit().putStringSet("categoriesMasquees", v).apply()

    /** Nombre de filtres actifs en plus du trajet (pour l'afficher sur le bouton). */
    fun filtresEnPlus(): Int = categoriesMasquees.size + (if (gratuitSeul) 1 else 0) + (if (masquerComplets) 1 else 0)

    // ----- IA -----

    var cleClaude: String
        get() = prefs.getString("cleClaude", "") ?: ""
        set(v) = prefs.edit().putString("cleClaude", v.trim()).apply()

    var modeleClaude: String
        get() = prefs.getString("modeleClaude", "")?.ifBlank { MODELE_PAR_DEFAUT } ?: MODELE_PAR_DEFAUT
        set(v) = prefs.edit().putString("modeleClaude", v.trim()).apply()

    /** Pour qui on cherche (« deux parents et trois enfants de 7 à 14 ans ») : donné à l'IA. */
    var profil: String
        get() = prefs.getString("profil", "") ?: ""
        set(v) = prefs.edit().putString("profil", v.trim()).apply()

    // ----- Pouces et goûts -----
    // avis  : { "identifiant de sortie": 1 ou -1 }
    // gouts : { "cat:concert": 2, "ville:orsay": -1, "src:mjc-cyrano": 3, "pub:famille": 1 }
    // Chaque pouce ajoute (ou retire) un point à la catégorie, la ville, la source et le public
    // de la sortie : c'est ce qui fait « remonter ce qui nous ressemble ».

    private fun lireObjet(cle: String) = try { JSONObject(prefs.getString(cle, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    // Lus une seule fois puis gardés en mémoire : la liste interroge ces deux objets pour chaque carte
    private var mesAvis = lireObjet("avis")
    private var mesGouts = lireObjet("gouts")

    /** 1 = pouce levé, -1 = pouce baissé, 0 = pas d'avis. */
    fun avis(s: Sortie): Int = mesAvis.optInt(s.id, 0)

    /** Les « étiquettes » d'une sortie sur lesquelles portent les goûts. */
    private fun etiquettes(s: Sortie) = listOf(
        "cat:${s.categorie}",
        "ville:${s.ville.lowercase()}",
        "src:${s.sourceId}",
        "pub:${s.publicVise}",
    )

    /**
     * Enregistre un pouce. Toucher une deuxième fois le même pouce annule l'avis.
     * Renvoie le nouvel avis (1, -1 ou 0).
     */
    fun donnerAvis(s: Sortie, pouce: Int): Int {
        val ancien = mesAvis.optInt(s.id, 0)
        val nouveau = if (ancien == pouce) 0 else pouce
        // On retire l'effet de l'ancien avis puis on ajoute celui du nouveau
        for (e in etiquettes(s)) mesGouts.put(e, mesGouts.optInt(e, 0) - ancien + nouveau)
        if (nouveau == 0) mesAvis.remove(s.id) else mesAvis.put(s.id, nouveau)
        prefs.edit().putString("avis", mesAvis.toString()).putString("gouts", mesGouts.toString()).apply()
        return nouveau
    }

    /**
     * Note d'une sortie d'après les goûts : la somme des points de ses étiquettes,
     * bornée pour qu'une seule étiquette très aimée n'écrase pas tout.
     * Une sortie avec un pouce levé passe toujours devant.
     */
    fun note(s: Sortie): Int {
        val base = etiquettes(s).sumOf { mesGouts.optInt(it, 0).coerceIn(-3, 3) }
        return base + avis(s) * 100
    }

    /** Efface les pouces et les goûts (bouton dans les réglages). */
    fun oublierAvis() {
        mesAvis = JSONObject()
        mesGouts = JSONObject()
        prefs.edit().remove("avis").remove("gouts").apply()
    }

    /** Nombre d'avis donnés. */
    fun nombreAvis(): Int = mesAvis.length()

    // ----- Administration : fonctions qu'on peut activer ou désactiver -----

    /** true si la fonction est activée (toutes le sont au départ). Voir la liste FONCTIONS plus bas. */
    fun actif(fonction: String): Boolean = prefs.getBoolean("fonction_$fonction", true)

    fun activer(fonction: String, oui: Boolean) = prefs.edit().putBoolean("fonction_$fonction", oui).apply()

    companion object {
        const val MODELE_PAR_DEFAUT = "claude-sonnet-5-5"

        // Les fonctions réglables dans « Administration » : identifiant → libellé affiché
        const val F_IA = "ia"
        const val F_SIGNALER = "signaler"
        const val F_POUCES = "pouces"
        const val F_AGENDA = "agenda"
        const val F_PARTAGE = "partage"
        const val F_AFFICHE = "affiche"
        const val F_PARIS = "paris"
        const val F_CARTE = "carte"
        const val F_EN_COURS = "enCours"
        const val F_MAJ_AUTO = "majAuto"
        val FONCTIONS = listOf(
            F_IA to "Bouton ✨ : demander une idée à l'IA",
            F_SIGNALER to "Bouton « J'ai vu passer quelque chose »",
            F_POUCES to "Pouces : classer selon nos goûts",
            F_AGENDA to "Bouton « Ajouter à l'agenda »",
            F_PARTAGE to "Bouton « Partager » (WhatsApp, SMS…)",
            F_AFFICHE to "Grande carte « À l'affiche » en haut de la liste",
            F_PARIS to "Rubrique Paris",
            F_CARTE to "Bouton « Voir sur la carte »",
            F_EN_COURS to "Rubrique « Toujours en cours » (expos longues)",
            F_MAJ_AUTO to "Prévenir quand une mise à jour existe",
        )
    }
}
