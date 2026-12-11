package io.github.makeforge.clapi.ui.desktop

import androidx.compose.runtime.mutableStateListOf
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.storage.GitStorageConfig
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.git.DesktopGitCliExecutor
import io.github.makeforge.clapi.core.storage.git.GitChangeKind
import io.github.makeforge.clapi.core.storage.git.GitRepositoryManager
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.HeaderKind
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * End-to-end QA tests verifying that editing an already-committed request (body or HTTP header)
 * and saving through the real AppState -> WorkspaceRepository pipeline produces a strictly minimal
 * Git diff containing ONLY the user's actual edits — with zero YAML key reordering, metadata drift,
 * or unrelated field churn.
 */
class GitSyncDiffPrecisionQaTest {

    private lateinit var tempDir: File
    private var previousCanonicalRepo = WorkspaceRepository.canonicalRepository
    private val createdStates = mutableListOf<AppState>()

    @Before
    fun setUp() {
        tempDir = File.createTempFile("clapi_git_diff_precision_", "").apply {
            delete()
            mkdirs()
        }
        previousCanonicalRepo = WorkspaceRepository.canonicalRepository
        val workspaceDir = File(tempDir, "workspace").apply { mkdirs() }
        WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = workspaceDir.absolutePath)
        WorkspaceRepository.mockServerRepository = DefaultMockServerRepository(baseDirectory = workspaceDir.absolutePath)
    }

    @After
    fun tearDown() {
        createdStates.forEach { st ->
            runCatching { st.mockServerManager.stopAll() }
            runCatching { st.dispose() }
        }
        createdStates.clear()
        WorkspaceRepository.canonicalRepository = previousCanonicalRepo
        tempDir.deleteRecursively()
    }

    private suspend fun configureGitUser(executor: DesktopGitCliExecutor, dir: File) {
        executor.execute(dir.absolutePath, listOf("config", "user.name", "QA Tester"))
        executor.execute(dir.absolutePath, listOf("config", "user.email", "qa@clapi.local"))
        executor.execute(dir.absolutePath, listOf("config", "commit.gpgsign", "false"))
        executor.execute(dir.absolutePath, listOf("config", "pull.rebase", "false"))
    }

    private fun extractChangedLines(unifiedDiff: String): Pair<List<String>, List<String>> {
        val removed = mutableListOf<String>()
        val added = mutableListOf<String>()
        unifiedDiff.lines().forEach { line ->
            when {
                line.startsWith("---") || line.startsWith("+++") -> Unit
                line.startsWith("-") -> removed.add(line.removePrefix("-"))
                line.startsWith("+") -> added.add(line.removePrefix("+"))
            }
        }
        return removed to added
    }

    @Test
    fun editing_body_or_header_of_committed_request_produces_strictly_minimal_git_diff() = runBlocking {
        val executor = DesktopGitCliExecutor()
        val remoteRepoDir = File(tempDir, "remote.git").apply { mkdirs() }
        val storageDir = File(tempDir, "git-storage").apply { mkdirs() }
        assertTrue(executor.execute(remoteRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)

        val remoteUrl = remoteRepoDir.absolutePath
        val manager = GitRepositoryManager(executor = executor, baseStorageDir = storageDir.absolutePath)
        val clone = manager.ensureClonedOrCheckedOut(remoteUrl, "main")
        val repoDir = File(clone.workingDirectory)
        configureGitUser(executor, repoDir)

        val state = AppState(openDefaultTab = false).also(createdStates::add)
        state.collections.clear()
        state.gitRepositoryManager = manager

        val collection = CollectionNode(
            id = "col-orders",
            name = "Orders API",
            isFolder = true,
            kind = RequestKind.COLLECTION,
            authApiPlacement = "header",
            storageExtension = StorageExtension(
                type = StorageType.GIT,
                git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
            ),
            children = mutableStateListOf(
                CollectionNode(
                    id = "req-list",
                    name = "List Orders",
                    isFolder = false,
                    method = HttpMethodType.GET,
                    url = "https://api.example.com/orders",
                    headerEntries = listOf(
                        KeyValueEntry("X-Trace-Id", "trace-1", enabled = true),
                        KeyValueEntry("Accept", "application/json", enabled = true),
                    ),
                    userHeaders = listOf("X-Trace-Id" to "trace-1", "Accept" to "application/json"),
                    queryEntries = listOf(KeyValueEntry("limit", "25", enabled = true)),
                    bodyType = BodyType.NONE,
                    authType = AuthType.BEARER,
                    authToken = "{{apiToken}}",
                    authApiPlacement = "header",
                    requestRef = "ref-list",
                ),
                CollectionNode(
                    id = "req-create",
                    name = "Create Order",
                    isFolder = false,
                    method = HttpMethodType.POST,
                    url = "https://api.example.com/orders",
                    headerEntries = listOf(
                        KeyValueEntry("Content-Type", "application/json", enabled = true),
                    ),
                    userHeaders = listOf("Content-Type" to "application/json"),
                    bodyType = BodyType.JSON,
                    bodyContent = """{"item":"widget","qty":1}""",
                    bodyContents = mapOf(
                        BodyType.JSON.name to """{"item":"widget","qty":1}""",
                        BodyType.RAW_TEXT.name to "fallback-text",
                    ),
                    authType = AuthType.NONE,
                    authApiPlacement = "header",
                    requestRef = "ref-create",
                ),
            ),
        )
        state.collections.add(collection)

        // Normalize through open + save once (same as a request authored and saved in Clapi) then commit & push
        listOf("req-list", "req-create").forEach { reqId ->
            val node = state.collections.first().children.first { it.id == reqId }
            state.openRequest(
                requestId = node.id,
                name = node.name,
                method = node.method ?: HttpMethodType.GET,
                url = node.url.orEmpty(),
            )
            val tab = state.activeTab!!
            tab.syncSystemHeaders()
            assertTrue(state.syncTabToCollectionNode(tab))
        }
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")
        assertTrue(manager.commit(clone.workingDirectory, "Initial committed collection").isSuccess)
        assertTrue(manager.push(clone.workingDirectory, "main").isSuccess)

        val baselineYaml = File(repoDir, "Orders_API/collection.opencollection.yaml").readText()
        assertFalse(
            baselineYaml.contains("mcpConfig"),
            "HTTP requests must NOT serialize mcpConfig into collection.opencollection.yaml:\n$baselineYaml",
        )

        val baselineStatus = manager.checkStatus(clone.workingDirectory)
        assertTrue(baselineStatus.isClean, "Baseline must be clean after initial commit & push")
        assertEquals(0, baselineStatus.aheadCount)

        // ── 1. Opening and saving without any edit MUST produce ZERO git diff ──
        val unchangedNode = state.collections.first().children.first { it.id == "req-create" }
        state.openRequest(
            requestId = unchangedNode.id,
            name = unchangedNode.name,
            method = unchangedNode.method ?: HttpMethodType.POST,
            url = unchangedNode.url.orEmpty(),
        )
        val unchangedTab = state.activeTab!!
        unchangedTab.syncSystemHeaders()
        assertTrue(state.syncTabToCollectionNode(unchangedTab))
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")
        val afterNoOpStatus = manager.checkStatus(clone.workingDirectory)
        assertTrue(
            afterNoOpStatus.isClean,
            "Saving an unmodified request must not dirty Git; diff:\n" +
                afterNoOpStatus.changes.joinToString("\n") {
                    runBlocking { manager.getFileDiff(clone.workingDirectory, it.relativePath, it.changeKind) }
                },
        )

        // ── 2. Edit ONLY the request body of Create Order and save ──
        unchangedTab.bodyContent = """{"item":"widget","qty":42}"""
        unchangedTab.bodyContents[BodyType.JSON] = """{"item":"widget","qty":42}"""
        unchangedTab.syncSystemHeaders()
        assertTrue(state.syncTabToCollectionNode(unchangedTab))
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")

        val bodyStatus = manager.checkStatus(clone.workingDirectory)
        assertFalse(bodyStatus.isClean)
        assertEquals(1, bodyStatus.changes.size, "Only collection.opencollection.yaml should change")
        val bodyChange = bodyStatus.changes.single()
        assertEquals(GitChangeKind.MODIFIED, bodyChange.changeKind)
        assertEquals("Orders_API/collection.opencollection.yaml", bodyChange.relativePath)

        val bodyDiff = manager.getFileDiff(clone.workingDirectory, bodyChange.relativePath, bodyChange.changeKind)
        val (bodyRemoved, bodyAdded) = extractChangedLines(bodyDiff)
        assertTrue(bodyRemoved.isNotEmpty() && bodyAdded.isNotEmpty(), "Expected non-empty body diff:\n$bodyDiff")
        assertEquals(bodyAdded.size, bodyChange.additions, "Line addition count must match git diff")
        assertEquals(bodyRemoved.size, bodyChange.deletions, "Line deletion count must match git diff")
        assertTrue(
            bodyRemoved.all { it.contains("qty") && it.contains(":1") },
            "Removed lines must ONLY contain the old body payload, got:\n$bodyDiff",
        )
        assertTrue(
            bodyAdded.all { it.contains("qty") && it.contains(":42") },
            "Added lines must ONLY contain the new body payload, got:\n$bodyDiff",
        )
        assertFalse(bodyDiff.contains("mcpConfig"), "HTTP request save must not leak mcpConfig into YAML:\n$bodyDiff")
        assertFalse(bodyDiff.contains("List Orders"), "Untouched sibling request must not appear in diff:\n$bodyDiff")

        // Commit body change before header test
        assertTrue(manager.commit(clone.workingDirectory, "Update order qty").isSuccess)
        assertEquals(1, manager.checkStatus(clone.workingDirectory).aheadCount)

        // ── 3. Edit ONLY a single HTTP header value on List Orders and save ──
        val listNode = state.collections.first().children.first { it.id == "req-list" }
        state.openRequest(
            requestId = listNode.id,
            name = listNode.name,
            method = listNode.method ?: HttpMethodType.GET,
            url = listNode.url.orEmpty(),
        )
        val listTab = state.activeTab!!
        val traceHeader = listTab.headers.first { it.key == "X-Trace-Id" }
        traceHeader.value = "trace-999"
        listTab.syncSystemHeaders()
        assertTrue(state.syncTabToCollectionNode(listTab))
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")

        val headerStatus = manager.checkStatus(clone.workingDirectory)
        assertEquals(1, headerStatus.changes.size)
        val headerChange = headerStatus.changes.single()
        val headerDiff = manager.getFileDiff(clone.workingDirectory, headerChange.relativePath, headerChange.changeKind)
        val (hdrRemoved, hdrAdded) = extractChangedLines(headerDiff)
        assertTrue(hdrRemoved.isNotEmpty() && hdrAdded.isNotEmpty(), "Expected non-empty header diff:\n$headerDiff")
        assertEquals(hdrAdded.size, headerChange.additions)
        assertEquals(hdrRemoved.size, headerChange.deletions)
        assertTrue(
            hdrRemoved.all { it.contains("trace-1") },
            "Removed lines must ONLY contain old header value 'trace-1', got:\n$headerDiff",
        )
        assertTrue(
            hdrAdded.all { it.contains("trace-999") },
            "Added lines must ONLY contain new header value 'trace-999', got:\n$headerDiff",
        )
        assertFalse(headerDiff.contains("Create Order"), "Untouched sibling request must not appear in diff:\n$headerDiff")

        // Commit header update, then add ONE new HTTP header and verify zero deletions & no reordering
        assertTrue(manager.commit(clone.workingDirectory, "Update trace header").isSuccess)
        assertEquals(2, manager.checkStatus(clone.workingDirectory).aheadCount)

        listTab.headers.add(MutableKeyValue(key = "X-Client-Version", value = "2.5.0", enabled = true, kind = HeaderKind.USER))
        listTab.syncSystemHeaders()
        assertTrue(state.syncTabToCollectionNode(listTab))
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")

        val addHdrStatus = manager.checkStatus(clone.workingDirectory)
        val addHdrChange = addHdrStatus.changes.single()
        val addHdrDiff = manager.getFileDiff(clone.workingDirectory, addHdrChange.relativePath, addHdrChange.changeKind)
        val (addHdrRemoved, addHdrAdded) = extractChangedLines(addHdrDiff)
        assertTrue(addHdrRemoved.isEmpty(), "Adding a header must not remove any lines:\n$addHdrDiff")
        assertEquals(0, addHdrChange.deletions)
        assertEquals(addHdrAdded.size, addHdrChange.additions)
        assertTrue(addHdrAdded.any { it.contains("X-Client-Version") }, "Added lines must include X-Client-Version:\n$addHdrDiff")
        assertTrue(addHdrAdded.any { it.contains("2.5.0") }, "Added lines must include 2.5.0:\n$addHdrDiff")

        // Commit, push, pull, re-save -> must remain 100% clean
        assertTrue(manager.commit(clone.workingDirectory, "Add client version header").isSuccess)
        assertTrue(manager.push(clone.workingDirectory, "main").isSuccess)
        val beforePull = WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
        assertTrue(manager.pull(clone.workingDirectory, "main").isSuccess)
        WorkspaceRepository.syncFromGitRepository(state, remoteUrl, "main", beforePull)
        assertTrue(WorkspaceRepository.save(state), "WorkspaceRepository.save failed: ${state.errorDialogMessage}")
        val finalStatus = manager.checkStatus(clone.workingDirectory)
        assertTrue(finalStatus.isClean, "Repo must stay clean after commit -> push -> pull -> save")
        assertEquals(0, finalStatus.aheadCount)
    }

    @Test
    fun freshly_pulled_collection_edit_body_and_header_produces_strictly_minimal_diff() = runBlocking {
        val executor = DesktopGitCliExecutor()
        val remoteRepoDir = File(tempDir, "remote2.git").apply { mkdirs() }
        val storageA = File(tempDir, "git-storage-a").apply { mkdirs() }
        val storageB = File(tempDir, "git-storage-b").apply { mkdirs() }
        assertTrue(executor.execute(remoteRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)
        val remoteUrl = remoteRepoDir.absolutePath

        // Teammate A creates, saves, commits, and pushes a collection with 2 requests
        val managerA = GitRepositoryManager(executor = executor, baseStorageDir = storageA.absolutePath)
        val cloneA = managerA.ensureClonedOrCheckedOut(remoteUrl, "main")
        configureGitUser(executor, File(cloneA.workingDirectory))

        val stateA = AppState(openDefaultTab = false).also(createdStates::add)
        stateA.collections.clear()
        stateA.gitRepositoryManager = managerA

        val colA = stateA.createNewCollection(
            initialName = "Billing API",
            storageExtension = StorageExtension(
                type = StorageType.GIT,
                git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
            ),
        )
        stateA.addRequestToCollection(colA.id)
        val tabA = stateA.activeTab!!
        tabA.name = "Create Invoice"
        tabA.method = HttpMethodType.POST
        tabA.url = "https://billing.example.com/invoices"
        tabA.headers.add(MutableKeyValue(key = "X-Currency", value = "EUR", enabled = true, kind = HeaderKind.USER))
        tabA.bodyType = BodyType.JSON
        tabA.bodyContent = """{"amount":100}"""
        tabA.bodyContents[BodyType.JSON] = """{"amount":100}"""
        tabA.syncSystemHeaders()
        assertTrue(stateA.syncTabToCollectionNode(tabA))
        assertTrue(WorkspaceRepository.save(stateA))
        assertTrue(managerA.commit(cloneA.workingDirectory, "Teammate A initial push").isSuccess)
        assertTrue(managerA.push(cloneA.workingDirectory, "main").isSuccess)

        // Teammate B clones the repo fresh, pulls to discover the collection, opens Create Invoice,
        // changes ONLY X-Currency EUR -> USD, and saves
        val managerB = GitRepositoryManager(executor = executor, baseStorageDir = storageB.absolutePath)
        val cloneB = managerB.ensureClonedOrCheckedOut(remoteUrl, "main")
        configureGitUser(executor, File(cloneB.workingDirectory))

        val stateB = AppState(openDefaultTab = false).also(createdStates::add)
        stateB.collections.clear()
        stateB.gitRepositoryManager = managerB

        val beforePullB = WorkspaceRepository.snapshotGitRepositoryInventory(stateB, remoteUrl)
        assertTrue(managerB.pull(cloneB.workingDirectory, "main").isSuccess)
        val pullSummary = WorkspaceRepository.syncFromGitRepository(stateB, remoteUrl, "main", beforePullB)
        assertEquals(1, pullSummary.collectionsAdded)
        assertTrue(managerB.checkStatus(cloneB.workingDirectory).isClean)

        val pulledCol = stateB.collections.single { it.name == "Billing API" }
        val pulledReq = pulledCol.children.single { it.name == "Create Invoice" }
        stateB.openRequest(
            requestId = pulledReq.id,
            name = pulledReq.name,
            method = pulledReq.method ?: HttpMethodType.POST,
            url = pulledReq.url.orEmpty(),
        )
        val tabB = stateB.activeTab!!
        tabB.headers.first { it.key == "X-Currency" }.value = "USD"
        tabB.syncSystemHeaders()
        assertTrue(stateB.syncTabToCollectionNode(tabB))
        assertTrue(WorkspaceRepository.save(stateB))

        val statusB = managerB.checkStatus(cloneB.workingDirectory)
        assertEquals(1, statusB.changes.size)
        val changeB = statusB.changes.single()
        val diffB = managerB.getFileDiff(cloneB.workingDirectory, changeB.relativePath, changeB.changeKind)
        val (removedB, addedB) = extractChangedLines(diffB)
        assertTrue(removedB.isNotEmpty() && addedB.isNotEmpty(), "Expected header change diff:\n$diffB")
        assertEquals(addedB.size, changeB.additions)
        assertEquals(removedB.size, changeB.deletions)
        assertTrue(
            removedB.all { it.contains("EUR") },
            "Teammate B removed lines must ONLY contain 'EUR', got:\n$diffB",
        )
        assertTrue(
            addedB.all { it.contains("USD") },
            "Teammate B added lines must ONLY contain 'USD', got:\n$diffB",
        )
    }
}
