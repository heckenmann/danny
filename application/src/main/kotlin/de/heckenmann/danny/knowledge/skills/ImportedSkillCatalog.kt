/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import org.springframework.r2dbc.core.DatabaseClient
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

/** Durable reference resolved by skill ID, never by a path supplied by a caller.
 *
 * @property name Manifest name and immutable import identity.
 * @property workspaceRelativePath Path of the complete managed revision.
 * @property revision Catalog revision for conditional replacement.
 */
internal data class ImportedSkillReference(
    val name: String,
    val workspaceRelativePath: String,
    val revision: Long,
)

/**
 * A resource from the active catalog revision, without a location on the host filesystem.
 *
 * @property revision Catalog revision used to resolve the resource.
 * @property bytes Original resource contents.
 */
internal data class ImportedSkillResource(
    val revision: Long,
    val bytes: ByteArray,
)

/** Persists imported bundle references without storing a second copy of SKILL.md. */
internal class ImportedSkillCatalog(
    private val databaseClient: DatabaseClient,
) {
    /** Inserts a new stable ID. A duplicate name or path must not replace an existing row. */
    fun insert(bundle: StoredAgentSkillBundle): Mono<String> =
        Mono.defer {
            val id = UUID.randomUUID().toString()
            val now = Instant.now().toString()
            databaseClient
                .sql(
                    """
                    INSERT INTO skills (
                        id, title, content, content_fingerprint, created_at, updated_at,
                        imported_bundle_name, imported_bundle_path, imported_bundle_description
                    )
                    VALUES (:id, :name, '', :fingerprint, :now, :now, :name, :path, :description)
                    """.trimIndent(),
                ).bind("id", id)
                .bind("fingerprint", "imported:$id")
                .bind("now", now)
                .bind("name", bundle.manifest.name)
                .bind("path", bundle.workspaceRelativePath)
                .bind("description", bundle.manifest.description)
                .fetch()
                .rowsUpdated()
                .thenReturn(id)
        }

    /** Resolves only imported skills; a native skill or missing ID resolves to an empty result. */
    fun find(id: String): Mono<ImportedSkillReference> =
        databaseClient
            .sql(
                """
                SELECT imported_bundle_name, imported_bundle_path, revision
                FROM skills WHERE id = :id AND imported_bundle_name IS NOT NULL
                """.trimIndent(),
            ).bind("id", id)
            .map { row, _ ->
                ImportedSkillReference(
                    name = requireNotNull(row.get("imported_bundle_name", String::class.java)),
                    workspaceRelativePath = requireNotNull(row.get("imported_bundle_path", String::class.java)),
                    revision = requireNotNull(row.get("revision", Long::class.javaObjectType)),
                )
            }.one()

    /** Returns the current replacement target without modifying the catalog. */
    fun replacementFor(name: String): Mono<AgentSkillImportReplacement> =
        databaseClient
            .sql("SELECT id, revision FROM skills WHERE imported_bundle_name = :name")
            .bind("name", name)
            .map { row, _ ->
                AgentSkillImportReplacement(
                    requireNotNull(row.get("id", String::class.java)),
                    requireNotNull(row.get("revision", Long::class.javaObjectType)),
                )
            }.one()

    /** Reads within the active catalog revision for [id]; [workspace] is the trusted profile workspace. */
    fun readActiveResource(
        id: String,
        relativePath: String,
        workspace: Path,
        maxBytes: Int = LocalSkillBundleLimits.MAX_FILE_BYTES,
    ): Mono<ImportedSkillResource> =
        find(id).flatMap { reference ->
            Mono
                .fromCallable {
                    val bytes = AgentSkillBundleStorage(workspace).readResource(reference.workspaceRelativePath, relativePath, maxBytes)
                    ImportedSkillResource(reference.revision, bytes)
                }.subscribeOn(Schedulers.boundedElastic())
        }

    /** Switches one import to a complete new revision only if its ID, name and version still match. */
    fun replace(
        id: String,
        expectedRevision: Long,
        bundle: StoredAgentSkillBundle,
    ): Mono<Boolean> =
        databaseClient
            .sql(
                """
                UPDATE skills SET imported_bundle_path = :path, imported_bundle_description = :description,
                    updated_at = :now, revision = revision + 1
                WHERE id = :id AND revision = :expectedRevision AND imported_bundle_name = :name
                    AND imported_bundle_path <> :path
                """.trimIndent(),
            ).bind("id", id)
            .bind("expectedRevision", expectedRevision)
            .bind("now", Instant.now().toString())
            .bind("name", bundle.manifest.name)
            .bind("path", bundle.workspaceRelativePath)
            .bind("description", bundle.manifest.description)
            .fetch()
            .rowsUpdated()
            .map { it == 1L }
}
