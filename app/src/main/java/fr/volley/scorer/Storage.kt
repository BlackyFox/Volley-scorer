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

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Les matchs vivent dans filesDir/matches/, un fichier par match :
 *   <id>.json       le match complet (config, evenements, video)
 *   <id>.meta.json  un resume leger, seul lu pour afficher la liste
 *
 * Deux fichiers plutot qu'un index unique : pas d'etat global a resynchroniser,
 * et la perte d'un fichier n'emporte que son match.
 */
class Storage(private val ctx: Context) {

    private val lock = Any()

    private val dir: File
        get() = File(ctx.filesDir, "matches").apply { if (!exists()) mkdirs() }

    private fun safeId(id: String): String? {
        // On ne construit jamais un chemin a partir d'une chaine venue du JS
        // sans la filtrer : pas de separateur, pas de ".." possible.
        if (id.isEmpty() || id.length > 64) return null
        if (!id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        return id
    }

    private fun matchFile(id: String) = File(dir, "$id.json")
    private fun metaFile(id: String) = File(dir, "$id.meta.json")
    private fun matchTmpFile(id: String) = File(dir, "$id.json.tmp")
    private fun metaTmpFile(id: String) = File(dir, "$id.meta.json.tmp")

    /** Resumes de tous les matchs, du plus recemment modifie au plus ancien. */
    fun list(): String = synchronized(lock) {
        val out = JSONArray()
        val files = dir.listFiles { f -> f.name.endsWith(".meta.json") } ?: emptyArray()
        val metas = ArrayList<JSONObject>()
        for (f in files) {
            try {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                if (!o.has("updatedAt")) o.put("updatedAt", f.lastModified())
                metas.add(o)
            } catch (e: Exception) {
                // fichier illisible : on l'ignore plutot que de casser la liste
            }
        }
        metas.sortByDescending { it.optLong("updatedAt", 0L) }
        for (m in metas) out.put(m)
        return out.toString()
    }

    /** Le match complet, ou une chaine vide s'il n'existe pas. */
    fun load(id: String): String = synchronized(lock) {
        val safe = safeId(id) ?: return ""
        val f = matchFile(safe)
        if (f.exists()) {
            try {
                val txt = f.readText(Charsets.UTF_8)
                if (txt.isNotEmpty()) return txt
            } catch (_: Exception) {}
        }
        // Secours si une coupure brutale a laisse un .tmp valide sans cible.
        val tmp = matchTmpFile(safe)
        if (tmp.exists()) {
            try {
                val txt = tmp.readText(Charsets.UTF_8)
                if (txt.isNotEmpty()) {
                    JSONObject(txt) // verifie que le JSON temporaire est complet
                    tmp.renameTo(f)
                    return txt
                }
            } catch (_: Exception) {}
        }
        return ""
    }

    /** Ecriture atomique : fsync sur fichier temporaire puis renommage POSIX. */
    fun save(id: String, json: String, meta: String): Boolean = synchronized(lock) {
        val safe = safeId(id) ?: return false
        return try {
            writeAtomic(matchFile(safe), json)
            writeAtomic(metaFile(safe), meta)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun writeAtomic(target: File, content: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, target.name + ".tmp")
        val bytes = content.toByteArray(Charsets.UTF_8)
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.flush()
            try { fos.fd.sync() } catch (_: Exception) {}
        }
        // Sur Android/Linux, renameTo remplace atomiquement la cible existante :
        // ne surtout pas supprimer target avant, sinon un kill entre les deux perd le match.
        if (!tmp.renameTo(target)) {
            FileOutputStream(target).use { fos ->
                fos.write(bytes)
                fos.flush()
                try { fos.fd.sync() } catch (_: Exception) {}
            }
            tmp.delete()
        }
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val safe = safeId(id) ?: return false
        matchTmpFile(safe).let { if (it.exists()) it.delete() }
        metaTmpFile(safe).let { if (it.exists()) it.delete() }
        val a = matchFile(safe).let { !it.exists() || it.delete() }
        val b = metaFile(safe).let { !it.exists() || it.delete() }
        return a && b
    }

    /** Taille totale occupee, pour l'affichage dans l'ecran Historique. */
    fun usedBytes(): Long = synchronized(lock) {
        val files = dir.listFiles() ?: return 0L
        return files.filter { !it.name.endsWith(".tmp") }.sumOf { it.length() }
    }
}
