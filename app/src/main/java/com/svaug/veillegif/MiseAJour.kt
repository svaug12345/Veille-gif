package com.svaug.veillegif

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * La mise à jour « en un clic » : l'appli télécharge elle-même sa nouvelle version sur GitHub,
 * puis la confie à Android pour l'installer par-dessus l'ancienne (réglages et pouces conservés).
 *
 * Le déroulé :
 *   1. verifier()   compare la version installée à la dernière publiée ;
 *   2. installer()  télécharge l'APK et contrôle son empreinte (fichier complet, non modifié) ;
 *   3. le PackageInstaller d'Android remplace l'appli. Depuis Android 12, une appli a le droit de se
 *      mettre à jour elle-même sans fenêtre de confirmation ; certains téléphones la montrent quand même.
 *
 * L'état est gardé ici, et non dans un écran : le bandeau de l'accueil et la carte des réglages
 * montrent ainsi la même progression, même si on passe de l'un à l'autre.
 */
object MiseAJour {

    /** Une version publiée sur GitHub. `empreinte` : la somme SHA-256 calculée par GitHub. */
    data class Publication(val version: String, val url: String, val taille: Long, val empreinte: String?)

    sealed class Etat {
        object Inconnu : Etat()
        object Recherche : Etat()
        object AJour : Etat()
        data class Disponible(val p: Publication) : Etat()
        data class Telechargement(val p: Publication, val pourcent: Int) : Etat()
        data class Installation(val p: Publication) : Etat()
        /** `p` vaut null si c'est la vérification elle-même qui a échoué. */
        data class Echec(val p: Publication?, val message: String) : Etat()
    }

    private val filPrincipal = Handler(Looper.getMainLooper())
    private val observateurs = mutableListOf<(Etat) -> Unit>()

    var etat: Etat = Etat.Inconnu
        private set

    /** On est parti dans les réglages Android donner l'autorisation : on reprendra au retour. */
    private var attendAutorisation: Publication? = null
    /** Android a affiché sa propre fenêtre « Mettre à jour cette appli ? ». */
    private var confirmationAffichee = false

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

    private fun occupe() = etat is Etat.Recherche || etat is Etat.Telechargement || etat is Etat.Installation

    // ----- 1. Vérifier -----

    fun verifier() {
        if (occupe()) return
        passerA(Etat.Recherche)
        Thread {
            passerA(try {
                val p = Reseau.dernierePublication()
                if (Reseau.comparerVersions(p.version, BuildConfig.VERSION_NAME) > 0) Etat.Disponible(p) else Etat.AJour
            } catch (e: Reseau.Erreur) {
                Etat.Echec(null, e.message ?: "Vérification impossible")
            } catch (e: Exception) {
                Etat.Echec(null, "Pas de connexion à Internet")
            })
        }.start()
    }

    // ----- 2. Télécharger -----

    fun installer(ecran: Activity, p: Publication) {
        if (occupe()) return

        // Android demande, une seule fois, d'autoriser l'appli à installer des fichiers APK
        if (!ecran.packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(ecran)
                .setTitle("Une autorisation à donner")
                .setMessage("Pour se mettre à jour toute seule, « On sort ? » a besoin de ton accord. Active l'interrupteur sur l'écran suivant, puis reviens en arrière. C'est à faire une seule fois.")
                .setNegativeButton("Plus tard", null)
                .setPositiveButton("Continuer") { _, _ ->
                    attendAutorisation = p
                    ecran.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ecran.packageName}")))
                }
                .show()
            return
        }

        val ctx = ecran.applicationContext
        passerA(Etat.Telechargement(p, 0))
        Thread {
            val apk = File(ctx.cacheDir, "mise-a-jour.apk")
            try {
                var dernier = 0
                Reseau.telechargerFichier(p, apk) { pourcent ->
                    if (pourcent != dernier) { dernier = pourcent; passerA(Etat.Telechargement(p, pourcent)) }
                }
                passerA(Etat.Installation(p))
                confier(ctx, apk)
            } catch (e: Reseau.Erreur) {
                passerA(Etat.Echec(p, e.message ?: "Téléchargement impossible"))
            } catch (e: Exception) {
                passerA(Etat.Echec(p, "La mise à jour s'est interrompue. Vérifie la connexion."))
            } finally {
                apk.delete()   // Android en a fait sa propre copie
            }
        }.start()
    }

    // ----- 3. Confier le fichier à Android -----

    private fun confier(ctx: Context, apk: File) {
        val installateur = ctx.packageManager.packageInstaller
        // On jette les essais précédents restés en plan
        installateur.mySessions.forEach { runCatching { installateur.abandonSession(it.sessionId) } }

        val options = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        options.setAppPackageName(ctx.packageName)
        options.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            options.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }

        val numero = installateur.createSession(options)
        installateur.openSession(numero).use { session ->
            session.openWrite("on-sort.apk", 0, apk.length()).use { sortie ->
                apk.inputStream().use { it.copyTo(sortie) }
                session.fsync(sortie)
            }
            // Android donnera le résultat au RecepteurMiseAJour. « MUTABLE » : il doit pouvoir y écrire ce résultat.
            val modifiable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val retour = PendingIntent.getBroadcast(
                ctx, numero, Intent(ctx, RecepteurMiseAJour::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or modifiable,
            )
            session.commit(retour.intentSender)
        }
    }

    /** La réponse d'Android. En cas de succès, l'appli est déjà fermée et remplacée : rien à faire ici. */
    fun resultat(ctx: Context, reponse: Intent) {
        val p = (etat as? Etat.Installation)?.p
        when (reponse.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Ce téléphone veut une confirmation : on affiche la fenêtre fournie par Android
                @Suppress("DEPRECATION")
                val fenetre = reponse.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirmationAffichee = true
                ctx.startActivity(fenetre.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> passerA(if (p != null) Etat.Disponible(p) else Etat.Inconnu)
            PackageInstaller.STATUS_FAILURE_STORAGE -> passerA(Etat.Echec(p, "Il n'y a plus assez de place sur le téléphone."))
            else -> passerA(Etat.Echec(p, "Android a refusé l'installation : ${reponse.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "raison inconnue"}"))
        }
    }

    /** Appelé à chaque retour dans l'appli. */
    fun reprendre(ecran: Activity) {
        // Retour des réglages Android : si l'autorisation est donnée, on enchaîne sans redemander
        attendAutorisation?.let { p ->
            attendAutorisation = null
            if (ecran.packageManager.canRequestPackageInstalls()) installer(ecran, p)
        }
        // Fenêtre d'Android fermée sans réponse : on remontre le bouton au lieu de rester bloqué
        if (confirmationAffichee) {
            confirmationAffichee = false
            filPrincipal.postDelayed({ (etat as? Etat.Installation)?.let { passerA(Etat.Disponible(it.p)) } }, 4000)
        }
    }
}

/** Reçoit d'Android le résultat de l'installation (déclaré dans AndroidManifest.xml). */
class RecepteurMiseAJour : BroadcastReceiver() {
    override fun onReceive(ctx: Context, reponse: Intent) {
        if (reponse.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // La nouvelle version vient d'être installée : on tente de la rouvrir.
            // Android peut l'interdire (une appli fermée n'ouvre pas d'écran) ; dans ce cas il ne se passe rien.
            runCatching {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else {
            MiseAJour.resultat(ctx, reponse)
        }
    }
}
