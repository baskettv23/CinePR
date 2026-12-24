package com.cinepr.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class Profile(val id: String, val name: String, val color: Int = 0, val kids: Boolean = false)

@Serializable
data class ProfilesData(val list: List<Profile> = emptyList(), val currentId: String = Profiles.MAIN) {
    val current: Profile get() = list.firstOrNull { it.id == currentId } ?: list.first()
}

/** Perfiles de la casa. Cada uno tiene su lista; las claves, fuentes y ajustes son comunes. */
class Profiles private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("cinepr_profiles", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val data: StateFlow<ProfilesData> = state.asStateFlow()
    val current: Profile get() = state.value.current

    fun select(id: String) = save(state.value.copy(currentId = id))

    fun add(name: String, kids: Boolean): Profile {
        val used = state.value.list.map { it.color }
        val profile = Profile("p" + System.currentTimeMillis(), name.trim().take(20), (0..8).firstOrNull { it !in used } ?: 0, kids)
        save(state.value.copy(list = state.value.list + profile))
        return profile
    }

    /** El principal y el que está en uso no se pueden borrar. */
    fun remove(id: String) {
        if (id == MAIN || id == current.id) return
        save(state.value.copy(list = state.value.list.filter { it.id != id }))
    }

    private fun save(d: ProfilesData) {
        state.value = d
        prefs.edit().putString("data", Network.json.encodeToString(ProfilesData.serializer(), d)).apply()
    }

    private fun load(): ProfilesData {
        val saved = runCatching { prefs.getString("data", null)?.let { Network.json.decodeFromString(ProfilesData.serializer(), it) } }.getOrNull()
        return saved?.takeIf { it.list.isNotEmpty() } ?: ProfilesData(listOf(Profile(MAIN, tr("Principal", "Main"))))
    }

    companion object {
        const val MAIN = "main"

        @Volatile
        private var instance: Profiles? = null

        fun get(context: Context): Profiles = instance ?: synchronized(this) {
            instance ?: Profiles(context.applicationContext).also { instance = it }
        }
    }
}
