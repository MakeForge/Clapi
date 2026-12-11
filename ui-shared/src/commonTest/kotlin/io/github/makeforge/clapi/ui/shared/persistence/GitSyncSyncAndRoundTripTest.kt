package io.github.makeforge.clapi.ui.shared.persistence

import androidx.compose.runtime.mutableStateListOf
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.Environment
import io.github.makeforge.clapi.core.model.opencollection.RegularVariable
import io.github.makeforge.clapi.core.model.opencollection.SecretVariable
import io.github.makeforge.clapi.core.model.opencollection.VariableValue
import io.github.makeforge.clapi.core.model.storage.GitStorageConfig
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.git.DesktopGitCliExecutor
import io.github.makeforge.clapi.core.storage.git.GitChangeKind
import io.github.makeforge.clapi.core.storage.git.GitRepositoryManager
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.OpenCollectionSerializer
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.EnvState
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitSyncSyncAndRoundTripTest {

    private fun withTempWorkspace(block: (tempDir: File, state: AppState, manager: GitRepositoryManager, executor: DesktopGitCliExecutor) -> Unit) {
        val tempDir = File.createTempFile("clapi_git_sync_rt_", "").apply {
            delete()
            mkdirs()
        }
        val prevRepo = WorkspaceRepository.canonicalRepository
        try {
            val storageDir = File(tempDir, "storage").apply { mkdirs() }
            val workspaceDir = File(tempDir, "workspace").apply { mkdirs() }
            WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = workspaceDir.absolutePath)

            val executor = DesktopGitCliExecutor()
            val manager = GitRepositoryManager(executor, storageDir.absolutePath)
            val state = AppState(openDefaultTab = false).apply {
                collections.clear()
                environments.clear()
                gitRepositoryManager = manager
            }
            block(tempDir, state, manager, executor)
        } finally {
            WorkspaceRepository.canonicalRepository = prevRepo
            tempDir.deleteRecursively()
        }
    }

    private suspend fun configureGitUser(executor: DesktopGitCliExecutor, dir: File) {
        executor.execute(dir.absolutePath, listOf("config", "user.name", "Test User"))
        executor.execute(dir.absolutePath, listOf("config", "user.email", "test@example.com"))
        executor.execute(dir.absolutePath, listOf("config", "commit.gpgsign", "false"))
        executor.execute(dir.absolutePath, listOf("config", "pull.rebase", "false"))
    }

    @Test
    fun commit_push_pull_round_trip_produces_zero_diff_and_tracks_ahead_count() = withTempWorkspace { tempDir, state, manager, executor ->
        runBlocking {
            val remoteRepoDir = File(tempDir, "empty-remote.git").apply { mkdirs() }
            assertTrue(executor.execute(remoteRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)
            val remoteUrl = remoteRepoDir.absolutePath

            val clone = manager.ensureClonedOrCheckedOut(remoteUrl, "main")
            val repoDir = File(clone.workingDirectory)
            configureGitUser(executor, repoDir)

            // Repro collection: has authApiPlacement = "header" (the exact field previously dropped on pull!)
            // plus 3 requests with varied fields.
            val collection = CollectionNode(
                id = "col-mock-examples",
                name = "Mock Server Examples",
                isFolder = true,
                kind = RequestKind.COLLECTION,
                authApiPlacement = "header",
                storageExtension = StorageExtension(
                    type = StorageType.GIT,
                    git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
                ),
                children = mutableStateListOf(
                    CollectionNode(
                        id = "req-1",
                        name = "List Users",
                        isFolder = false,
                        method = HttpMethodType.GET,
                        url = "http://localhost:8080/api/users",
                        bodyType = BodyType.NONE,
                        authType = AuthType.NONE,
                        authApiPlacement = "header",
                        requestRef = "ref-1",
                    ),
                    CollectionNode(
                        id = "req-2",
                        name = "Create User",
                        isFolder = false,
                        method = HttpMethodType.POST,
                        url = "http://localhost:8080/api/users",
                        bodyType = BodyType.JSON,
                        bodyContent = """{"name":"Ada"}""",
                        headerEntries = listOf(KeyValueEntry("Content-Type", "application/json", enabled = true)),
                        authType = AuthType.BEARER,
                        authToken = "{{token}}",
                        requestRef = "ref-2",
                    ),
                    CollectionNode(
                        id = "req-3",
                        name = "Search Users",
                        isFolder = false,
                        method = HttpMethodType.GET,
                        url = "http://localhost:8080/api/search",
                        queryEntries = listOf(KeyValueEntry("q", "ada", enabled = true)),
                        bodyType = null,
                        authType = AuthType.API_KEY,
                        authApiKey = "X-Api-Key",
                        authApiValue = "secret",
                        authApiPlacement = "query",
                    ),
                ),
            )
            state.collections.add(collection)

            // 1. Export -> checkStatus shows added file and diff is readable
            WorkspaceRepository.exportCollectionToGitRepository(state, collection)
            val dirtyStatus = manager.checkStatus(clone.workingDirectory)
            assertFalse(dirtyStatus.isClean)
            assertEquals(1, dirtyStatus.changes.size)
            val addedDiff = manager.getFileDiff(
                clone.workingDirectory,
                dirtyStatus.changes.first().relativePath,
                dirtyStatus.changes.first().changeKind,
            )
            assertTrue(addedDiff.contains("+++ b/Mock_Server_Examples/collection.opencollection.yaml"))
            assertTrue(addedDiff.contains("+"))

            // 2. Commit -> working tree clean, aheadCount == 1
            assertTrue(manager.commit(clone.workingDirectory, "Initial sync").isSuccess)
            val postCommitStatus = manager.checkStatus(clone.workingDirectory)
            assertTrue(postCommitStatus.isClean)
            assertEquals(1, postCommitStatus.aheadCount, "Expected 1 local commit pending push after initial commit")
            assertEquals(0, postCommitStatus.behindCount)

            // 3. Push -> aheadCount == 0
            assertTrue(manager.push(clone.workingDirectory, "main").isSuccess)
            val postPushStatus = manager.checkStatus(clone.workingDirectory)
            assertTrue(postPushStatus.isClean)
            assertEquals(0, postPushStatus.aheadCount, "Expected 0 commits ahead after push")

            // 4. Pull + syncFromGitRepository + full WorkspaceRepository.save (which re-exports Git collections)
            val beforeInventory = WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
            assertTrue(manager.pull(clone.workingDirectory, "main").isSuccess)
            val summary = WorkspaceRepository.syncFromGitRepository(state, remoteUrl, "main", beforeInventory)
            assertFalse(summary.hasChanges, "Pulling immediately after push should report no workspace changes")

            // Force explicit re-export to verify byte-for-byte round-trip idempotency
            val reloaded = OpenCollectionSerializer.deserializeYaml(
                File(repoDir, "Mock_Server_Examples/collection.opencollection.yaml").readText()
            ).toCollectionNode(preserveIds = true).copy(
                id = collection.id,
                storageExtension = collection.storageExtension,
            )
            assertEquals("header", reloaded.authApiPlacement, "Collection authApiPlacement must survive round-trip")
            state.collections[0] = reloaded
            WorkspaceRepository.exportCollectionToGitRepository(state, reloaded)

            val postPullStatus = manager.checkStatus(clone.workingDirectory)
            assertTrue(
                postPullStatus.isClean && postPullStatus.changes.isEmpty(),
                "Expected zero diff after commit -> push -> pull -> re-export, got: ${postPullStatus.changes}",
            )
        }
    }

    @Test
    fun pull_discovers_added_and_deleted_collections_mocks_and_environments() = withTempWorkspace { tempDir, state, manager, executor ->
        runBlocking {
            val remoteRepoDir = File(tempDir, "shared-remote.git").apply { mkdirs() }
            assertTrue(executor.execute(remoteRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)
            val remoteUrl = remoteRepoDir.absolutePath

            // Local Clapi clone + initial collection
            val clone = manager.ensureClonedOrCheckedOut(remoteUrl, "main")
            val repoDir = File(clone.workingDirectory)
            configureGitUser(executor, repoDir)

            val usersCol = CollectionNode(
                id = "col-users",
                name = "Users API",
                isFolder = true,
                kind = RequestKind.COLLECTION,
                storageExtension = StorageExtension(
                    type = StorageType.GIT,
                    git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
                ),
            )
            state.collections.add(usersCol)
            state.environments.add(
                EnvState(
                    name = "Personal Local",
                    variables = listOf(MutableKeyValue(key = "localOnly", value = "keep-me")),
                )
            )
            WorkspaceRepository.exportCollectionToGitRepository(state, usersCol)
            assertTrue(manager.commit(clone.workingDirectory, "Initial Users API").isSuccess)
            assertTrue(manager.push(clone.workingDirectory, "main").isSuccess)

            // Peer clones repo and adds a new collection, a new mock server, and a new environment
            val peerDir = File(tempDir, "peer").apply { mkdirs() }
            assertTrue(executor.execute(tempDir.absolutePath, listOf("clone", "--branch", "main", remoteUrl, peerDir.absolutePath)).isSuccess)
            configureGitUser(executor, peerDir)

            val ordersCol = CollectionNode(
                id = "col-orders",
                name = "Orders API",
                isFolder = true,
                kind = RequestKind.COLLECTION,
                storageExtension = StorageExtension(
                    type = StorageType.GIT,
                    git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
                ),
            )
            File(peerDir, "Orders_API").apply { mkdirs() }
            File(peerDir, "Orders_API/collection.opencollection.yaml").writeText(
                OpenCollectionSerializer.serializeYaml(ordersCol.toOpenCollectionDocument())
            )

            File(peerDir, "Payments_Mock").apply { mkdirs() }
            File(peerDir, "Payments_Mock/mock.clapi.yaml").writeText(
                MockServerSerializer.starterYaml("Payments Mock", port = 0)
            )

            val stagingEnv = Environment(
                name = "Staging",
                variables = listOf(
                    RegularVariable(name = "baseUrl", value = VariableValue.of("https://staging.example.com")),
                    SecretVariable(name = "apiSecret", secret = true),
                ),
            )
            File(peerDir, "environments").apply { mkdirs() }
            File(peerDir, "environments/Staging.yaml").writeText(
                OpenCollectionSerializer.serializeEnvironmentYaml(stagingEnv)
            )

            assertTrue(executor.execute(peerDir.absolutePath, listOf("add", "-A")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("commit", "-m", "Add Orders, Mock, and Staging env")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("push", "origin", "main")).isSuccess)

            // Clapi pulls -> discovers all 3 new resources!
            val beforePull1 = WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
            assertTrue(manager.pull(clone.workingDirectory, "main").isSuccess)
            val summary1 = WorkspaceRepository.syncFromGitRepository(state, remoteUrl, "main", beforePull1)

            assertEquals(1, summary1.collectionsAdded)
            assertEquals(1, summary1.mockServersAdded)
            assertEquals(1, summary1.environmentsAdded)
            assertNotNull(state.collections.firstOrNull { it.name == "Orders API" })
            assertNotNull(state.mockServerManager.findRecord("Payments Mock"))
            val syncedStaging = state.environments.firstOrNull { it.name == "Staging" }
            assertNotNull(syncedStaging)
            // Populate a local secret value to verify subsequent pull preserves it
            syncedStaging.variables.first { it.key == "apiSecret" }.value = "local-super-secret"

            // Peer updates Staging env, deletes Orders API and Payments Mock
            val updatedStaging = Environment(
                name = "Staging",
                variables = listOf(
                    RegularVariable(name = "baseUrl", value = VariableValue.of("https://staging-v2.example.com")),
                    SecretVariable(name = "apiSecret", secret = true),
                ),
            )
            File(peerDir, "environments/Staging.yaml").writeText(
                OpenCollectionSerializer.serializeEnvironmentYaml(updatedStaging)
            )
            File(peerDir, "Orders_API").deleteRecursively()
            File(peerDir, "Payments_Mock").deleteRecursively()

            assertTrue(executor.execute(peerDir.absolutePath, listOf("add", "-A")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("commit", "-m", "Update Staging, delete Orders and Mock")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("push", "origin", "main")).isSuccess)

            // Clapi pulls -> removes Orders API & Payments Mock, updates Staging while keeping local secret & Personal Local env
            val beforePull2 = WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
            assertTrue(manager.pull(clone.workingDirectory, "main").isSuccess)
            val summary2 = WorkspaceRepository.syncFromGitRepository(state, remoteUrl, "main", beforePull2)

            assertEquals(1, summary2.collectionsRemoved)
            assertEquals(1, summary2.mockServersRemoved)
            assertEquals(1, summary2.environmentsUpdated)
            assertNull(state.collections.firstOrNull { it.name == "Orders API" })
            assertNull(state.mockServerManager.findRecord("Payments Mock"))
            val updatedEnvState = state.environments.firstOrNull { it.name == "Staging" }
            assertNotNull(updatedEnvState)
            assertEquals("https://staging-v2.example.com", updatedEnvState.variables.first { it.key == "baseUrl" }.value)
            assertEquals("local-super-secret", updatedEnvState.variables.first { it.key == "apiSecret" }.value)
            assertNotNull(state.environments.firstOrNull { it.name == "Personal Local" })

            // Peer deletes Staging env -> Clapi pulls -> Staging removed, Personal Local preserved
            File(peerDir, "environments/Staging.yaml").delete()
            assertTrue(executor.execute(peerDir.absolutePath, listOf("add", "-A")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("commit", "-m", "Delete Staging env")).isSuccess)
            assertTrue(executor.execute(peerDir.absolutePath, listOf("push", "origin", "main")).isSuccess)

            val beforePull3 = WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
            assertTrue(manager.pull(clone.workingDirectory, "main").isSuccess)
            val summary3 = WorkspaceRepository.syncFromGitRepository(state, remoteUrl, "main", beforePull3)

            assertEquals(1, summary3.environmentsRemoved)
            assertNull(state.environments.firstOrNull { it.name == "Staging" })
            assertNotNull(state.environments.firstOrNull { it.name == "Personal Local" })
        }
    }

    @Test
    fun get_file_diff_returns_unified_diff_for_modified_and_deleted_files() = withTempWorkspace { tempDir, _, manager, executor ->
        runBlocking {
            val remoteRepoDir = File(tempDir, "diff-remote.git").apply { mkdirs() }
            assertTrue(executor.execute(remoteRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)
            val clone = manager.ensureClonedOrCheckedOut(remoteRepoDir.absolutePath, "main")
            val repoDir = File(clone.workingDirectory)
            configureGitUser(executor, repoDir)

            val file = File(repoDir, "Demo/collection.opencollection.yaml").apply {
                parentFile.mkdirs()
                writeText("opencollection: \"1.0.0\"\ninfo:\n  name: Demo\n")
            }
            assertTrue(manager.commit(clone.workingDirectory, "Base").isSuccess)

            // Modify file
            file.writeText("opencollection: \"1.0.0\"\ninfo:\n  name: Demo Updated\n")
            val modDiff = manager.getFileDiff(clone.workingDirectory, "Demo/collection.opencollection.yaml", GitChangeKind.MODIFIED)
            assertTrue(modDiff.contains("-  name: Demo"))
            assertTrue(modDiff.contains("+  name: Demo Updated"))

            // Delete file
            file.delete()
            val delDiff = manager.getFileDiff(clone.workingDirectory, "Demo/collection.opencollection.yaml", GitChangeKind.DELETED)
            assertTrue(delDiff.contains("-  name: Demo"))
        }
    }
}
