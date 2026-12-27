package net.matsudamper.gptclient

interface MicrophonePermissionRequest {
    /** @return マイクを使用できるか */
    suspend fun request(): Boolean
}
