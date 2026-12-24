package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.Pcm16

/** 16 位单声道 PCM 和Standard WAV(44 字节头 + Small端Data)互转:Up传给Providers的转TextAPI type,or读回自带的录音。 */
object Wav {
    const val RATE = 16_000

    fun encode(pcm16: ShortArray, rate: Int = RATE): ByteArray = Pcm16.wav(Pcm16.toBytes(pcm16), rate)

    /**
     * 取出 16 位单声道 WAV 里的 PCM 采样(Small端)。按块找 `data`,前面有别的块(LIST 等)也能读;
     * 找不到 `data` 块时按Standard 44 字节头之后的Data处理。不做重采样", "不混音,Format要和 [encode] 一致。见 [Pcm16.rawSamples]。
     */
    fun decode(wav: ByteArray): ShortArray = Pcm16.rawSamples(wav)

    /** 一段全零的Mute WAV,用来试探某个Model能不能转Text(不需要真录音)。 */
    fun silence(ms: Int, rate: Int = RATE): ByteArray = encode(ShortArray(rate * ms / 1000), rate)
}
