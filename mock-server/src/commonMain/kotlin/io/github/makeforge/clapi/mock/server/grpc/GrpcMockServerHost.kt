package io.github.makeforge.clapi.mock.server.grpc

import com.google.protobuf.Descriptors
import com.google.protobuf.DynamicMessage
import com.google.protobuf.InvalidProtocolBufferException
import com.google.protobuf.util.JsonFormat
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.github.makeforge.clapi.mock.server.MockIncomingRequest
import io.github.makeforge.clapi.mock.server.MockResponseRenderer
import io.github.makeforge.clapi.mock.server.MockServerHost
import io.github.makeforge.clapi.mock.server.MockTemplateRenderer
import io.github.makeforge.clapi.mock.server.MockTrafficBuffer
import io.grpc.Context
import io.grpc.Contexts
import io.grpc.ForwardingServerCall
import io.grpc.HandlerRegistry
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.ServerMethodDefinition
import io.grpc.Status
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import io.grpc.protobuf.ProtoUtils
import io.grpc.stub.ServerCalls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Embedded plaintext HTTP/2 (`h2c`) gRPC mock server backed by `grpc-netty-shaded` and a dynamic
 * [HandlerRegistry] reading from [AtomicReference<CompiledGrpcMockTable>] for zero-restart live hot-reload.
 */
