package com.wangzan101.vexia_zovex.core.model

interface ChatModel {
    val capabilities: Capabilities

    /** Model name,只用于Records。 */
    val name: String get() = " "

    /** Error时抛 [ModelError]。 */
    suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply
}

/** Supported逐段Text的Model；Not supported的实现Resume走 [ChatModel.complete]。 */
interface StreamingChatModel : ChatModel {
    /** [onText] 收到的是本次请求已Generate的可见Text全文；不Package含Model私有思考orTools参数。 */
    suspend fun completeStreaming(
        system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit,
    ): ModelReply
}
