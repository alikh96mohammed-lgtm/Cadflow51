package com.cadflow.nativecad.data.vault

import android.content.Context
import com.cadflow.nativecad.domain.model.VaultProject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LocalVaultRepository(private val context: Context) {

    private val indexFile: File
        get() = File(context.filesDir, "cadflow_vault_index.json")

    fun loadProjects(): List<VaultProject> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                VaultProject(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    folder = o.optString("folder", "General"),
                    uriString = o.optString("uriString").ifBlank { null },
                    format = o.optString("format", "DXF"),
                    pinned = o.optBoolean("pinned", false),
                    lastOpenedMillis = o.optLong("lastOpenedMillis", System.currentTimeMillis()),
                    entityCount = o.optInt("entityCount", 0)
                )
            }.sortedWith(compareByDescending<VaultProject> { it.pinned }.thenByDescending { it.lastOpenedMillis })
        }.getOrDefault(emptyList())
    }

    fun upsertProject(project: VaultProject): List<VaultProject> {
        val current = loadProjects().filterNot { it.id == project.id || it.name == project.name }.toMutableList()
        current.add(0, project)
        persist(current.take(60))
        return loadProjects()
    }

    fun togglePin(projectId: String): List<VaultProject> {
        val updated = loadProjects().map { if (it.id == projectId) it.copy(pinned = !it.pinned) else it }
        persist(updated)
        return loadProjects()
    }

    fun deleteProject(projectId: String): List<VaultProject> {
        val updated = loadProjects().filterNot { it.id == projectId }
        persist(updated)
        return loadProjects()
    }

    private fun persist(list: List<VaultProject>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("folder", p.folder)
                put("uriString", p.uriString ?: "")
                put("format", p.format)
                put("pinned", p.pinned)
                put("lastOpenedMillis", p.lastOpenedMillis)
                put("entityCount", p.entityCount)
            })
        }
        indexFile.writeText(arr.toString())
    }
}
