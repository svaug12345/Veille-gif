package com.svaug.veillegif

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Dictée : ouvre la reconnaissance vocale de Google (la petite fenêtre « Parlez maintenant »)
 * et renvoie le texte compris. Pas besoin d'autorisation micro : c'est l'appli Google qui écoute.
 * À créer comme propriété de l'écran (l'enregistrement doit se faire avant son affichage).
 */
class Dictee(private val activite: ComponentActivity) {

    private var retour: ((String) -> Unit)? = null

    private val lanceur = activite.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val texte = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!texte.isNullOrBlank()) retour?.invoke(texte)
    }

    fun ecouter(invite: String, surTexte: (String) -> Unit) {
        retour = surTexte
        val demande = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, invite)
        try {
            lanceur.launch(demande)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activite, "Reconnaissance vocale indisponible sur ce téléphone", Toast.LENGTH_LONG).show()
        }
    }
}
