package io.github.makeforge.clapi.core.storage.mockserver

import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.storage.opencollection.deleteFile
import io.github.makeforge.clapi.core.storage.opencollection.fileExists
import io.github.makeforge.clapi.core.storage.opencollection.getDefaultStorageBaseDirectory
import io.github.makeforge.clapi.core.storage.opencollection.readTextFile
import io.github.makeforge.clapi.core.storage.opencollection.writeTextFileAtomic
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

const val MOCK_SERVERS_FILENAME = "mock-servers.json"

interface MockServerRepository {
    suspend fun loadAll(): List<StoredMockServerRecord>
    suspend fun saveAll(records: List<StoredMockServerRecord>)
    suspend fun clear()
}

class DefaultMockServerRepository(
    val baseDirectory: String? = getDefaultStorageBaseDirectory(),
) : MockServerRepository {

    private val mutex = Mutex()
    private var inMemoryRecords: List<StoredMockServerRecord> = emptyList()

    private val json = Json {
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun storagePath(): String? = baseDirectory?.let { "$it/$MOCK_SERVERS_FILENAME" }

    override suspend fun loadAll(): List<StoredMockServerRecord> = mutex.withLock {
        val path = storagePath() ?: return@withLock inMemoryRecords
        if (!fileExists(path)) {
            return@withLock emptyList()
        }
        val raw = runCatching { readTextFile(path) }.getOrNull().orEmpty()
        if (raw.isBlank()) return@withLock emptyList()
        runCatching {
            json.decodeFromString(ListSerializer(StoredMockServerRecord.serializer()), raw)
        }.getOrElse { emptyList() }
    }

    override suspend fun saveAll(records: List<StoredMockServerRecord>) = mutex.withLock {
        val path = storagePath()
        if (path == null) {
            inMemoryRecords = records.toList()
            return@withLock
        }
        if (records.isEmpty()) {
            if (fileExists(path)) {
                deleteFile(path)
            }
            return@withLock
        }
        val encoded = json.encodeToString(ListSerializer(StoredMockServerRecord.serializer()), records)
        writeTextFileAtomic(path, encoded)
    }

    override suspend fun clear() = mutex.withLock {
        val path = storagePath()
        if (path == null) {
            inMemoryRecords = emptyList()
        } else if (fileExists(path)) {
            deleteFile(path)
        }
    }
}
