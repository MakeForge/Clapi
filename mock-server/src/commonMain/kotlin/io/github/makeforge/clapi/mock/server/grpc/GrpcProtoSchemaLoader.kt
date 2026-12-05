package io.github.makeforge.clapi.mock.server.grpc

import com.google.protobuf.DescriptorProtos
import com.google.protobuf.Descriptors
import com.google.protobuf.util.JsonFormat
import io.github.makeforge.clapi.core.model.mockserver.GrpcMockConfig
import io.github.makeforge.clapi.core.network.grpc.ProtoParseException
import io.github.makeforge.clapi.core.network.grpc.ProtocJarParser

data class CompiledGrpcSchema(
    val fileDescriptors: List<Descriptors.FileDescriptor>,
    val services: List<Descriptors.ServiceDescriptor>,
    val methodsByFullName: Map<String, Descriptors.MethodDescriptor>,
    val typeRegistry: JsonFormat.TypeRegistry,
    val fileDescriptorProtosByName: Map<String, ByteArray>,
    val symbolToFileName: Map<String, String>,
)

/**
 * Compiles disk/Git-relative `.proto` files and/or inline YAML `.proto` definitions
 * into Protobuf [Descriptors.FileDescriptor]s, a [JsonFormat.TypeRegistry], and
 * Server Reflection descriptor maps.
 */
object GrpcProtoSchemaLoader {

    suspend fun load(
        config: GrpcMockConfig,
        baseDir: String? = null,
        parser: ProtocJarParser = ProtocJarParser(collectionBaseDir = baseDir),
    ): CompiledGrpcSchema {
        if (config.protoFiles.isEmpty() && config.inlineProtos.isEmpty()) {
            throw ProtoParseException("gRPC mock requires at least one entry in 'grpc.protoFiles' or 'grpc.inlineProtos'.")
        }

        val inlinePairs = config.inlineProtos.map { it.name to it.content }
        val schemaDef = parser.parseProtoSources(
            protoFiles = config.protoFiles,
            inlineProtos = inlinePairs,
            includePaths = config.importPaths,
            baseDir = baseDir,
        )
        val rawBytes = schemaDef.fileDescriptorBytes
            ?: throw ProtoParseException("Compiled proto schema produced empty descriptor set.")

        val fds = DescriptorProtos.FileDescriptorSet.parseFrom(rawBytes)
        val fileDescriptors = ProtocJarParser.buildFileDescriptors(fds)

        val methodsMap = linkedMapOf<String, Descriptors.MethodDescriptor>()
        val services = mutableListOf<Descriptors.ServiceDescriptor>()
        val typeRegistryBuilder = JsonFormat.TypeRegistry.newBuilder()
        val protoBytesByName = linkedMapOf<String, ByteArray>()
        val symbolToFile = linkedMapOf<String, String>()

        fun registerMessageTypes(msg: Descriptors.Descriptor, fileName: String) {
            typeRegistryBuilder.add(msg)
            symbolToFile[msg.fullName] = fileName
            msg.nestedTypes.forEach { registerMessageTypes(it, fileName) }
            msg.enumTypes.forEach { enumDesc -> symbolToFile[enumDesc.fullName] = fileName }
        }

        for (fd in fileDescriptors) {
            protoBytesByName[fd.name] = fd.toProto().toByteArray()
            fd.messageTypes.forEach { registerMessageTypes(it, fd.name) }
            fd.enumTypes.forEach { symbolToFile[it.fullName] = fd.name }
            if (fd.`package` != "google.protobuf") {
                for (svc in fd.services) {
                    services.add(svc)
                    symbolToFile[svc.fullName] = fd.name
                    for (method in svc.methods) {
                        val fullName = "${svc.fullName}/${method.name}"
                        methodsMap[fullName] = method
                        symbolToFile["${svc.fullName}.${method.name}"] = fd.name
                        symbolToFile[fullName] = fd.name
                    }
                }
            }
        }

        return CompiledGrpcSchema(
            fileDescriptors = fileDescriptors,
            services = services,
            methodsByFullName = methodsMap,
            typeRegistry = typeRegistryBuilder.build(),
            fileDescriptorProtosByName = protoBytesByName,
            symbolToFileName = symbolToFile,
        )
    }
}
