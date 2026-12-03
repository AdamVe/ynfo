// Canonical algorithm catalog backing the weakness-rules picker UI.
package dev.adamve.ynfo.domain

/**
 * One algorithm/scheme users can mark as weak in the settings UI. [aliases] lists every other
 * spelling the evaluator may encounter for this entry - toggling off removes all of them from
 * [WeaknessRules.weakCurves], toggling on adds the canonical [name].
 */
data class AlgoOption(
    val name: String,
    val label: String,
    val group: String,
    val aliases: List<String> = emptyList(),
) {
    val allNames: List<String>
        get() = listOf(name) + aliases
}

object AlgoCatalog {
    /** Curves and schemes a key can actually carry, grouped for display order. */
    val options: List<AlgoOption> =
        listOf(
            AlgoOption("P-256", "P-256", "ECDSA", listOf("PRIME256V1", "SECP256R1", "NISTP256")),
            AlgoOption("P-384", "P-384", "ECDSA"),
            AlgoOption("P-521", "P-521", "ECDSA"),
            AlgoOption("SECP256K1", "secp256k1", "ECDSA"),
            AlgoOption("BRAINPOOLP256R1", "BrainpoolP256R1", "ECDSA"),
            AlgoOption("BRAINPOOLP384R1", "BrainpoolP384R1", "ECDSA"),
            AlgoOption("BRAINPOOLP512R1", "BrainpoolP512R1", "ECDSA"),
            AlgoOption("ED25519", "Ed25519", "Edwards curves"),
            AlgoOption("X25519", "X25519", "Edwards curves"),
            // RFC 9964 parameter sets (FIPS 204), e.g. on post-quantum beta keys.
            AlgoOption("ML-DSA-44", "ML-DSA-44", "Post-quantum (ML-DSA)"),
            AlgoOption("ML-DSA-65", "ML-DSA-65", "Post-quantum (ML-DSA)"),
            AlgoOption("ML-DSA-87", "ML-DSA-87", "Post-quantum (ML-DSA)"),
        )

    const val OTHER_GROUP = "Other (rules.toml)"

    fun grouped(options: List<AlgoOption>): Map<String, List<AlgoOption>> = options.groupBy { it.group }
}

/** Standard RSA moduli offered as toggles in the settings UI. */
object RsaCatalog {
    val sizes: List<Int> = listOf(1024, 2048, 3072, 4096)
}

/** Membership check matching [WeaknessRules.isAlgoWeak]'s RSA branch. */
fun WeaknessRules.isRsaSelected(bits: Int): Boolean = bits in weakRsaBits

/** Adds or removes an RSA modulus size from [WeaknessRules.weakRsaBits]. */
fun WeaknessRules.toggleRsa(bits: Int): WeaknessRules =
    copy(
        weakRsaBits =
            if (bits in
                weakRsaBits
            ) {
                weakRsaBits - bits
            } else {
                weakRsaBits + bits
            },
    )

/** Membership check matching [WeaknessRules.isCurveWeak]'s case-insensitive semantics. */
fun WeaknessRules.isAlgoSelected(option: AlgoOption): Boolean =
    weakCurves.any { current -> option.allNames.any { it.equals(current, ignoreCase = true) } }

/** Adds (or removes) the option's canonical name and aliases from weakCurves. */
fun WeaknessRules.toggleAlgo(option: AlgoOption): WeaknessRules =
    if (isAlgoSelected(option)) {
        val drop = option.allNames.mapTo(mutableSetOf()) { it.lowercase() }
        copy(weakCurves = weakCurves.filterNot { it.lowercase() in drop })
    } else {
        copy(weakCurves = weakCurves + option.name)
    }

/**
 * Catalog entries plus any weakCurves values the catalog does not cover (hand-written or
 * legacy spellings), so nothing invisible lingers in the file after a UI save.
 */
fun WeaknessRules.pickerOptions(): List<AlgoOption> {
    val known =
        weakCurves.filterNot { w ->
            AlgoCatalog.options.any { opt -> opt.allNames.any { it.equals(w, ignoreCase = true) } }
        }
    return AlgoCatalog.options + known.map { AlgoOption(name = it, label = it, group = AlgoCatalog.OTHER_GROUP) }
}
