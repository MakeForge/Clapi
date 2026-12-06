package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.network.grpc.ProtoMethodInfo
import io.github.makeforge.clapi.editor.core.Json5EditorSupport
import io.github.makeforge.clapi.editor.core.LanguageMode
import io.github.makeforge.clapi.editor.ui.EditorViewModel
import io.github.makeforge.clapi.editor.ui.SyntaxHighlighterRegistry
import io.github.makeforge.clapi.ui.shared.state.GrpcEditorTab
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue

/**
 * Exclusive per-tab state for gRPC requests (`RequestKind.GRPC`).
 * Does NOT allocate HTTP headers/formRows or other protocol collections.
 */
class GrpcTabPayload(
    url: String = "",
) : TabPayload, HasUrl, HasAuth, HasScripts, HasResponse {

    override val snapshotTag: String = "GRPC"
    override val requestKind: RequestKind = RequestKind.GRPC

    override var url by mutableStateOf(url)
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var protoFilePath by mutableStateOf<String?>(null)
    var protoFolderPath by mutableStateOf<String?>(null)
    var protoSyncToGit by mutableStateOf(false)
    var grpcMethod by mutableStateOf<String?>(null)
    var grpcMethodType by mutableStateOf("unary")
    var messageBody by mutableStateOf("")
    val metadata = mutableStateListOf<MutableKeyValue>()
    var selectedTab by mutableStateOf(GrpcEditorTab.MESSAGE)

    // Runtime proto loading state (not persisted / not dirty-tracked)
    var availableMethods by mutableStateOf<List<ProtoMethodInfo>>(emptyList())
    var protoLoadError by mutableStateOf<String?>(null)
    var isProtoLoading by mutableStateOf(false)

    override val auth = AuthState()
    override val scripts = ScriptsState()
    override val responseState = HttpResponseState()

    private var messageViewModel: EditorViewModel? = null
    private var json5EnabledForCachedVm: Boolean? = null

    fun getOrCreateMessageViewModel(
        initialText: String,
        allowJson5: Boolean = true,
    ): EditorViewModel {
        if (!SyntaxHighlighterRegistry.hasHighlighter(LanguageMode.PLAIN_TEXT)) {
            SyntaxHighlighterRegistry.registerBuiltinHighlighters()
        }
        val cached = messageViewModel
        if (cached != null && json5EnabledForCachedVm != null && json5EnabledForCachedVm != allowJson5) {
            cached.dispose()
            messageViewModel = null
        }
        json5EnabledForCachedVm = allowJson5
        return messageViewModel ?: EditorViewModel(
            initialText = initialText,
            languageMode = LanguageMode.JSON,
            languageProvider = if (allowJson5) Json5EditorSupport else null,
        ).also { messageViewModel = it }
    }

    override fun estimatedPayloadBytes(): Int = messageBody.length + scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        url,
        protoFilePath.orEmpty(),
        protoFolderPath.orEmpty(),
        protoSyncToGit.toString(),
        grpcMethod.orEmpty(),
        grpcMethodType,
        fingerprintText(messageBody, lightweight),
        snapshotKeyValues(metadata),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
    ).joinToString("#")

    override fun dispose() {
        messageViewModel?.dispose()
        messageViewModel = null
    }
}