class GrpcMockServerHost(
    override val mockId: String,
    override val host: String = "127.0.0.1",
    override val requestedPort: Int = 0,
    initialTable: CompiledGrpcMockTable,
    val trafficBuffer: MockTrafficBuffer = MockTrafficBuffer(),
    private val responseRendererProvider: () -> MockResponseRenderer = { MockTemplateRenderer() },
) : MockServerHost {

    override val protocol: MockProtocol = MockProtocol.GRPC
    private val activeTable = AtomicReference(initialTable)
    private var server: Server? = null
    private var callScope: CoroutineScope? = null
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    @Volatile
    override var actualPort: Int = requestedPort
        private set

    override val isRunning: Boolean
        get() = server != null && !server!!.isShutdown

    val currentTable: CompiledGrpcMockTable
        get() = activeTable.get()

    override val endpointUrl: String
        get() = "$host:$actualPort"

    fun updateTable(newTable: CompiledGrpcMockTable) {
        activeTable.set(newTable)
    }

    private class PendingResponseHeadersHolder {
        @Volatile
        var headers: List<MockHeader> = emptyList()
    }

    companion object {
        private val INCOMING_METADATA_KEY: Context.Key<Metadata> = Context.key("clapi-grpc-incoming-metadata")
        private val RESPONSE_HEADERS_KEY: Context.Key<PendingResponseHeadersHolder> =
            Context.key("clapi-grpc-pending-response-headers")

        private val rawBytesMarshaller = object : MethodDescriptor.Marshaller<ByteArray> {
            override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
            override fun parse(stream: InputStream): ByteArray = stream.readBytes()
        }
    }

    private val metadataInterceptor = object : ServerInterceptor {
        override fun <ReqT : Any?, RespT : Any?> interceptCall(
            call: ServerCall<ReqT, RespT>,
            headers: Metadata,
            next: ServerCallHandler<ReqT, RespT>,
        ): ServerCall.Listener<ReqT> {
            val holder = PendingResponseHeadersHolder()
            val ctx = Context.current()
                .withValue(INCOMING_METADATA_KEY, headers)
                .withValue(RESPONSE_HEADERS_KEY, holder)
            val wrappedCall = object : ForwardingServerCall.SimpleForwardingServerCall<ReqT, RespT>(call) {
                override fun sendHeaders(responseHeaders: Metadata) {
                    for (h in holder.headers) {
                        val keyName = h.name.trim().lowercase()
                        if (keyName.isNotEmpty() && !keyName.endsWith("-bin")) {
                            runCatching {
                                responseHeaders.put(Metadata.Key.of(keyName, Metadata.ASCII_STRING_MARSHALLER), h.value)
                            }
                        }
                    }
                    super.sendHeaders(responseHeaders)
                }
            }
            return Contexts.interceptCall(ctx, wrappedCall, headers, next)
        }
    }

    private val dynamicRegistry = object : HandlerRegistry() {
        override fun lookupMethod(methodName: String, authority: String?): ServerMethodDefinition<*, *> {
            val normalized = methodName.removePrefix("/")
            val table = activeTable.get()

            if (GrpcDynamicReflectionHandler.isReflectionMethod(normalized)) {
                return GrpcDynamicReflectionHandler.createMethodDefinition(normalized, activeTable)
            }

            val protoMethod = table.schema.methodsByFullName[normalized]
                ?: return createUnimplementedFallbackDefinition(normalized)

            return createUnaryMethodDefinition(protoMethod)
        }
    }

    @Synchronized
    override fun start() {
        if (server != null && !server!!.isShutdown) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val srv = NettyServerBuilder.forAddress(InetSocketAddress(host, requestedPort))
            .fallbackHandlerRegistry(dynamicRegistry)
            .intercept(metadataInterceptor)
            .build()
        try {
            srv.start()
            actualPort = srv.port
            server = srv
            callScope = scope
        } catch (t: Throwable) {
            scope.cancel()
            runCatching { srv.shutdownNow() }
            server = null
            callScope = null
            throw t
        }
    }

    @Synchronized
    override fun stop(gracePeriodMillis: Long, timeoutMillis: Long) {
        val current = server ?: return
        server = null
        callScope?.cancel()
        callScope = null
        runCatching {
            current.shutdown()
            if (!current.awaitTermination(timeoutMillis.coerceAtLeast(100L), TimeUnit.MILLISECONDS)) {
                current.shutdownNow()
            }
        }
    }

    private fun createUnaryMethodDefinition(
        protoMethod: Descriptors.MethodDescriptor,
    ): ServerMethodDefinition<DynamicMessage, DynamicMessage> {
        val fullMethodName = "${protoMethod.service.fullName}/${protoMethod.name}"
        val grpcMethodDescriptor = MethodDescriptor.newBuilder<DynamicMessage, DynamicMessage>()
            .setType(MethodDescriptor.MethodType.UNARY)
            .setFullMethodName(fullMethodName)
            .setRequestMarshaller(ProtoUtils.marshaller(DynamicMessage.getDefaultInstance(protoMethod.inputType)))
            .setResponseMarshaller(ProtoUtils.marshaller(DynamicMessage.getDefaultInstance(protoMethod.outputType)))
            .build()

        val handler = ServerCalls.asyncUnaryCall<DynamicMessage, DynamicMessage> { request, responseObserver ->
            val startNanos = System.nanoTime()
            val incomingMeta = INCOMING_METADATA_KEY.get() ?: Metadata()
            val headersHolder = RESPONSE_HEADERS_KEY.get()
            val scope = callScope ?: CoroutineScope(Dispatchers.IO)

            scope.launch {
                handleUnaryRpc(
                    protoMethod = protoMethod,
                    fullMethodName = fullMethodName,
                    requestMessage = request,
                    incomingMeta = incomingMeta,
                    headersHolder = headersHolder,
                    responseObserver = responseObserver,
                    startNanos = startNanos,
                )
            }
        }
        return ServerMethodDefinition.create(grpcMethodDescriptor, handler)
    }

    private suspend fun handleUnaryRpc(
        protoMethod: Descriptors.MethodDescriptor,
        fullMethodName: String,
        requestMessage: DynamicMessage,
        incomingMeta: Metadata,
        headersHolder: PendingResponseHeadersHolder?,
        responseObserver: io.grpc.stub.StreamObserver<DynamicMessage>,
        startNanos: Long,
    ) {
        val table = activeTable.get()
        val (metaList, metaMap) = extractAsciiMetadata(incomingMeta)
        val decodedReqJson = runCatching {
            JsonFormat.printer()
                .usingTypeRegistry(table.schema.typeRegistry)
                .preservingProtoFieldNames()
                .omittingInsignificantWhitespace()
                .print(requestMessage)
        }.getOrDefault("{}")
        val parsedReqElement: JsonElement? = runCatching { lenientJson.parseToJsonElement(decodedReqJson) }.getOrNull()

        val matched = GrpcMockRouter.match(
            table = table,
            fullMethodName = fullMethodName,
            decodedRequestBody = parsedReqElement,
            incomingMetadata = metaMap,
        )

        if (matched == null) {
            val msg = "No mock configured for gRPC method '$fullMethodName'"
            responseObserver.onError(Status.UNIMPLEMENTED.withDescription(msg).asRuntimeException())
            recordTraffic(
                fullMethodName = fullMethodName,
                reqMeta = metaList,
                reqBody = decodedReqJson,
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                statusCode = Status.Code.UNIMPLEMENTED,
                resHeaders = emptyList(),
                resTrailers = emptyList(),
                resBody = msg,
                startNanos = startNanos,
                warnings = emptyList(),
            )
            return
        }

        val delayMs = matched.method.delayMs.coerceIn(0L, 300_000L)
        if (delayMs > 0L) delay(delayMs)

        val incoming = MockIncomingRequest(
            method = protoMethod.name,
            path = "/$fullMethodName",
            fullUrl = "grpc://$endpointUrl/$fullMethodName",
            headers = metaMap,
            rawHeaders = metaList,
            body = decodedReqJson,
            grpcService = protoMethod.service.fullName,
            grpcMethod = protoMethod.name,
            grpcMetadata = metaMap,
        )

        val renderer = responseRendererProvider() as? MockTemplateRenderer ?: MockTemplateRenderer()
        val warnings = mutableListOf<String>()
        val routeLabel = matched.method.name ?: fullMethodName
        val respCfg = matched.method.response

        val renderedHeaders = respCfg.headers.filter { !it.disabled }.map { h ->
            MockHeader(
                name = h.name,
                value = renderer.renderTemplate(table.document, h.value, routeLabel, incoming, warnings),
            )
        }
        val renderedTrailers = respCfg.trailers.filter { !it.disabled }.map { t ->
            MockHeader(
                name = t.name,
                value = renderer.renderTemplate(table.document, t.value, routeLabel, incoming, warnings),
            )
        }
        val renderedStatusMsg = respCfg.statusMessage?.let { msg ->
            renderer.renderTemplate(table.document, msg, routeLabel, incoming, warnings)
        }

        headersHolder?.headers = renderedHeaders

        val statusCode = runCatching { Status.Code.valueOf(respCfg.status.trim().uppercase()) }
            .getOrDefault(Status.Code.OK)

        if (statusCode != Status.Code.OK) {
            val trailersMetadata = buildAsciiMetadata(renderedTrailers)
            val status = Status.fromCode(statusCode).let { st ->
                if (!renderedStatusMsg.isNullOrBlank()) st.withDescription(renderedStatusMsg) else st
            }
            responseObserver.onError(status.asRuntimeException(trailersMetadata))
            recordTraffic(
                fullMethodName = fullMethodName,
                reqMeta = metaList,
                reqBody = decodedReqJson,
                isMatched = true,
                matchedId = matched.method.id,
                matchedPattern = fullMethodName,
                statusCode = statusCode,
                resHeaders = renderedHeaders,
                resTrailers = renderedTrailers,
                resBody = renderedStatusMsg ?: statusCode.name,
                startNanos = startNanos,
                warnings = warnings.distinct(),
            )
            return
        }

        // OK response -> render JSON body & encode into protobuf DynamicMessage
        val renderedBodyJson = renderer.renderTemplate(
            document = table.document,
            template = respCfg.body.ifBlank { "{}" },
            routeName = routeLabel,
            incoming = incoming,
            warnings = warnings,
        )

        val outputBuilder = DynamicMessage.newBuilder(protoMethod.outputType)
        try {
            JsonFormat.parser()
                .usingTypeRegistry(table.schema.typeRegistry)
                .merge(renderedBodyJson.ifBlank { "{}" }, outputBuilder)
        } catch (e: InvalidProtocolBufferException) {
            val errMsg = "Mock response JSON does not match protobuf type '${protoMethod.outputType.fullName}': ${e.message}"
            warnings.add(errMsg)
            responseObserver.onError(Status.INTERNAL.withDescription(errMsg).asRuntimeException())
            recordTraffic(
                fullMethodName = fullMethodName,
                reqMeta = metaList,
                reqBody = decodedReqJson,
                isMatched = true,
                matchedId = matched.method.id,
                matchedPattern = fullMethodName,
                statusCode = Status.Code.INTERNAL,
                resHeaders = renderedHeaders,
                resTrailers = renderedTrailers,
                resBody = errMsg,
                startNanos = startNanos,
                warnings = warnings.distinct(),
            )
            return
        }

        val responseMessage = outputBuilder.build()
        responseObserver.onNext(responseMessage)
        responseObserver.onCompleted()

        recordTraffic(
            fullMethodName = fullMethodName,
            reqMeta = metaList,
            reqBody = decodedReqJson,
            isMatched = true,
            matchedId = matched.method.id,
            matchedPattern = fullMethodName,
            statusCode = Status.Code.OK,
            resHeaders = renderedHeaders,
            resTrailers = renderedTrailers,
            resBody = renderedBodyJson,
            startNanos = startNanos,
            warnings = warnings.distinct(),
        )
    }

    private fun createUnimplementedFallbackDefinition(
        fullMethodName: String,
    ): ServerMethodDefinition<ByteArray, ByteArray> {
        val descriptor = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(MethodDescriptor.MethodType.UNARY)
            .setFullMethodName(fullMethodName)
            .setRequestMarshaller(rawBytesMarshaller)
            .setResponseMarshaller(rawBytesMarshaller)
            .build()

        val handler = ServerCalls.asyncUnaryCall<ByteArray, ByteArray> { _, responseObserver ->
            val startNanos = System.nanoTime()
            val incomingMeta = INCOMING_METADATA_KEY.get() ?: Metadata()
            val (metaList, _) = extractAsciiMetadata(incomingMeta)
            val msg = "Unimplemented gRPC method '$fullMethodName' (not defined in loaded .proto schemas)"
            responseObserver.onError(Status.UNIMPLEMENTED.withDescription(msg).asRuntimeException())
            recordTraffic(
                fullMethodName = fullMethodName,
                reqMeta = metaList,
                reqBody = "",
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                statusCode = Status.Code.UNIMPLEMENTED,
                resHeaders = emptyList(),
                resTrailers = emptyList(),
                resBody = msg,
                startNanos = startNanos,
                warnings = emptyList(),
            )
        }
        return ServerMethodDefinition.create(descriptor, handler)
    }

    private fun extractAsciiMetadata(metadata: Metadata): Pair<List<MockHeader>, Map<String, String>> {
        val list = mutableListOf<MockHeader>()
        val map = linkedMapOf<String, String>()
        for (key in metadata.keys()) {
            if (key.endsWith("-bin")) continue
            runCatching {
                val values = metadata.getAll(Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER))
                val joined = values?.joinToString(", ").orEmpty()
                list.add(MockHeader(name = key, value = joined))
                map[key] = joined
            }
        }
        return list to map
    }

    private fun buildAsciiMetadata(entries: List<MockHeader>): Metadata {
        val meta = Metadata()
        for (item in entries) {
            val keyName = item.name.trim().lowercase()
            if (keyName.isNotEmpty() && !keyName.endsWith("-bin")) {
                runCatching {
                    meta.put(Metadata.Key.of(keyName, Metadata.ASCII_STRING_MARSHALLER), item.value)
                }
            }
        }
        return meta
    }

    private fun recordTraffic(
        fullMethodName: String,
        reqMeta: List<MockHeader>,
        reqBody: String,
        isMatched: Boolean,
        matchedId: String?,
        matchedPattern: String?,
        statusCode: Status.Code,
        resHeaders: List<MockHeader>,
        resTrailers: List<MockHeader>,
        resBody: String,
        startNanos: Long,
        warnings: List<String>,
    ) {
        val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos).coerceAtLeast(0L)
        trafficBuffer.record(
            MockTrafficEntry(
                id = UUID.randomUUID().toString(),
                mockId = mockId,
                timestampEpochMs = System.currentTimeMillis(),
                protocol = MockProtocol.GRPC,
                clientAddress = "127.0.0.1",
                method = "gRPC",
                path = "/$fullMethodName",
                operationLabel = fullMethodName,
                requestHeaders = reqMeta,
                requestBodyPreview = reqBody,
                isMatched = isMatched,
                matchedRouteId = matchedId,
                matchedRoutePattern = matchedPattern,
                responseStatus = statusCode.value(),
                responseStatusLabel = statusCode.name,
                responseHeaders = resHeaders,
                responseTrailers = resTrailers,
                responseBodyPreview = resBody,
                durationMs = durationMs,
                warnings = warnings,
            )
        )
    }
}
