package fi.okko.training_calculator.data

import java.util.UUID

/** Move identity uuids (sync contract v4). */
object MoveUuid {

    /**
     * Deterministic uuid every client derives for pre-v4 moves: MD5-v3 over
     * "tc-move:" + trimmed lowercase name. Matches the server's Go/SQL backfill.
     */
    fun derive(name: String): String =
        UUID.nameUUIDFromBytes(("tc-move:" + name.trim().lowercase()).toByteArray(Charsets.UTF_8))
            .toString()

    fun random(): String = UUID.randomUUID().toString()

    fun looksLikeUuid(value: String): Boolean =
        value.length == 36 && value.count { it == '-' } == 4
}
