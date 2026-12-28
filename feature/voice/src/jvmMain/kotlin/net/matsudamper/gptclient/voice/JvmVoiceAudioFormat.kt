package net.matsudamper.gptclient.voice

import javax.sound.sampled.AudioFormat

internal val JvmVoiceAudioFormat = AudioFormat(
    VoiceAudioFormat.SAMPLE_RATE.toFloat(),
    VoiceAudioFormat.BITS_PER_SAMPLE,
    VoiceAudioFormat.CHANNEL_COUNT,
    true,
    false,
)
