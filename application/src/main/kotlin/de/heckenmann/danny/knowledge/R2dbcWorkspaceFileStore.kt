/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge

import de.heckenmann.danny.knowledge.R2dbcPersistenceSupport.blockCompletion
import de.heckenmann.danny.knowledge.R2dbcPersistenceSupport.blockList
import de.heckenmann.danny.knowledge.R2dbcPersistenceSupport.blockNullable
import de.heckenmann.danny.knowledge.R2dbcPersistenceSupport.blockRequired
import org.springframework.context.annotation.DependsOn
import org.springframework.dao.DuplicateKeyException
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.stereotype.Service
import org.springframework.transaction.reactive.TransactionalOperator
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/** R2DBC implementation for managed workspace metadata. */
@Service
@DependsOn("flywayInitializer")
internal class R2dbcWorkspaceFileStore(
    private val databaseClient: DatabaseClient,
    private val transactionOperator: TransactionalOperator,
) : WorkspaceFileStore {
    override fun saveWorkspaceFile(record: WorkspaceFileRecord) {
        saveWorkspaceFileReactive(record).blockCompletion()
    }

    override fun relocateWorkspaceFiles(relocations: List<Pair<WorkspaceFileRecord, WorkspaceFileRecord>>) {
        transactionOperator
            .transactional(Flux.fromIterable(relocations).concatMap { (expected, updated) -> relocate(expected, updated) })
            .then()
            .blockCompletion()
    }

    override fun insertWorkspaceFiles(records: List<WorkspaceFileRecord>) {
        transactionOperator
            .transactional(
                Flux.fromIterable(records).concatMap { record ->
                    insertDiscovered(record).doOnNext { check(it) { "Workspace destination already has metadata" } }
                },
            ).then()
            .blockCompletion()
    }

    override fun replaceWorkspaceDirectoryFiles(
        displaced: List<WorkspaceFileRecord>,
        relocations: List<Pair<WorkspaceFileRecord, WorkspaceFileRecord>>,
        insertions: List<WorkspaceFileRecord>,
    ) {
        transactionOperator
            .transactional(
                Flux
                    .fromIterable(displaced)
                    .concatMap { expected ->
                        deleteCurrent(expected).doOnNext { check(it) { "Workspace directory changed during replacement" } }
                    }.thenMany(
                        Flux.fromIterable(relocations).concatMap { (expected, updated) -> relocate(expected, updated) },
                    ).thenMany(
                        Flux.fromIterable(insertions).concatMap { record ->
                            insertDiscovered(record).doOnNext { check(it) { "Workspace destination already has metadata" } }
                        },
                    ).then(),
            ).blockCompletion()
    }

    private fun relocate(
        expected: WorkspaceFileRecord,
        updated: WorkspaceFileRecord,
    ): Mono<Void> =
        databaseClient
            .sql(
                """
                UPDATE workspace_files
                SET relative_path = :destination, updated_at = :updated
                WHERE id = :id AND relative_path = :relativePath AND updated_at = :revision AND sha256 IS NOT DISTINCT FROM :oldHash
                """.trimIndent(),
            ).bind("destination", updated.relativePath)
            .bind("updated", updated.updatedAt.toString())
            .bindRevision(expected)
            .fetch()
            .rowsUpdated()
            .doOnNext { check(it == 1L) { "Workspace row changed during relocation" } }
            .then()

    override fun updateWorkspaceFileContent(
        expected: WorkspaceFileRecord,
        updated: WorkspaceFileRecord,
    ): Boolean =
        databaseClient
            .sql(
                """
                UPDATE workspace_files
                SET size_bytes = :sizeBytes, sha256 = :sha256, extracted_text = NULL, updated_at = :updatedAt
                WHERE id = :id AND relative_path = :relativePath AND updated_at = :revision AND sha256 IS NOT DISTINCT FROM :oldHash
                """.trimIndent(),
            ).bind("sizeBytes", updated.sizeBytes)
            .bind("sha256", requireNotNull(updated.sha256))
            .bind("updatedAt", updated.updatedAt.toString())
            .bindRevision(expected)
            .fetch()
            .rowsUpdated()
            .map { it == 1L }
            .blockRequired()

    override fun listWorkspaceFiles(): List<WorkspaceFileRecord> = listWorkspaceFilesReactive().blockList()

    override fun getWorkspaceFile(id: String): WorkspaceFileRecord? = getWorkspaceFileReactive(id).blockNullable()

    override fun getWorkspaceFileByPath(relativePath: String): WorkspaceFileRecord? =
        getWorkspaceFileByPathReactive(relativePath).blockNullable()

    override fun deleteWorkspaceFile(id: String): Boolean = deleteWorkspaceFileReactive(id).blockRequired()

    override fun reconcileWorkspaceFile(
        expected: WorkspaceFileRecord?,
        observed: WorkspaceFileRecord,
    ): Boolean =
        if (expected == null) {
            insertDiscovered(observed).blockRequired()
        } else {
            require(
                expected.id == observed.id &&
                    expected.relativePath.replace('\\', '/') == observed.relativePath.replace('\\', '/') &&
                    expected.originalName == observed.originalName &&
                    expected.importedAt == observed.importedAt,
            )
            updateDiscovered(expected, observed).blockRequired()
        }

    override fun deleteWorkspaceFileIfCurrent(expected: WorkspaceFileRecord): Boolean = deleteCurrent(expected).blockRequired()

    override fun replaceWorkspaceFileByMove(
        source: WorkspaceFileRecord,
        destination: WorkspaceFileRecord,
        moved: WorkspaceFileRecord,
    ) {
        require(source.id == moved.id && destination.id != moved.id && destination.relativePath == moved.relativePath)
        transactionOperator
            .transactional(
                deleteCurrent(destination)
                    .doOnNext { check(it) { "Workspace destination changed during replacement" } }
                    .then(deleteCurrent(source))
                    .doOnNext { check(it) { "Workspace source changed during replacement" } }
                    .then(insertDiscovered(moved))
                    .doOnNext { check(it) { "Workspace destination already has metadata" } },
            ).then()
            .blockCompletion()
    }

    private fun deleteCurrent(expected: WorkspaceFileRecord): Mono<Boolean> =
        databaseClient
            .sql(
                "DELETE FROM workspace_files WHERE id = :id AND relative_path = :relativePath AND updated_at = :revision AND sha256 IS NOT DISTINCT FROM :oldHash",
            ).bindRevision(expected)
            .fetch()
            .rowsUpdated()
            .map { it == 1L }

    private fun insertDiscovered(record: WorkspaceFileRecord): Mono<Boolean> =
        databaseClient
            .sql(
                """
                INSERT INTO workspace_files
                    (id, relative_path, original_name, mime_type, size_bytes, sha256, extracted_text, imported_at, updated_at)
                VALUES (:id, :relativePath, :originalName, :mimeType, :sizeBytes, :sha256, :extractedText, :importedAt, :updatedAt)
                """.trimIndent(),
            ).bind("id", record.id)
            .bind("relativePath", record.relativePath)
            .bind("originalName", record.originalName)
            .bind("importedAt", record.importedAt.toString())
            .bindContent(record)
            .fetch()
            .rowsUpdated()
            .map { it == 1L }
            .onErrorResume(DuplicateKeyException::class.java) { Mono.just(false) }

    private fun updateDiscovered(
        expected: WorkspaceFileRecord,
        observed: WorkspaceFileRecord,
    ): Mono<Boolean> =
        databaseClient
            .sql(
                """
                UPDATE workspace_files
                SET relative_path = :newPath, mime_type = :mimeType, size_bytes = :sizeBytes, sha256 = :sha256,
                    extracted_text = :extractedText, updated_at = :updatedAt
                WHERE id = :id AND relative_path = :relativePath AND updated_at = :revision AND sha256 IS NOT DISTINCT FROM :oldHash
                """.trimIndent(),
            ).bindRevision(expected)
            .bind("newPath", observed.relativePath)
            .bindContent(observed)
            .fetch()
            .rowsUpdated()
            .map { it == 1L }
            .onErrorResume(DuplicateKeyException::class.java) { Mono.just(false) }

    private fun DatabaseClient.GenericExecuteSpec.bindRevision(record: WorkspaceFileRecord): DatabaseClient.GenericExecuteSpec =
        bind("id", record.id)
            .bind("relativePath", record.relativePath)
            .bind("revision", record.updatedAt.toString())
            .let { R2dbcPersistenceSupport.bindText(it, "oldHash", record.sha256) }

    private fun DatabaseClient.GenericExecuteSpec.bindContent(record: WorkspaceFileRecord): DatabaseClient.GenericExecuteSpec =
        bind("mimeType", record.mimeType)
            .bind("sizeBytes", record.sizeBytes)
            .let { R2dbcPersistenceSupport.bindText(it, "sha256", record.sha256) }
            .let { R2dbcPersistenceSupport.bindText(it, "extractedText", record.extractedText) }
            .bind("updatedAt", record.updatedAt.toString())

    override fun saveWorkspaceFileReactive(record: WorkspaceFileRecord): Mono<Void> =
        transactionOperator.transactional(
            databaseClient
                .sql(
                    """
                    MERGE INTO workspace_files
                        (id, relative_path, original_name, mime_type, size_bytes, sha256, extracted_text, imported_at, updated_at)
                    KEY (id)
                    VALUES (:id, :relativePath, :originalName, :mimeType, :sizeBytes, :sha256, :extractedText, :importedAt, :updatedAt)
                    """.trimIndent(),
                ).bind("id", record.id)
                .bind("relativePath", record.relativePath)
                .bind("originalName", record.originalName)
                .bind("importedAt", record.importedAt.toString())
                .bindContent(record)
                .fetch()
                .rowsUpdated()
                .then(),
        )

    override fun listWorkspaceFilesReactive(): Flux<WorkspaceFileRecord> =
        databaseClient
            .sql(
                "SELECT id, relative_path, original_name, mime_type, size_bytes, sha256, extracted_text, imported_at, updated_at FROM workspace_files ORDER BY imported_at DESC, id DESC",
            ).map { row, _ -> row.toWorkspaceFileRecord() }
            .all()

    override fun getWorkspaceFileReactive(id: String): Mono<WorkspaceFileRecord> =
        databaseClient
            .sql(
                "SELECT id, relative_path, original_name, mime_type, size_bytes, sha256, extracted_text, imported_at, updated_at FROM workspace_files WHERE id = :id",
            ).bind("id", id)
            .map { row, _ -> row.toWorkspaceFileRecord() }
            .one()

    override fun getWorkspaceFileByPathReactive(relativePath: String): Mono<WorkspaceFileRecord> =
        databaseClient
            .sql(
                "SELECT id, relative_path, original_name, mime_type, size_bytes, sha256, extracted_text, imported_at, updated_at FROM workspace_files WHERE relative_path = :relativePath",
            ).bind("relativePath", relativePath)
            .map { row, _ -> row.toWorkspaceFileRecord() }
            .one()

    override fun deleteWorkspaceFileReactive(id: String): Mono<Boolean> =
        databaseClient
            .sql("DELETE FROM workspace_files WHERE id = :id")
            .bind("id", id)
            .fetch()
            .rowsUpdated()
            .map { it > 0 }
}
