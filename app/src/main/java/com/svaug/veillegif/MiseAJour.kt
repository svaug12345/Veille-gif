package com.svaug.veillegif

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Mise à jour depuis GitHub, comme dans Nanoune AI :
 *   1. verifier()  compare la version installée à la dernière publiée ;
 *   2. installer() télécharge l'APK DANS l'appli (avec une barre de progression)…
 *   3. … puis ouvre la fenêtre d'installation d'Android, où il reste à toucher « Mettre à jour ».
 *
 * Pourquoi pas plus automatique ? La 0.3.0 s'installait SANS confirmation (droit « mise à jour sans action
 * de l'utilisateur ») : Google Play Protect l'a bloquée. Ici c'est Android qui demande, comme pour Nanoune AI.
 *
 * L'état est gardé ici, et non dans un écran : l'accueil et les réglages montrent ainsi la même chose.
 */
object MiseAJour {

    /** Une version publiée sur GitHub, et l'adresse de son fichier APK. */
    data class Publication(val version: String, val url: String, val taille: Long)

    sealed class Etat {
        object Inconnu : Etat()
        object Recherche : Etat()
        object AJour : Etat()
        data class Disponible(val p: Publication) : Etat()
        data class Telechargement(val p: Publication, val pourcent: Int) : Etat()
        /** `p` non nul : le téléchargement a échoué, on peut réessayer directement. */
        data class Echec(val message: String, val p: Publication? = null) : Etat()
    }

    private val filPrincipal = Handler(Looper.getMainLooper())
    private val observateurs = mutableListOf<(Etat) -> Unit>()

    var etat: Etat = Etat.Inconnu
        private set

    // ----- Les vues s'abonnent pour être prévenues à chaque changement -----

    fun observer(o: (Etat) -> Unit) { observateurs += o; o(etat) }
    fun retirer(o: (Etat) -> Unit) { observateurs -= o }

    /** Change l'état, toujours depuis le fil principal (le seul qui a le droit de toucher à l'écran). */
    private fun passerA(nouveau: Etat) {
        filPrincipal.post {
            etat = nouveau
            observateurs.toList().forEach { it(nouveau) }
        }
    }

    /**
     * true si l'appli a été installée par le Play Store : c'est alors lui qui la met à jour,
     * et la version GitHub (signée avec une autre clé) ne pourrait de toute façon pas la remplacer.
     */
    fun parLePlayStore(ctx: Context): Boolean = try {
        val installeur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
        }
        installeur == "com.android.vending"
    } catch (e: Exception) { false }

    /** Compare la version installée à la dernière publiée. */
    fun verifier() {
        if (etat is Etat.Recherche || etat is Etat.Telechargement) return
        passerA(Etat.Recherche)
        Thread {
            passerA(try {
                val p = Reseau.dernierePublication()
                if (Reseau.comparerVersions(p.version, BuildConfig.VERSION_NAME) > 0) Etat.Disponible(p) else Etat.AJour
            } catch (e: Reseau.Erreur) {
                Etat.Echec(e.message ?: "Vérification impossible")
            } catch (e: Exception) {
                Etat.Echec("Pas de connexion à Internet")
            })
        }.start()
    }

    /** Télécharge la nouvelle version puis ouvre l'installateur d'Android. */
    fun installer(ecran: Activity, p: Publication) {
        if (etat is Etat.Telechargement) return
        val ctx = ecran.applicationContext
        passerA(Etat.Telechargement(p, 0))
        Thread {
            try {
                val dossier = File(ctx.cacheDir, "maj").apply { mkdirs() }
                dossier.listFiles()?.forEach { it.delete() }      // on jette les anciens fichiers
                val apk = File(dossier, "on-sort-${p.version}.apk")
                var dernier = -1
                Reseau.telechargerFichier(p.url, p.taille, apk) { pourcent ->
                    if (pourcent != dernier) { dernier = pourcent; passerA(Etat.Telechargement(p, pourcent)) }
                }
                // FileProvider donne à l'installateur une adresse « content:// » vers notre fichier, avec le droit
                // de le lire (une adresse de fichier brute est refusée par Android depuis la version 7).
                val adresse = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fichiers", apk)
                val ouvrir = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(adresse, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                filPrincipal.post { ecran.startActivity(ouvrir) }
                passerA(Etat.Disponible(p))      // si on annule l'installation, le bouton reste là
            } catch (e: Exception) {
                passerA(Etat.Echec(if (e is Reseau.Erreur) e.message ?: "Téléchargement impossible" else "Le téléchargement s'est interrompu. Vérifie la connexion.", p))
            }
        }.start()
    }
}
