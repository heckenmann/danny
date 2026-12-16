package de.heckenmann.danny.desktop

import de.heckenmann.danny.knowledge.DatabaseMigrationFailure

/** Finds a migration failure wrapped by Spring startup exceptions. */
internal fun Throwable.databaseMigrationFailure(): DatabaseMigrationFailure? =
    generateSequence(this) { it.cause }.filterIsInstance<DatabaseMigrationFailure>().firstOrNull()
