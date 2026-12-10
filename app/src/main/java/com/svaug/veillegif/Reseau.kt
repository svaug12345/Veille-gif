package com.svaug.veillegif

import android.app.Activity
import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Tout ce qui passe par Internet :
 *  - le fichier des sorties, écrit chaque nuit par le robot dans le dépôt GitHub ;
 *  - l'API Claude, pour le bouton ✨ ;
 *  - la dernière version publiée de l'appli, et son téléchargement (voir MiseAJour.kt).
 * ⚠️ Ces fonctions bloquent le temps de la réponse : toujours les appeler via enArrierePlan().
 */
object Reseau {

    const val DEPOT = "svaug12345/Veille-gif"
    private const val URL_SORTIES = "https://raw.githubusercontent.com/$DEPOT/main/data/evenements.json"
    private const val URL_VERSION = "https://api.github.com/repos/$DEPOT/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)   // une réponse de l'IA peut prendre du temps
        .build()

    /** Erreur à montrer telle quelle à l'utilisateur. */
    class Erreur(message: String) : IOException(message)

    private fun telecharger(url: String): String {
        val requete = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(requete).execute().use { r ->
            if (!r.isSuccessful) throw Erreur("Le serveur répond ${r.code}")
            return r.body?.string() ?: throw Erreur("Réponse vide")
        }
    }

    // ---------------------------------------------------------------------------------
    // Les sorties
    // ---------------------------------------------------------------------------------

    private fun copieLocale(ctx: Context) = File(ctx.filesDir, "evenements.json")

    /** Transforme le texte JSON du robot en objets Kotlin. */
    fun lire(json: String): Veille {
        val racine = JSONObject(json)
        val sorties = racine.optJSONArray("sorties") ?: JSONArray()
        val sources = racine.optJSONArray("sources") ?: JSONArray()
        return Veille(
            jour = racine.texte("jour"),
            sorties = (0 until sorties.length()).mapNotNull { Sortie.depuisJson(sorties.getJSONObject(it)) },
            sources = (0 until sources.length()).map { i ->
                val s = sources.getJSONObject(i)
                EtatSource(s.texte("nom") ?: "?", s.texte("etat") ?: "?", s.optInt("nb", 0), s.texte("message") ?: "")
            },
        )
    }

    /** La dernière liste enregistrée sur le téléphone (affichage immédiat, même sans réseau). */
    fun enMemoire(ctx: Context): Veille? = try {
        copieLocale(ctx).takeIf { it.exists() }?.readText()?.let { lire(it) }
    } catch (e: Exception) { null }

    /** Télécharge la liste à jour et la garde en mémoire. */
    fun actualiser(ctx: Context): Veille {
        val json = telecharger(URL_SORTIES)
        val veille = lire(json)             // si le fichier est illisible, on s'arrête AVANT d'écraser la copie
        copieLocale(ctx).writeText(json)
        return veille
    }

    // ---------------------------------------------------------------------------------
    // Mises à jour de l'appli
    // ---------------------------------------------------------------------------------

    /** La dernière version publiée sur GitHub, avec l'adresse de son fichier APK. */
    fun dernierePublication(): MiseAJour.Publication {
        val json = JSONObject(telecharger(URL_VERSION))
        val version = json.getString("tag_name").removePrefix("v")
        val fichiers = json.getJSONArray("assets")
        val apk = (0 until fichiers.length()).map { fichiers.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk") }
            ?: throw Erreur("La version $version est en cours de publication. Réessaie dans une minute.")
        return MiseAJour.Publication(
            version = version,
            url = apk.getString("browser_download_url"),
            taille = apk.getLong("size"),
            empreinte = apk.texte("digest")?.removePrefix("sha256:"),
        )
    }

    /**
     * Télécharge l'APK dans `cible` en annonçant le pourcentage, puis contrôle son empreinte SHA-256 :
     * si un seul octet diffère du fichier publié, l'empreinte change et on refuse le fichier.
     */
    fun telechargerFichier(p: MiseAJour.Publication, cible: File, avancement: (Int) -> Unit) {
        val calcul = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(p.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw Erreur("Le serveur répond ${r.code}")
            val arrivee = r.body?.byteStream() ?: throw Erreur("Réponse vide")
            cible.outputStream().use { sortie ->
                val morceau = ByteArray(64 * 1024)
                var recu = 0L
                while (true) {
                    val n = arrivee.read(morceau)
                    if (n < 0) break
                    sortie.write(morceau, 0, n)
                    calcul.update(morceau, 0, n)
                    recu += n
                    if (p.taille > 0) avancement((recu * 100 / p.taille).toInt().coerceAtMost(100))
                }
            }
        }
        val obtenue = calcul.digest().joinToString("") { "%02x".format(it) }
        if (p.empreinte != null && !obtenue.equals(p.empreinte, ignoreCase = true)) throw Erreur("Le fichier reçu est abîmé. Réessaie.")
    }

    /**
     * Compare deux versions nombre par nombre ("1.10.0" est plus récente que "1.9.0",
     * alors qu'en comparant du texte ce serait l'inverse). Renvoie > 0 si a est plus récente que b.
     */
    fun comparerVersions(a: String, b: String): Int {
        val x = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    // ---------------------------------------------------------------------------------
    // IA (API Claude, avec la clé personnelle saisie dans les réglages)
    // ---------------------------------------------------------------------------------

    /** Envoie une question à Claude et renvoie le texte de sa réponse. */
    fun demanderIa(reglages: Reglages, question: String, maxTokens: Int = 1500): String {
        val cle = reglages.cleClaude
        if (cle.isBlank()) throw Erreur("Ajoute ta clé API Claude dans les réglages (roue dentée).")

        val corps = JSONObject()
            .put("model", reglages.modeleClaude)
            .put("max_tokens", maxTokens)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", question)))

        val requete = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", cle)
            .header("anthropic-version", "2023-06-01")
            .post(corps.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(requete).execute().use { r ->
            val texte = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                // L'API explique l'erreur dans { "error": { "message": "…" } }
                val detail = try { JSONObject(texte).getJSONObject("error").getString("message") } catch (e: Exception) { texte.take(200) }
                throw Erreur("IA (${r.code}) : $detail")
            }
            // La réponse est une liste de blocs ; on garde ceux qui contiennent du texte
            val blocs = JSONObject(texte).getJSONArray("content")
            return (0 until blocs.length()).map { blocs.getJSONObject(it) }
                .filter { it.optString("type") == "text" }
                .joinToString("") { it.getString("text") }
                .trim()
        }
    }

    // ---------------------------------------------------------------------------------

    /**
     * Lance un travail en arrière-plan, puis revient sur l'écran avec le résultat (ou l'erreur).
     * Android interdit le réseau sur le « fil principal » (celui qui dessine l'écran) :
     * sans ça, l'appli se figerait pendant le téléchargement.
     */
    fun <T> enArrierePlan(activite: Activity, travail: () -> T, fini: (Result<T>) -> Unit) {
        Thread {
            val resultat = runCatching(travail)
            activite.runOnUiThread { if (!activite.isFinishing && !activite.isDestroyed) fini(resultat) }
        }.start()
    }
}
