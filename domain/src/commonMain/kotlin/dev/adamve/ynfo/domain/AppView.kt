// Flattens snapshots into display-ready rows for the overview cards.
package dev.adamve.ynfo.domain

/** One row inside an applet card's item list. */
data class AppletViewItem(
    val text: String,
    /** True when this item's algorithm counts as weak under the current rules. */
    val weak: Boolean = false,
)

/** Display model for one applet card. */
data class AppletReportView(
    val type: AppletType,
    val status: AppletStatus,
    /** True when content requires a PIN/password we don't have yet. */
    val lockedContentHidden: Boolean,
    val lines: List<Pair<String, String>> = emptyList(),
    val items: List<AppletViewItem> = emptyList(),
    /** Failure or hint detail to surface under the card body. */
    val note: String? = null,
    /** True when a PIN/password can still be entered - e.g. an unverified PIV
     *  session, whose certificates are public but whose PIN opens more state. */
    val pinEntryAvailable: Boolean = false,
)

fun PublicKeyAlgo.describe(): String =
    when (kind) {
        KeyAlgorithmKind.RSA -> "RSA-${bits ?: "?"}"
        KeyAlgorithmKind.ECDSA -> "ECDSA ${curve ?: "?"}${bits?.let { " ($it)" } ?: ""}"
        KeyAlgorithmKind.EDDSA -> curve ?: "EdDSA"
        KeyAlgorithmKind.DSA -> "DSA-${bits ?: "?"}"
        KeyAlgorithmKind.MLDSA -> curve ?: "ML-DSA"
        KeyAlgorithmKind.UNKNOWN -> "unknown"
    }

/**
 * Flattens [this] snapshot into the card view for [type]. [rules] only feeds the
 * per-item weak flags used for coloring; the authoritative findings come from
 * [WeaknessEvaluator] so both stay consistent.
 */
fun KeySnapshot.reportFor(
    type: AppletType,
    rules: WeaknessRules = WeaknessRules(),
): AppletReportView =
    when (type) {
        AppletType.OATH -> {
            val r = oath ?: return unavailable(type)
            when (r.status) {
                AppletStatus.LOCKED -> {
                    AppletReportView(type, r.status, lockedContentHidden = true)
                }

                else -> {
                    AppletReportView(
                        type,
                        r.status,
                        lockedContentHidden = false,
                        lines =
                            listOf(
                                "ACCOUNTS" to r.credentials.size.toString(),
                                "PASSWORD" to
                                    when (r.passwordSet) {
                                        true -> "set"
                                        false -> "none"
                                        null -> "unknown"
                                    },
                            ),
                        items =
                            r.credentials.map { c ->
                                AppletViewItem(
                                    text = "${c.label}  [${c.type.name.lowercase()} ${c.algorithm.name.lowercase()}]",
                                    weak = rules.flagOathSha1 && c.algorithm == OathAlgorithm.SHA1,
                                )
                            },
                        note = r.note,
                    )
                }
            }
        }

        AppletType.OPENPGP -> {
            val r = openPgp ?: return unavailable(type)
            AppletReportView(
                type,
                r.status,
                lockedContentHidden = false,
                lines =
                    buildList {
                        r.pinAttemptsRemaining?.let { add("PIN RETRIES" to it.toString()) }
                        r.defaultPinConfirmed?.let { add("DEFAULT PIN" to if (it) "YES - CHANGE IT" else "no") }
                    },
                items =
                    r.keys.mapNotNull { k ->
                        val text =
                            k.algorithm?.let { "${k.slot.name.lowercase()}  ${it.describe()}" }
                                ?: k.fingerprintHex?.let { "${k.slot.name.lowercase()}  fp:${it.take(16)}" }
                        text?.let { AppletViewItem(it, weak = k.algorithm?.let(rules::isAlgoWeak) == true) }
                    },
                note = r.note,
            )
        }

        AppletType.PIV -> {
            val r = piv ?: return unavailable(type)
            AppletReportView(
                type,
                r.status,
                lockedContentHidden = false,
                // Certificates are public, but the PIN session can still be
                // opened (retries, default-PIN detection) - offer entry until
                // it is verified.
                pinEntryAvailable = r.pinVerified != true,
                lines =
                    buildList {
                        r.serialNumber?.let { add("PIV SERIAL" to it.toString()) }
                        r.pinAttemptsRemaining?.let { add("PIN RETRIES" to it.toString()) }
                        r.pinVerified?.let { add("PIN SESSION" to if (it) "verified" else "not verified") }
                        // Metadata (fw 5.3+) wins over the probe-confirmed flag.
                        val pinDefault = r.defaultPin ?: r.defaultPinConfirmed
                        pinDefault?.let { add("DEFAULT PIN" to if (it) "YES - CHANGE IT" else "no") }
                        r.defaultPuk?.let { add("DEFAULT PUK" to if (it) "YES - CHANGE IT" else "no") }
                        r.defaultManagementKey?.let { add("DEFAULT MGMT KEY" to if (it) "YES - CHANGE IT" else "no") }
                    },
                items =
                    r.certificates.map { c ->
                        AppletViewItem(
                            text =
                                "${c.slotAlias}  ${c.algorithm?.describe() ?: "cert"}  ${c.subjectCommonName ?: ""}"
                                    .trim(),
                            weak = c.algorithm?.let(rules::isAlgoWeak) == true,
                        )
                    },
                note = r.note,
            )
        }

        AppletType.FIDO -> {
            val r = fido ?: return unavailable(type)
            // Offer the PIN dialog so resident accounts can be enumerated once.
            val awaitingPin =
                r.status == AppletStatus.OK &&
                    r.supportsCtap2 == true &&
                    r.clientPinConfigured == true &&
                    r.residentCredentials.isEmpty()
            AppletReportView(
                type,
                r.status,
                lockedContentHidden = awaitingPin,
                lines =
                    buildList {
                        add("VERSIONS" to r.versions.joinToString(", ").ifEmpty { "?" })
                        r.clientPinConfigured?.let { add("CLIENT PIN" to if (it) "configured" else "NOT SET") }
                        r.supportsResidentKeys?.let { add("RESIDENT KEYS" to if (it) "supported" else "no") }
                        r.residentCredentialCount?.let { add("DISCOVERABLE" to it.toString()) }
                    },
                items =
                    r.residentCredentials.map { c ->
                        AppletViewItem(
                            text = "${c.rpId ?: "?"}  ${c.userName ?: "-"}${c.algorithm?.let {
                                "  ${it.describe()}"
                            } ?: ""}",
                            weak = c.algorithm?.let(rules::isAlgoWeak) == true,
                        )
                    } +
                        // Advertised algorithms are capabilities, not stored keys -
                        // never marked weak (matches the evaluator's resident-only rule).
                        r.passkeyAlgorithms.map { AppletViewItem("alg  ${it.describe()}") },
                note = r.note,
            )
        }

        AppletType.OTP -> {
            val r = otp ?: return unavailable(type)
            AppletReportView(
                type,
                r.status,
                lockedContentHidden = false,
                lines = r.note?.let { listOf("NOTE" to it) }.orEmpty(),
            )
        }
    }

private fun unavailable(type: AppletType) =
    AppletReportView(type, AppletStatus.UNAVAILABLE, lockedContentHidden = false)
