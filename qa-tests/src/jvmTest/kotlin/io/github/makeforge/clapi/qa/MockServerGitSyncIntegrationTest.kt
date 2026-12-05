package io.github.makeforge.clapi.qa

import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.core.network.grpc.NettyDynamicGrpcClient
import io.github.makeforge.clapi.core.model.storage.GitStorageConfig
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.git.DesktopGitCliExecutor
import io.github.makeforge.clapi.core.storage.git.GitRepositoryManager
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.OpenCollectionSchemaValidator
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MockServerGitSyncIntegrationTest {

    private lateinit var tempDir: File
    private var previousCanonicalRepo = WorkspaceRepository.canonicalRepository
    private val createdStates = mutableListOf<AppState>()

    @Before
    fun setUp() {
        tempDir = File.createTempFile("clapi_mock_git_sync_", "").apply {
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

    @Test
    fun localPersistenceReloadsCleanlyAndKeepsOpenCollectionWorkspaceValid() = runBlocking {
        val workspaceDir = File(tempDir, "workspace")
        val state1 = AppState(openDefaultTab = false).also(createdStates::add)
        state1.createNewCollection("Orders API")
        val created = state1.mockServerManager.createFromStarter("Orders Mock", port = 0)
        state1.mockServersExpanded = true
        assertTrue(WorkspaceRepository.save(state1))

        // Verify mock-servers.json exists and workspace.json passes OpenCollection v1.0.0 schema validation
        val mockFile = File(workspaceDir, "mock-servers.json")
        assertTrue(mockFile.exists(), "Expected mock-servers.json to be written")

        val workspaceFile = File(workspaceDir, "workspace.json")
        assertTrue(workspaceFile.exists(), "Expected workspace.json to be written")
        val workspaceJson = workspaceFile.readText()
        assertFalse(workspaceJson.contains("clapiMock"), "workspace.json must not contain mock server schema payloads")
        val schemaValidator = OpenCollectionSchemaValidator()
        val errors = schemaValidator.validate(workspaceJson)
        assertTrue(errors.isEmpty(), "Expected OpenCollection v1.0.0 compliance, got errors: $errors")

        // Reload into a fresh AppState and verify mock server + sidebar expanded state persist
        val state2 = AppState(openDefaultTab = false).also(createdStates::add)
        WorkspaceRepository.load(state2)
        assertTrue(state2.mockServersExpanded)
        val reloaded = state2.mockServerManager.findRecord(created.id)
        assertNotNull(reloaded)
        assertEquals("Orders Mock", reloaded.displayName)
    }

    @Test
    fun gitSyncSharesRepoWithCollectionStaysCleanAfterTrafficAndHotReloadsOnPull() = runBlocking {
        val executor = DesktopGitCliExecutor()
        val bareRepoDir = File(tempDir, "remote.git").apply { mkdirs() }
        val storageDir = File(tempDir, "git-storage").apply { mkdirs() }
        val externalCloneDir = File(tempDir, "external-clone")

        assertTrue(executor.execute(bareRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)

        val gitManager = GitRepositoryManager(
            executor = executor,
            baseStorageDir = storageDir.absolutePath,
        )
        val remoteUrl = bareRepoDir.absolutePath

        val state = AppState(openDefaultTab = false).also(createdStates::add)
        state.gitRepositoryManager = gitManager

        // Configure shared Git repo on both a Collection and a Mock Server
        gitManager.ensureClonedOrCheckedOut(remoteUrl, "main")
        val repoDir = gitManager.getRepositoryDirectory(remoteUrl)
        // Configure git user identity & disable GPG signing for temporary test repo
        executor.execute(repoDir, listOf("config", "user.name", "Clapi Test"))
        executor.execute(repoDir, listOf("config", "user.email", "test@clapi.local"))
        executor.execute(repoDir, listOf("config", "commit.gpgsign", "false"))

        val gitStorageExt = StorageExtension(
            type = StorageType.GIT,
            git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
        )
        val collection = state.createNewCollection(
            initialName = "Shared API",
            storageExtension = gitStorageExt,
        )

        val initialYaml = """
            clapiMock: "1.0.0"
            protocol: http
            info:
              name: "Payments Mock"
            server:
              host: "127.0.0.1"
              port: 0
            routes:
              - id: pay
                method: GET
                path: /payments/status
                response:
                  status: 200
                  body: '{"version": "v1"}'
        """.trimIndent()
        val createResult = state.mockServerManager.createFromYaml(initialYaml, storage = gitStorageExt)
        assertTrue(createResult.valid, "Initial mock YAML should be valid: ${createResult.issues}")
        val mockRecord = createResult.record

        // Export both collection and mock server to the shared Git clone, commit, and push
        WorkspaceRepository.exportCollectionToGitRepository(state, collection)
        val mockYamlPath = WorkspaceRepository.exportMockServerToGitRepository(state, mockRecord)
        assertTrue(File(mockYamlPath).exists(), "Expected exported mock.clapi.yaml at $mockYamlPath")
        assertTrue(
            File(gitManager.getCollectionDirectory(remoteUrl, collection.name), "collection.opencollection.yaml").exists(),
            "Expected collection.opencollection.yaml in shared repo",
        )

        val commitRes = gitManager.commit(repoDir, "Initial shared collection and mock server")
        assertTrue(commitRes.isSuccess, "Commit failed: ${commitRes.stderr}")
        val pushRes = gitManager.push(repoDir, "main")
        assertTrue(pushRes.isSuccess, "Push failed: ${pushRes.stderr}")

        val cleanStatusBefore = gitManager.checkStatus(repoDir)
        assertTrue(cleanStatusBefore.isClean, "Repo should be clean after initial push: ${cleanStatusBefore.changes}")

        // Start server, send 50 HTTP requests, stop, and assert 0 dirty Git files!
        val runtime = state.mockServerManager.start(mockRecord.id)
        assertTrue(runtime.isRunning, "Mock server should start cleanly: ${runtime.lastError}")
        val endpointUrl = runtime.endpointUrl!!

        repeat(50) {
            val (code, body) = httpGet("$endpointUrl/payments/status")
            assertEquals(200, code)
            assertTrue(body.contains("v1"))
        }
        assertEquals(50, state.mockServerManager.getTrafficSnapshot(mockRecord.id).size)

        val statusWhileRunning = gitManager.checkStatus(repoDir)
        assertTrue(statusWhileRunning.isClean, "Running server & 50 requests must leave 0 dirty Git files: ${statusWhileRunning.changes}")

        // Push an external edit to Payments_Mock/mock.clapi.yaml from a second clone
        assertTrue(executor.execute(tempDir.absolutePath, listOf("clone", remoteUrl, externalCloneDir.absolutePath)).isSuccess)
        executor.execute(externalCloneDir.absolutePath, listOf("config", "user.name", "Teammate"))
        executor.execute(externalCloneDir.absolutePath, listOf("config", "user.email", "teammate@clapi.local"))
        executor.execute(externalCloneDir.absolutePath, listOf("config", "commit.gpgsign", "false"))

        val extMockFile = File(externalCloneDir, "Payments_Mock/mock.clapi.yaml")
        assertTrue(extMockFile.exists(), "Expected Payments_Mock/mock.clapi.yaml in external clone")
        extMockFile.writeText(
            """
            clapiMock: "1.0.0"
            protocol: http
            info:
              name: "Payments Mock"
            server:
              host: "127.0.0.1"
              port: 0
            routes:
              - id: pay
                method: GET
                path: /payments/status
                response:
                  status: 200
                  body: '{"version": "v2-pulled"}'
            """.trimIndent()
        )
        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("add", "-A")).isSuccess)
        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("commit", "-m", "Update mock response to v2")).isSuccess)
        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("push", "origin", "main")).isSuccess)

        // Pull in Clapi while mock server is STILL RUNNING -> reload + automatic live hot-reload!
        val pullRes = gitManager.pull(repoDir, "main")
        assertTrue(pullRes.isSuccess, "Pull failed: ${pullRes.stderr}")

        val reloadedCount = WorkspaceRepository.reloadMockServersFromGitRepository(state, remoteUrl)
        assertEquals(1, reloadedCount)

        // Verify live running server immediately serves v2-pulled without restart!
        val (afterPullCode, afterPullBody) = httpGet("$endpointUrl/payments/status")
        assertEquals(200, afterPullCode)
        assertTrue(afterPullBody.contains("v2-pulled"), "Expected hot-reloaded v2-pulled body, got: $afterPullBody")

        // Stop server and confirm repo remains completely clean
        state.mockServerManager.stop(mockRecord.id)
        val finalStatus = gitManager.checkStatus(repoDir)
        assertTrue(finalStatus.isClean, "Repo must remain clean after stop: ${finalStatus.changes}")
    }

    @Test
    fun gitSyncGrpcMockWithRelativeProtoFileStaysCleanAndHotReloadsOnPull() = runBlocking {
        val executor = DesktopGitCliExecutor()
        val bareRepoDir = File(tempDir, "grpc-remote.git").apply { mkdirs() }
        val storageDir = File(tempDir, "grpc-git-storage").apply { mkdirs() }
        val externalCloneDir = File(tempDir, "grpc-external-clone")

        assertTrue(executor.execute(bareRepoDir.absolutePath, listOf("init", "--bare", "-b", "main")).isSuccess)

        val gitManager = GitRepositoryManager(
            executor = executor,
            baseStorageDir = storageDir.absolutePath,
        )
        val remoteUrl = bareRepoDir.absolutePath

        val state = AppState(openDefaultTab = false).also(createdStates::add)
        state.gitRepositoryManager = gitManager

        gitManager.ensureClonedOrCheckedOut(remoteUrl, "main")
        val repoDir = gitManager.getRepositoryDirectory(remoteUrl)
        executor.execute(repoDir, listOf("config", "user.name", "Clapi Test"))
        executor.execute(repoDir, listOf("config", "user.email", "test@clapi.local"))
        executor.execute(repoDir, listOf("config", "commit.gpgsign", "false"))

        val gitStorageExt = StorageExtension(
            type = StorageType.GIT,
            git = GitStorageConfig(remoteUrl = remoteUrl, branch = "main"),
        )

        // Place a relative .proto file inside <repo>/<sanitizedMockDir>/protos/service.proto
        val mockDir = File(gitManager.getMockServerDirectory(remoteUrl, "Billing gRPC Mock"))
        val protoFile = File(mockDir, "protos/service.proto").apply {
            parentFile.mkdirs()
            writeText(
                """
                syntax = "proto3";
                package billing;
                service BillingService {
                  rpc GetInvoice (InvoiceReq) returns (InvoiceResp);
                }
                message InvoiceReq {
                  string invoice_id = 1;
                }
                message InvoiceResp {
                  string invoice_id = 1;
                  string status = 2;
                }
                """.trimIndent()
            )
        }

        val initialGrpcYaml = """
            clapiMock: "1.0.0"
            protocol: grpc
            info:
              name: "Billing gRPC Mock"
            server:
              host: "127.0.0.1"
              port: 0
            grpc:
              reflectionEnabled: true
              protoFiles:
                - protos/service.proto
              methods:
                - id: get-invoice
                  service: billing.BillingService
                  method: GetInvoice
                  response:
                    status: OK
                    body: '{"invoice_id":"{{req.body.invoice_id}}","status":"V1_PENDING"}'
        """.trimIndent()

        val created = state.mockServerManager.createFromYaml(initialGrpcYaml, storage = gitStorageExt)
        assertTrue(created.valid, "Initial gRPC YAML should be valid: ${created.issues}")
        val mockRecord = created.record

        val exportedPath = WorkspaceRepository.exportMockServerToGitRepository(state, mockRecord)
        assertTrue(File(exportedPath).exists(), "Expected exported mock.clapi.yaml at $exportedPath")
        assertTrue(gitManager.commit(repoDir, "Add Billing gRPC mock and relative proto").isSuccess)
        assertTrue(gitManager.push(repoDir, "main").isSuccess)
        assertTrue(gitManager.checkStatus(repoDir).isClean)

        // Start gRPC mock (resolves protos/service.proto relative to Git mock dir) & execute 20 live unary RPC calls
        val runtime = state.mockServerManager.start(mockRecord.id)
        assertTrue(runtime.isRunning, "gRPC Git mock should start cleanly: ${runtime.lastError}")
        val port = runtime.boundPort!!

        val grpcClient = NettyDynamicGrpcClient()
        repeat(20) { idx ->
            val resp = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "git-grpc-$idx",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = protoFile.absolutePath,
                    fullMethodName = "billing.BillingService/GetInvoice",
                    jsonPayload = """{"invoice_id":"inv-$idx"}""",
                )
            )
            assertEquals(0, resp.statusCode, "RPC #$idx failed: ${resp.errorMessage}")
            assertTrue(resp.responseJson.orEmpty().contains("V1_PENDING"))
        }
        assertEquals(20, state.mockServerManager.getTrafficSnapshot(mockRecord.id).size)
        assertTrue(
            gitManager.checkStatus(repoDir).isClean,
            "20 gRPC calls must leave 0 dirty Git files",
        )

        // Teammate pushes updated mock.clapi.yaml from external clone
        assertTrue(executor.execute(tempDir.absolutePath, listOf("clone", remoteUrl, externalCloneDir.absolutePath)).isSuccess)
        executor.execute(externalCloneDir.absolutePath, listOf("config", "user.name", "Teammate"))
        executor.execute(externalCloneDir.absolutePath, listOf("config", "user.email", "teammate@clapi.local"))
        executor.execute(externalCloneDir.absolutePath, listOf("config", "commit.gpgsign", "false"))

        val extYaml = File(externalCloneDir, "Billing_gRPC_Mock/mock.clapi.yaml")
        assertTrue(extYaml.exists(), "Expected Billing_gRPC_Mock/mock.clapi.yaml in external clone")
        extYaml.writeText(initialGrpcYaml.replace("V1_PENDING", "V2_PAID_PULLED"))

        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("add", "-A")).isSuccess)
        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("commit", "-m", "Update gRPC invoice status to V2")).isSuccess)
        assertTrue(executor.execute(externalCloneDir.absolutePath, listOf("push", "origin", "main")).isSuccess)

        // Pull in Clapi while gRPC mock is still running -> live hot-reload without restart
        assertTrue(gitManager.pull(repoDir, "main").isSuccess)
        val reloaded = WorkspaceRepository.reloadMockServersFromGitRepository(state, remoteUrl)
        assertEquals(1, reloaded)

        val afterPull = grpcClient.executeUnary(
            GrpcCallRequest(
                requestId = "git-grpc-after-pull",
                host = "127.0.0.1",
                port = port,
                useTls = false,
                protoFilePath = protoFile.absolutePath,
                fullMethodName = "billing.BillingService/GetInvoice",
                jsonPayload = """{"invoice_id":"inv-99"}""",
            )
        )
        assertEquals(0, afterPull.statusCode)
        assertTrue(
            afterPull.responseJson.orEmpty().contains("V2_PAID_PULLED"),
            "Expected live hot-reloaded V2_PAID_PULLED, got: ${afterPull.responseJson}",
        )

        state.mockServerManager.stop(mockRecord.id)
        assertTrue(gitManager.checkStatus(repoDir).isClean)
    }

    private fun httpGet(url: String): Pair<Int, String> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }
}
