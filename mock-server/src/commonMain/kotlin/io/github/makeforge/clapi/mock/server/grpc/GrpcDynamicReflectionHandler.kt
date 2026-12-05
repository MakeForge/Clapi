package io.github.makeforge.clapi.mock.server.grpc

import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.WireFormat
import io.grpc.MethodDescriptor
import io.grpc.ServerMethodDefinition
import io.grpc.Status
import io.grpc.stub.ServerCalls
import io.grpc.stub.StreamObserver
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Live hot-reloadable gRPC Server Reflection handler supporting both
 * `grpc.reflection.v1.ServerReflection/ServerReflectionInfo` and
 * `grpc.reflection.v1alpha.ServerReflection/ServerReflectionInfo`.
 *
 * Reads directly from [AtomicReference<CompiledGrpcMockTable>] on every incoming reflection
 * request so newly hot-reloaded `.proto` schemas are reflected immediately without restart.
 */
object GrpcDynamicReflectionHandler {

    const val V1_METHOD = "grpc.reflection.v1.ServerReflection/ServerReflectionInfo"
    const val V1ALPHA_METHOD = "grpc.reflection.v1alpha.ServerReflection/ServerReflectionInfo"

    fun isReflectionMethod(fullMethodName: String): Boolean {
        val normalized = fullMethodName.removePrefix("/")
        return normalized == V1_METHOD || normalized == V1ALPHA_METHOD
    }

    private val rawBytesMarshaller = object : MethodDescriptor.Marshaller<ByteArray> {
        override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
        override fun parse(stream: InputStream): ByteArray = stream.readBytes()
    }

    fun createMethodDefinition(
        fullMethodName: String,
        activeTable: AtomicReference<CompiledGrpcMockTable>,
    ): ServerMethodDefinition<ByteArray, ByteArray> {
        val normalized = fullMethodName.removePrefix("/")
        val descriptor = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
            .setFullMethodName(normalized)
            .setRequestMarshaller(rawBytesMarshaller)
            .setResponseMarshaller(rawBytesMarshaller)
            .build()

        val handler = ServerCalls.asyncBidiStreamingCall<ByteArray, ByteArray> { responseObserver ->
            object : StreamObserver<ByteArray> {
                override fun onNext(requestBytes: ByteArray) {
                    val table = activeTable.get()
                    if (!table.reflectionEnabled) {
                        responseObserver.onError(
                            Status.UNIMPLEMENTED.withDescription("gRPC Server Reflection is disabled on this mock server").asRuntimeException()
                        )
                        return
                    }
                    val respBytes = handleReflectionRequest(requestBytes, table)
                    responseObserver.onNext(respBytes)
                }

                override fun onError(t: Throwable) {
                    // Client cancelled or disconnected
                }

                override fun onCompleted() {
                    responseObserver.onCompleted()
                }
            }
        }
        return ServerMethodDefinition.create(descriptor, handler)
    }

    internal fun handleReflectionRequest(
        requestBytes: ByteArray,
        table: CompiledGrpcMockTable,
    ): ByteArray {
        val input = CodedInputStream.newInstance(requestBytes)
        var host = ""
        var fileByFilename: String? = null
        var fileContainingSymbol: String? = null
        var listServices = false

        while (!input.isAtEnd) {
            val tag = input.readTag()
            if (tag == 0) break
            when (WireFormat.getTagFieldNumber(tag)) {
                1 -> host = input.readString()
                3 -> fileByFilename = input.readString()
                4 -> fileContainingSymbol = input.readString()
                7 -> {
                    input.readString()
                    listServices = true
                }
                else -> input.skipField(tag)
            }
        }

        val out = ByteArrayOutputStream()
        val cos = CodedOutputStream.newInstance(out)

        if (host.isNotEmpty()) {
            cos.writeString(1, host)
        }
        if (requestBytes.isNotEmpty()) {
            cos.writeByteArray(2, requestBytes)
        }

        val schema = table.schema
        when {
            listServices -> {
                val listBytes = encodeListServicesResponse(
                    schema.services.map { it.fullName } + listOf(
                        "grpc.reflection.v1.ServerReflection",
                        "grpc.reflection.v1alpha.ServerReflection",
                    )
                )
                cos.writeByteArray(6, listBytes)
            }
            fileByFilename != null -> {
                val fdBytes = collectFileAndDeps(fileByFilename, schema)
                if (fdBytes.isNotEmpty()) {
                    cos.writeByteArray(4, encodeFileDescriptorResponse(fdBytes))
                } else {
                    cos.writeByteArray(7, encodeErrorResponse(Status.Code.NOT_FOUND.value(), "File not found: $fileByFilename"))
                }
            }
            fileContainingSymbol != null -> {
                val normalizedSym = fileContainingSymbol.removePrefix(".")
                val fileName = schema.symbolToFileName[normalizedSym]
                val fdBytes = fileName?.let { collectFileAndDeps(it, schema) }.orEmpty()
                if (fdBytes.isNotEmpty()) {
                    cos.writeByteArray(4, encodeFileDescriptorResponse(fdBytes))
                } else {
                    cos.writeByteArray(7, encodeErrorResponse(Status.Code.NOT_FOUND.value(), "Symbol not found: $fileContainingSymbol"))
                }
            }
            else -> {
                cos.writeByteArray(7, encodeErrorResponse(Status.Code.UNIMPLEMENTED.value(), "Unsupported reflection request"))
            }
        }

        cos.flush()
        return out.toByteArray()
    }

    private fun collectFileAndDeps(rootFileName: String, schema: CompiledGrpcSchema): List<ByteArray> {
        val rootFd = schema.fileDescriptors.firstOrNull { it.name == rootFileName } ?: return emptyList()
        val visited = LinkedHashSet<String>()
        val result = mutableListOf<ByteArray>()

        fun visit(fd: com.google.protobuf.Descriptors.FileDescriptor) {
            if (!visited.add(fd.name)) return
            result.add(schema.fileDescriptorProtosByName[fd.name] ?: fd.toProto().toByteArray())
            fd.dependencies.forEach { dep -> visit(dep) }
        }
        visit(rootFd)
        return result
    }

    private fun encodeListServicesResponse(serviceNames: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        val cos = CodedOutputStream.newInstance(out)
        for (name in serviceNames.distinct()) {
            val svcOut = ByteArrayOutputStream()
            val svcCos = CodedOutputStream.newInstance(svcOut)
            svcCos.writeString(1, name)
            svcCos.flush()
            cos.writeByteArray(1, svcOut.toByteArray())
        }
        cos.flush()
        return out.toByteArray()
    }

    private fun encodeFileDescriptorResponse(protos: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val cos = CodedOutputStream.newInstance(out)
        for (protoBytes in protos) {
            cos.writeByteArray(1, protoBytes)
        }
        cos.flush()
        return out.toByteArray()
    }

    private fun encodeErrorResponse(code: Int, message: String): ByteArray {
        val out = ByteArrayOutputStream()
        val cos = CodedOutputStream.newInstance(out)
        cos.writeInt32(1, code)
        cos.writeString(2, message)
        cos.flush()
        return out.toByteArray()
    }
}
