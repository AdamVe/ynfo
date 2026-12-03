// Serialization entry points shared by the app layer and the iOS JSON bridge.
package dev.adamve.ynfo.domain

import kotlinx.serialization.json.Json
import net.peanuuutz.tomlkt.Toml

object YnfoSerialization {
    /** Used for snapshots over the iOS bridge and local caching. */
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    /** Human-editable rules file format. */
    val toml: Toml =
        Toml {
            ignoreUnknownKeys = true
        }

    fun encodeRulesToml(rules: WeaknessRules): String = toml.encodeToString(WeaknessRules.serializer(), rules)

    fun decodeRulesToml(text: String): WeaknessRules = toml.decodeFromString(WeaknessRules.serializer(), text)

    fun encodeSnapshotJson(snapshot: KeySnapshot): String = json.encodeToString(KeySnapshot.serializer(), snapshot)

    fun decodeSnapshotJson(text: String): KeySnapshot = json.decodeFromString(KeySnapshot.serializer(), text)
}
