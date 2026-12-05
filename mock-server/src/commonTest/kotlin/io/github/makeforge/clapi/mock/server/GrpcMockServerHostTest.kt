package io.github.makeforge.clapi.mock.server

import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.WireFormat
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.core.network.grpc.NettyDynamicGrpcClient
import io.github.makeforge.clapi.mock.server.grpc.GrpcDynamicReflectionHandler
import io.grpc.ManagedChannelBuilder
import io.grpc.MethodDescriptor
import io.grpc.Status
import io.grpc.stub.ClientCalls
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GrpcMockServerHostTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val usersProto = """
        syntax = "proto3";
        package users;

        service UserService {
          rpc GetUser (GetUserRequest) returns (UserResponse);
          rpc DeleteUser (GetUserRequest) returns (UserResponse);
        }

        message GetUserRequest {
          string user_id = 1;
        }

        message UserResponse {
          string id = 1;
          string name = 2;
          int32 score = 3;
          bool active = 4;
          string region = 5;
          string leaked = 6;
        }
    """.trimIndent()

    @Test
    fun servesUnaryRpcsStatusCodesMetadataPredicatesReflectionSecretIsolationAndHotReload() = runTest {
        val tempProto = File.createTempFile("clapi_grpc_e2e_", ".proto").apply { writeText(usersProto) }
        val manager = MockServerManager(
            environmentProvider = MockEnvironmentProvider {
                MockEnvironmentContext(
                    nonSecretVariables = mapOf("region" to "eu-central"),
                    blockedSecretNames = setOf("dbPassword"),
                )
            },
        )
        val yaml = """
            clapiMock: "1.0.0"
            protocol: grpc
            info:
              name: "Users gRPC E2E"
            server:
              host: "127.0.0.1"
              port: 0
            grpc:
              reflectionEnabled: true
              inlineProtos:
                - name: users.proto
                  content: |
                    ${usersProto.replace("\n", "\n                    ")}
              methods:
                - id: not-found
                  service: users.UserService
                  method: GetUser
                  match:
                    body:
                      user_id: "404"
                  response:
                    status: NOT_FOUND
                    statusMessage: "User {{req.body.user_id}} missing"
                    trailers:
                      - name: x-err-code
                        value: MISSING_USER
                - id: vip-user
                  service: users.UserService
                  method: GetUser
                  match:
                    metadata:
                      x-tier: vip
                  response:
                    status: OK
                    headers:
                      - name: x-handled-by
                        value: vip-rule
                    body: |
                      {
                        "id": "{{req.body.user_id}}",
                        "name": "VIP {{req.metadata.x-caller | default: 'Guest'}}",
                        "score": 999,
                        "active": true,
                        "region": "{{region}}",
                        "leaked": "{{dbPassword | default: 'BLOCKED'}}"
                      }
                - id: default-user
                  service: users.UserService
                  method: GetUser
                  response:
                    status: OK
                    body: |
                      {
                        "id": "{{req.body.user_id}}",
                        "name": "{{${'$'}randomFullName}}",
                        "score": {{${'$'}randomInt(10, 99)}},
                        "active": {{${'$'}randomBoolean}},
                        "region": "{{region}}",
                        "leaked": "{{_secret.token | default: 'VAULT_BLOCKED'}}"
                      }
        """.trimIndent()

        val created = manager.createFromYaml(yaml)
        assertTrue(created.valid, "Expected valid gRPC YAML: ${created.issues}")
        val rt = manager.start(created.record.id)
        assertTrue(rt.isRunning, "gRPC mock should start cleanly: ${rt.lastError}")
        val port = rt.boundPort!!
        assertEquals("127.0.0.1:$port", rt.endpointUrl)

        val grpcClient = NettyDynamicGrpcClient()

        try {
            // 1. Default OK call -> dynamic typed protobuf fields (int32, bool) + secret isolation
            val okResp = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "req-1",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"user_id": "42"}""",
                )
            )
            assertEquals(Status.Code.OK.value(), okResp.statusCode, "Expected OK, got: ${okResp.errorMessage}")
            val okJson = json.parseToJsonElement(okResp.responseJson!!).jsonObject
            assertEquals("42", okJson["id"]!!.jsonPrimitive.content)
            assertTrue(okJson["score"]!!.jsonPrimitive.int in 10..99)
            assertEquals("eu-central", okJson["region"]!!.jsonPrimitive.content)
            assertEquals("VAULT_BLOCKED", okJson["leaked"]!!.jsonPrimitive.content)

            // 2. Metadata predicate match (x-tier: vip) + initial header + secret block
            val vipResp = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "req-2",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"user_id": "7"}""",
                    metadata = listOf("x-tier" to "vip", "x-caller" to "Alice"),
                )
            )
            assertEquals(Status.Code.OK.value(), vipResp.statusCode)
            val vipJson = json.parseToJsonElement(vipResp.responseJson!!).jsonObject
            assertEquals("VIP Alice", vipJson["name"]!!.jsonPrimitive.content)
            assertEquals(999, vipJson["score"]!!.jsonPrimitive.int)
            assertTrue(vipJson["active"]!!.jsonPrimitive.boolean)
            assertEquals("BLOCKED", vipJson["leaked"]!!.jsonPrimitive.content)
            assertTrue(vipResp.responseMetadata.any { it.first.equals("x-handled-by", ignoreCase = true) && it.second == "vip-rule" })

            // 3. Body predicate match -> NOT_FOUND + status message + trailers
            val nfResp = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "req-3",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"user_id": "404"}""",
                )
            )
            assertEquals(Status.Code.NOT_FOUND.value(), nfResp.statusCode)
            assertTrue(nfResp.statusDescription.contains("User 404 missing") || nfResp.errorMessage?.contains("User 404 missing") == true)

            // 4. Unmocked RPC -> UNIMPLEMENTED + recorded as unmatched in traffic buffer
            val unimplResp = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "req-4",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "users.UserService/DeleteUser",
                    jsonPayload = """{"user_id": "9"}""",
                )
            )
            assertEquals(Status.Code.UNIMPLEMENTED.value(), unimplResp.statusCode)
            val traffic = manager.getTrafficSnapshot(created.record.id)
            assertTrue(traffic.any {
                it.protocol == MockProtocol.GRPC &&
                    !it.isMatched &&
                    it.operationLabel == "users.UserService/DeleteUser" &&
                    it.responseStatusLabel == "UNIMPLEMENTED"
            })

            // 5. Live gRPC Server Reflection (v1 & v1alpha) lists users.UserService!
            val v1Services = queryReflectionListServices(port, GrpcDynamicReflectionHandler.V1_METHOD)
            assertTrue("users.UserService" in v1Services, "Expected users.UserService in v1 reflection: $v1Services")
            val v1AlphaServices = queryReflectionListServices(port, GrpcDynamicReflectionHandler.V1ALPHA_METHOD)
            assertTrue("users.UserService" in v1AlphaServices, "Expected users.UserService in v1alpha reflection: $v1AlphaServices")

            // 6. Zero-restart live hot-reload on same port!
            val reloadedYaml = yaml.replace(""""region": "{{region}}"""", """"region": "reloaded-grpc"""")
            val upd = manager.updateYaml(created.record.id, reloadedYaml)
            assertTrue(upd.valid && upd.hotReloaded)

            val afterReload = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "req-5",
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"user_id": "55"}""",
                )
            )
            assertEquals(Status.Code.OK.value(), afterReload.statusCode)
            assertEquals("reloaded-grpc", json.parseToJsonElement(afterReload.responseJson!!).jsonObject["region"]!!.jsonPrimitive.content)
        } finally {
            manager.stopAll()
            tempProto.delete()
        }
    }

    private fun queryReflectionListServices(port: Int, reflectionMethod: String): List<String> {
        val channel = ManagedChannelBuilder.forAddress("127.0.0.1", port).usePlaintext().build()
        try {
            val rawMarshaller = object : MethodDescriptor.Marshaller<ByteArray> {
                override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
                override fun parse(stream: InputStream): ByteArray = stream.readBytes()
            }
            val desc = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
                .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
                .setFullMethodName(reflectionMethod)
                .setRequestMarshaller(rawMarshaller)
                .setResponseMarshaller(rawMarshaller)
                .build()

            val latch = CountDownLatch(1)
            val discovered = mutableListOf<String>()
            val reqObs = ClientCalls.asyncBidiStreamingCall(
                channel.newCall(desc, io.grpc.CallOptions.DEFAULT),
                object : StreamObserver<ByteArray> {
                    override fun onNext(value: ByteArray) {
                        discovered.addAll(parseListServicesResponse(value))
                        latch.countDown()
                    }
                    override fun onError(t: Throwable) { latch.countDown() }
                    override fun onCompleted() { latch.countDown() }
                },
            )
            val reqOut = ByteArrayOutputStream()
            val cos = CodedOutputStream.newInstance(reqOut)
            cos.writeString(7, "") // list_services = ""
            cos.flush()
            reqObs.onNext(reqOut.toByteArray())
            reqObs.onCompleted()
            assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for gRPC reflection response")
            return discovered
        } finally {
            channel.shutdownNow()
        }
    }

    private fun parseListServicesResponse(respBytes: ByteArray): List<String> {
        val services = mutableListOf<String>()
        val input = CodedInputStream.newInstance(respBytes)
        while (!input.isAtEnd) {
            val tag = input.readTag()
            if (tag == 0) break
            if (WireFormat.getTagFieldNumber(tag) == 6) {
                val listBytes = input.readByteArray()
                val listIn = CodedInputStream.newInstance(listBytes)
                while (!listIn.isAtEnd) {
                    val lTag = listIn.readTag()
                    if (lTag == 0) break
                    if (WireFormat.getTagFieldNumber(lTag) == 1) {
                        val svcBytes = listIn.readByteArray()
                        val svcIn = CodedInputStream.newInstance(svcBytes)
                        while (!svcIn.isAtEnd) {
                            val sTag = svcIn.readTag()
                            if (sTag == 0) break
                            if (WireFormat.getTagFieldNumber(sTag) == 1) {
                                services.add(svcIn.readString())
                            } else svcIn.skipField(sTag)
                        }
                    } else listIn.skipField(lTag)
                }
            } else input.skipField(tag)
        }
        return services
    }
}
