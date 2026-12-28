package net.matsudamper.gptclient

class JvmMicrophonePermissionRequest : MicrophonePermissionRequest {
    override suspend fun request(): Boolean = true
}
