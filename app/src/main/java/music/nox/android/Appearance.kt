package music.nox.android

import android.content.SharedPreferences
import org.json.JSONObject

internal data class Appearance(val large: Boolean = false, val graphite: Boolean = false, val compact: Boolean = false) {
    fun json() = JSONObject().put("version", 1).put("large", large)
        .put("graphite", graphite).put("compact", compact).toString(2)

    fun save(prefs: SharedPreferences) = prefs.edit().putBoolean("large", large)
        .putBoolean("graphite", graphite).putBoolean("compact", compact).apply()

    companion object {
        fun load(prefs: SharedPreferences) = Appearance(prefs.getBoolean("large", false),
            prefs.getBoolean("graphite", false), prefs.getBoolean("compact", false))

        fun parse(text: String): Appearance {
            val json = JSONObject(text)
            require(json.getInt("version") >= 1) { "Invalid preset version." }
            fun flag(name: String): Boolean {
                if (!json.has(name)) return false
                return json.get(name) as? Boolean ?: error("Invalid value for $name.")
            }
            return Appearance(flag("large"), flag("graphite"), flag("compact"))
        }
    }
}
