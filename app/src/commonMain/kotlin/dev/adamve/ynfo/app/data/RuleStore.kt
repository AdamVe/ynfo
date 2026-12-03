// Persistence of weakness rules as a TOML file, shared by all platforms via okio.
package dev.adamve.ynfo.app.data

import dev.adamve.ynfo.domain.WeaknessRules
import dev.adamve.ynfo.domain.YnfoSerialization
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer

/** Platform-dependent base directory for user config. */
expect fun defaultConfigDir(): String

class RuleStore(
    private val fs: FileSystem = FileSystem.SYSTEM,
    private val dirProvider: () -> String = ::defaultConfigDir,
) {
    private val file: Path
        get() = dirProvider().toPath() / CONFIG_DIR_NAME / CONFIG_FILE_NAME

    fun load(): WeaknessRules {
        val text =
            runCatching {
                val source = fs.source(file)
                try {
                    source.buffer().readUtf8()
                } finally {
                    source.close()
                }
            }.getOrNull() ?: return WeaknessRules().also { save(it) }
        return runCatching { YnfoSerialization.decodeRulesToml(text) }.getOrElse { WeaknessRules() }
    }

    fun save(rules: WeaknessRules) {
        runCatching {
            fs.createDirectories(file.parent!!)
            val sink = fs.sink(file)
            val buffered = sink.buffer()
            try {
                buffered.writeUtf8(YnfoSerialization.encodeRulesToml(rules))
                // close() alone only emits complete segments; small files must be flushed.
                buffered.flush()
            } finally {
                sink.close()
            }
        }
    }

    companion object {
        const val CONFIG_DIR_NAME = "ynfo"
        const val CONFIG_FILE_NAME = "rules.toml"
    }
}
