package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.GrpcMockConfig
import io.github.makeforge.clapi.core.model.mockserver.InlineProtoFile
import io.github.makeforge.clapi.core.network.grpc.ProtoParseException
import io.github.makeforge.clapi.mock.server.grpc.GrpcProtoSchemaLoader
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GrpcProtoSchemaLoaderTest {

    @Test
    fun loadsCrossImportingInlineProtosAndRelativeDiskProtoFiles() = runTest {
        val tempDir = File.createTempFile("clapi_grpc_loader_", "").apply { delete(); mkdirs() }
        try {
            val protoSubDir = File(tempDir, "protos").apply { mkdirs() }
            File(protoSubDir, "common.proto").writeText(
                """
                syntax = "proto3";
                package common;
                message Meta {
                  string request_id = 1;
                }
                """.trimIndent()
            )
            File(protoSubDir, "orders.proto").writeText(
                """
                syntax = "proto3";
                package orders;
                import "common.proto";
                service OrderService {
                  rpc GetOrder (GetOrderReq) returns (OrderResp);
                }
                message GetOrderReq {
                  string order_id = 1;
                }
                message OrderResp {
                  string order_id = 1;
                  common.Meta meta = 2;
                }
                """.trimIndent()
            )

            val schema = GrpcProtoSchemaLoader.load(
                config = GrpcMockConfig(
                    protoFiles = listOf("protos/orders.proto"),
                    inlineProtos = listOf(
                        InlineProtoFile(
                            name = "health.proto",
                            content = """
                                syntax = "proto3";
                                package health;
                                service HealthService {
                                  rpc Check (CheckReq) returns (CheckResp);
                                }
                                message CheckReq {}
                                message CheckResp { string status = 1; }
                            """.trimIndent()
                        )
                    ),
                ),
                baseDir = tempDir.absolutePath,
            )

            assertTrue("orders.OrderService/GetOrder" in schema.methodsByFullName)
            assertTrue("health.HealthService/Check" in schema.methodsByFullName)
            assertEquals("orders.proto", schema.symbolToFileName["orders.OrderService"])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun throwsClearProtoParseExceptionOnSyntaxErrorOrMissingFile() = runTest {
        assertFailsWith<ProtoParseException> {
            GrpcProtoSchemaLoader.load(
                GrpcMockConfig(protoFiles = listOf("nonexistent/missing.proto"))
            )
        }
        assertFailsWith<ProtoParseException> {
            GrpcProtoSchemaLoader.load(
                GrpcMockConfig(
                    inlineProtos = listOf(InlineProtoFile("bad.proto", "syntax = \"proto3\"; broken {{{"))
                )
            )
        }
    }
}
