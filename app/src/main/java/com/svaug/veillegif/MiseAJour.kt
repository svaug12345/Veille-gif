package com.svaug.veillegif

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Sait s'il existe une version plus récente de l'appli sur GitHub.
 *
 * L'appli ne s'installe PAS elle-même : la version 0.3.0 le faisait, et Google Play Protect l'a bloquée
 * (télécharger puis installer des APK est aussi ce que font les applis malveillantes).
 * Le bouton « Mettre à jour » ouvre donc le fichier APK dans le navigateur, et c'est Android qui l'installe.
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
        data class Echec(val message: String) : Etat()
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
        if (etat is Etat.Recherche) return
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
}
