/*
 * Volley Scorer — comptage de points de volley-ball
 * Copyright (C) 2026 BlackyFox
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package fr.volley.scorer

import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Pont expose a la page sous le nom "Android".
 *
 * Toutes ces methodes sont appelees depuis un thread de la WebView, pas depuis
 * le thread UI : tout ce qui touche a l'ecran passe par runOnUiThread.
 */
class Bridge(private val activity: MainActivity, private val store: Storage) {

    @JavascriptInterface
    fun isNative(): Boolean = true

    /* Le versionName seul ne distingue pas deux builds : il reste fige entre
       deux publications. Le versionCode, lui, est unique par build. */
    @JavascriptInterface
    fun appVersion(): String = BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"

    // ---------------- matchs ----------------

    @JavascriptInterface
    fun listMatches(): String = store.list()

    @JavascriptInterface
    fun loadMatch(id: String): String = store.load(id)

    @JavascriptInterface
    fun saveMatch(id: String, json: String, meta: String): Boolean {
        if (json.length > MAX_MATCH_CHARS || meta.length > MAX_META_CHARS) return false
        return store.save(id, json, meta)
    }

    @JavascriptInterface
    fun deleteMatch(id: String): Boolean = store.delete(id)

    @JavascriptInterface
    fun usedBytes(): String = store.usedBytes().toString()

    // ---------------- partage & fichiers ----------------

    /**
     * payload : [{"name":"volley.csv","content":"..."} , ...]
     * Les fichiers sont ecrits dans cacheDir/exports puis passes au selecteur
     * Android via FileProvider. Rien ne quitte l'appareil sans cette action.
     */
    @JavascriptInterface
    fun shareFiles(payload: String, subject: String) {
        try {
            if (payload.length > MAX_EXPORT_CHARS) {
                toast("Export trop volumineux")
                return
            }
            val arr = JSONArray(payload)
            if (arr.length() == 0) return

            val outDir = File(activity.cacheDir, "exports")
            if (!outDir.exists()) outDir.mkdirs()
            // Nettoyage differe (15 min) : evite de supprimer un fichier pendant
            // qu'une appli tierce (Drive, mail...) finit de lire l'URI precedent.
            val cutoff = System.currentTimeMillis() - 15 * 60 * 1000L
            outDir.listFiles()?.forEach { old ->
                if (old.lastModified() < cutoff) old.delete()
            }

            val uris = ArrayList<Uri>()
            val usedNames = HashSet<String>()
            val authority = activity.packageName + ".fileprovider"
            val count = minOf(arr.length(), MAX_SHARE_FILES)
            for (i in 0 until count) {
                val o = arr.getJSONObject(i)
                var name = sanitize(o.optString("name", "export-$i.txt"))
                if (!usedNames.add(name)) {
                    val dot = name.lastIndexOf('.')
                    name = if (dot > 0) "${name.substring(0, dot)}-$i${name.substring(dot)}" else "$name-$i"
                    usedNames.add(name)
                }
                val f = File(outDir, name)
                f.writeText(o.optString("content", ""), Charsets.UTF_8)
                uris.add(FileProvider.getUriForFile(activity, authority, f))
            }

            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "*/*"
                    putExtra(Intent.EXTRA_STREAM, uris[0])
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }
            intent.putExtra(Intent.EXTRA_SUBJECT, subject.take(200))
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

            val chooser = Intent.createChooser(intent, activity.getString(R.string.share_title))
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Le lambda s'execute plus tard : il lui faut sa propre capture,
            // le try/catch englobant est deja sorti a ce moment-la.
            activity.runOnUiThread {
                try {
                    activity.startActivity(chooser)
                } catch (e: Exception) {
                    Toast.makeText(activity, "Aucune application pour recevoir les fichiers", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            toast("Partage impossible : " + (e.message ?: "erreur"))
        }
    }

    /**
     * Enregistre un fichier unique dans l'emplacement choisi par l'utilisateur
     * (Telechargements, Drive...) via le selecteur systeme Android (SAF).
     */
    @JavascriptInterface
    fun saveFile(name: String, content: String, mime: String) {
        if (content.length > MAX_EXPORT_CHARS) {
            toast("Fichier trop volumineux")
            return
        }
        val cleanName = sanitize(name)
        activity.launchCreateDocument(cleanName, content, mime) {
            val single = JSONArray().put(
                JSONObject().put("name", cleanName).put("content", content)
            )
            shareFiles(single.toString(), cleanName)
        }
    }

    /** Ouvre le selecteur systeme Android pour choisir un fichier .json a importer. */
    @JavascriptInterface
    fun pickJsonFile() {
        activity.launchOpenJsonDocument()
    }

    /** Recupere et efface le contenu du dernier fichier .json choisi. */
    @JavascriptInterface
    fun consumePickedJson(): String = activity.consumePickedJson()

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "export.txt" else cleaned.take(120)
    }

    // ---------------- confort ----------------

    @JavascriptInterface
    fun setCanGoBack(canGoBack: Boolean) {
        activity.runOnUiThread { activity.setCanGoBack(canGoBack) }
    }

    /** Empeche l'ecran de s'eteindre pendant un match. */
    @JavascriptInterface
    fun keepAwake(on: Boolean) {
        activity.runOnUiThread { activity.setKeepAwake(on) }
    }

    @JavascriptInterface
    fun vibrate(ms: Int) {
        activity.runOnUiThread { activity.doVibrate(ms.toLong()) }
    }

    /* Message court a l'ecran. Usage strictement interne : volontairement sans
       @JavascriptInterface, donc invisible depuis la WebView. Le JS a son propre
       toast(), en DOM, et n'a jamais appele celui-ci. */
    private fun toast(msg: String) {
        val safeMsg = msg.take(300)
        activity.runOnUiThread {
            Toast.makeText(activity, safeMsg, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val MAX_MATCH_CHARS = 5 * 1024 * 1024
        private const val MAX_META_CHARS = 64 * 1024
        private const val MAX_EXPORT_CHARS = 10 * 1024 * 1024
        private const val MAX_SHARE_FILES = 10
    }
}
