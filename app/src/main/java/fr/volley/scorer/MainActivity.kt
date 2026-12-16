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

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {

    private lateinit var web: WebView
    private lateinit var store: Storage
    private lateinit var backCallback: OnBackPressedCallback

    /** Marges systeme en pixels physiques : haut, droite, bas, gauche. */
    private var lastInsets = intArrayOf(0, 0, 0, 0)

    // Le contenu a exporter est depose sur disque avant d'ouvrir le selecteur,
    // et son chemin survit a onSaveInstanceState : si Android detruit l'activite
    // pendant que l'utilisateur choisit l'emplacement, l'export est retrouve au
    // retour au lieu d'etre perdu sans un mot.
    @Volatile private var pendingSavePath: String? = null
    @Volatile private var pendingSaveName: String? = null
    @Volatile private var pendingImportedJson: String? = null

    private val saveDocLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = pendingSavePath
        val name = pendingSaveName
        val uri = result.data?.data

        if (result.resultCode != RESULT_OK || uri == null) {
            clearPendingExport()                    // l'utilisateur a annule
            return@registerForActivityResult
        }
        if (path == null) {
            // Ne devrait plus arriver, mais le silence serait pire que tout :
            // l'utilisateur croirait son match exporte.
            clearPendingExport()
            Toast.makeText(
                this,
                "Export perdu en cours de route, relance l'enregistrement",
                Toast.LENGTH_LONG
            ).show()
            return@registerForActivityResult
        }

        Thread {
            var err: String? = null
            try {
                val src = File(path)
                if (!src.exists()) throw IllegalStateException("fichier temporaire introuvable")
                val stream = try {
                    contentResolver.openOutputStream(uri, "wt")
                } catch (_: Exception) {
                    contentResolver.openOutputStream(uri)
                } ?: throw IllegalStateException("Flux indisponible")
                stream.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                    out.flush()
                }
            } catch (e: Exception) {
                err = e.message ?: "erreur"
            }
            val failed = err
            runOnUiThread {
                clearPendingExport()
                Toast.makeText(
                    this,
                    if (failed == null) "Enregistré : ${name ?: "fichier"}"
                    else "Échec de l'enregistrement : $failed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }.start()
    }

    private val openDocLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                Thread {
                    try {
                        val maxBytes = 5 * 1024 * 1024
                        val text = contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val read = input.read(chunk)
                                if (read < 0) break
                                total += read
                                if (total > maxBytes) {
                                    throw IllegalArgumentException("Fichier trop volumineux (> 5 Mo)")
                                }
                                buffer.write(chunk, 0, read)
                            }
                            buffer.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF")
                        } ?: throw IllegalStateException("Lecture impossible")

                        pendingImportedJson = text
                        runOnUiThread {
                            web.evaluateJavascript("window.vsOnJsonPicked && window.vsOnJsonPicked()", null)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                "Import impossible : ${e.message ?: "erreur"}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }.start()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // La page gere elle-meme ses marges via les variables CSS --sa-*,
        // alimentees plus bas par les insets systeme.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        store = Storage(this)

        // Les assets sont servis sur une origine https : la page est donc en
        // contexte securise, ce qui garde localStorage et les API web utilisables.
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this).apply {
            setBackgroundColor(0xFF0B0F14.toInt())
            keepScreenOn = true   // la page l'ajuste ensuite selon l'ecran affiche
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.setGeolocationEnabled(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = false
            }
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.textZoom = 100          // l'appli ne doit pas suivre la taille de police systeme

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView, request: WebResourceRequest
                ): WebResourceResponse {
                    val u = request.url
                    if (u.scheme == "https" &&
                        u.host == "appassets.androidplatform.net" &&
                        u.path?.startsWith("/assets/") == true
                    ) {
                        return loader.shouldInterceptRequest(u)
                            ?: WebResourceResponse(
                                "text/plain", "UTF-8", 404, "Not Found",
                                emptyMap(), ByteArrayInputStream(ByteArray(0))
                            )
                    }
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 403, "Forbidden",
                        emptyMap(), ByteArrayInputStream(ByteArray(0))
                    )
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView, request: WebResourceRequest
                ): Boolean {
                    // Tout est local en HTTPS sur /assets/.
                    val u = request.url
                    val local = u.scheme == "https" &&
                        u.host == "appassets.androidplatform.net" &&
                        u.path?.startsWith("/assets/") == true
                    if (local) return false

                    // Un lien externe part dans le navigateur, jamais ici. Deux
                    // garde-fous : https uniquement, ce qui ecarte file://,
                    // intent:// et javascript:, et hasGesture(), qui exige un
                    // appui reel de l'utilisateur plutot qu'une redirection.
                    if (u.scheme == "https" && request.hasGesture()) {
                        try {
                            startActivity(
                                Intent(Intent.ACTION_VIEW, u)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                            Toast.makeText(
                                this@MainActivity,
                                "Aucune application pour ouvrir ce lien",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    return true   // dans tous les cas, la WebView ne navigue pas
                }

                override fun onPageFinished(view: WebView, url: String) {
                    pushInsets()
                }
            }

            addJavascriptInterface(Bridge(this@MainActivity, store), "Android")
        }

        setContentView(web)

        ViewCompat.setOnApplyWindowInsetsListener(web) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            lastInsets = intArrayOf(bars.top, bars.right, bars.bottom, bars.left)
            pushInsets()
            insets
        }

        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // On laisse d'abord la page decider (fermer une feuille, revenir
                // a l'ecran precedent) ; si elle ne fait rien, on quitte.
                web.evaluateJavascript("(window.vsBack && window.vsBack()) ? 1 : 0") { res ->
                    if (res != "1") finish()
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)

        // Un export peut etre en cours dans le selecteur systeme au moment ou
        // Android recree l'activite : on recupere sa trace avant que le resultat
        // ne soit redelivre (ce qui arrive au plus tot a onStart).
        savedInstanceState?.let {
            pendingSavePath = it.getString(KEY_SAVE_PATH)
            pendingSaveName = it.getString(KEY_SAVE_NAME)
        }

        web.loadUrl("https://appassets.androidplatform.net/assets/app.html")
    }

    fun setCanGoBack(canGoBack: Boolean) {
        if (::backCallback.isInitialized) {
            backCallback.isEnabled = canGoBack
        }
    }

    /**
     * Ouvre le selecteur systeme Android (SAF ACTION_CREATE_DOCUMENT) pour
     * enregistrer un fichier unitaire (.json, .csv, .srt) sans permission de
     * stockage. Evite text/plain sur .srt/.json pour qu'Android n'ajoute pas .txt.
     */
    fun launchCreateDocument(name: String, content: String, mime: String, onFallback: () -> Unit) {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val staged = try { stagePendingExport(bytes) } catch (e: Exception) { null }
        if (staged == null) {           // disque plein, cache inaccessible : on partage plutot
            runOnUiThread { onFallback() }
            return
        }
        val ext = name.substringAfterLast('.', "").lowercase()
        val systemMime = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else null
        val safeMime = systemMime ?: when (ext) {
            "json" -> "application/json"
            "csv" -> "text/csv"
            "srt" -> "application/x-subrip"
            else -> mime.ifBlank { "application/octet-stream" }
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = safeMime
            putExtra(Intent.EXTRA_TITLE, name)
        }
        runOnUiThread {
            try {
                pendingSavePath = staged.absolutePath
                pendingSaveName = name
                saveDocLauncher.launch(intent)
            } catch (e: Exception) {
                clearPendingExport()
                onFallback()
            }
        }
    }

    /** Ecrit le contenu a exporter dans le cache, synchronise sur le disque. */
    private fun stagePendingExport(bytes: ByteArray): File {
        val dir = File(cacheDir, PENDING_DIR).apply { if (!exists()) mkdirs() }
        // Un seul export en attente a la fois : on balaie les restes d'une
        // session precedente qui ne serait jamais revenue du selecteur.
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "export-${System.currentTimeMillis()}.bin")
        FileOutputStream(f).use { fos ->
            fos.write(bytes)
            fos.flush()
            try { fos.fd.sync() } catch (_: Exception) {}
        }
        return f
    }

    private fun clearPendingExport() {
        pendingSavePath?.let { p -> try { File(p).delete() } catch (_: Exception) {} }
        pendingSavePath = null
        pendingSaveName = null
    }

    /**
     * Ouvre le selecteur systeme Android (SAF ACTION_OPEN_DOCUMENT) pour
     * importer un fichier JSON de match sans permission de stockage.
     */
    fun launchOpenJsonDocument() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "text/json", "text/plain", "application/octet-stream")
            )
        }
        runOnUiThread {
            try {
                openDocLauncher.launch(intent)
            } catch (e: Exception) {
                Toast.makeText(this, "Sélecteur de fichiers indisponible", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun consumePickedJson(): String {
        val s = pendingImportedJson
        pendingImportedJson = null
        return s ?: ""
    }

    /** Transmet les marges systeme a la page, en pixels CSS. */
    private fun pushInsets() {
        val d = resources.displayMetrics.density
        if (d <= 0f) return
        val t = lastInsets[0] / d
        val r = lastInsets[1] / d
        val b = lastInsets[2] / d
        val l = lastInsets[3] / d
        val js = "document.documentElement.style.setProperty('--sa-top','${t}px');" +
                 "document.documentElement.style.setProperty('--sa-right','${r}px');" +
                 "document.documentElement.style.setProperty('--sa-bottom','${b}px');" +
                 "document.documentElement.style.setProperty('--sa-left','${l}px');"
        web.evaluateJavascript(js, null)
    }

    fun setKeepAwake(on: Boolean) {
        web.keepScreenOn = on
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Suppress("DEPRECATION")
    fun doVibrate(ms: Long) {
        if (ms <= 0L) return
        val clamped = ms.coerceAtMost(500L)
        // Un retour haptique est un confort : s'il echoue (permission retiree
        // par l'utilisateur, moteur absent, constructeur capricieux), on
        // l'ignore. Rien ici ne doit pouvoir interrompre un match.
        try {
            val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vib == null || !vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(clamped)
            }
        } catch (e: Exception) {
            // silencieux
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingSavePath?.let { outState.putString(KEY_SAVE_PATH, it) }
        pendingSaveName?.let { outState.putString(KEY_SAVE_NAME, it) }
    }

    override fun onPause() {
        super.onPause()
        // Dernier filet de securite : la page ecrit a chaque point, mais si
        // Android tue l'appli en arriere-plan, on veut le match a jour.
        web.evaluateJavascript("window.vsFlush && window.vsFlush()", null)
    }

    override fun onDestroy() {
        web.removeJavascriptInterface("Android")
        web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val KEY_SAVE_PATH = "pendingSavePath"
        private const val KEY_SAVE_NAME = "pendingSaveName"
        private const val PENDING_DIR = "pending-export"
    }
}
