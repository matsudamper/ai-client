package net.matsudamper.gptclient.navigation

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ProjectId
import net.matsudamper.gptclient.room.entity.VoiceInputId

@Immutable
sealed interface Navigator {
    @Serializable
    data object StartChat : Navigator

    @Serializable
    data class Chat(val openContext: ChatOpenContext) : Navigator {
        @Serializable
        sealed interface ChatOpenContext {
            @Serializable
            data class NewMessage(
                val initialMessage: String,
                val uriList: List<String>,
                val chatType: ChatType,
                val model: ChatGptModel,
            ) : ChatOpenContext

            @Serializable
            data class OpenChat(val chatRoomId: ChatRoomId) : ChatOpenContext
        }

        @Serializable
        sealed interface ChatType {
            @Serializable
            data object Normal : ChatType

            @Serializable
            data class BuiltinProject(val builtinProjectId: BuiltinProjectId) : ChatType

            @Serializable
            data class Project(val projectId: ProjectId) : ChatType
        }
    }

    @Serializable
    data class Project(val title: String, val type: ProjectType) : Navigator {
        @Serializable
        sealed interface ProjectType {
            @Serializable
            data class Builtin(val builtinProjectId: BuiltinProjectId) : ProjectType

            @Serializable
            data class Project(val projectId: ProjectId) : ProjectType
        }
    }

    @Serializable
    data class Share(
        /** 同じ内容を続けて共有されても、別の画面として開くための識別子 */
        val requestId: Long,
        val text: String?,
        val imageUris: List<String>,
        /** 共有先のショートカットから開いたときに、最初に選ぶ入力先。null の場合は通常のチャット */
        val destinationKey: String?,
    ) : Navigator

    @Serializable
    data object Settings : Navigator

    @Serializable
    data class VoiceInput(
        /** 画面の再生成や他の画面から戻ったときに、開く処理を繰り返さないための識別子 */
        val requestId: Long,
        /** null の場合は新しい音声入力を始める */
        val voiceInputId: VoiceInputId?,
    ) : Navigator {
        companion object {
            fun create(voiceInputId: VoiceInputId?): VoiceInput = VoiceInput(
                requestId = System.nanoTime(),
                voiceInputId = voiceInputId,
            )
        }
    }
}
