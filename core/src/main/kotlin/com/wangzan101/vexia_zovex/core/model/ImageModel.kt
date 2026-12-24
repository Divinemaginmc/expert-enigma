package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

import java.util.Base64

/**
 * ImagesGenerateModel。和ConversationsModel分开：Image model的请求不是一段Conversations，也NoneTool calling", "Context", "思维链。
 * Back的图按 [GeneratedImage] 交给Up层；HTTP/Providers错误仍用 [ModelError]，
 * 只有Images自己的限制（Not supported这种比例", "Change图", "解不开的图）用 [ImageError]。
 */
interface ImageModel {
    /** Model name，只用于Records。 */
    val name: String

    /** 这个ModelSupported什么；Up层在发请求前按它RefuseNot supported的请求，避免先花钱再报错。 */
    val capabilities: ImageCapabilities

    /** Error时抛 [ModelError] or [ImageError]。 */
    suspend fun generate(request: ImageRequest): ImageResponse
}

/** 比例。Providers叫法不同，[wire] 是 Gemini 的写法，OpenAI 一类按它Use成尺寸。 */
enum class ImageAspect(val wire: String) {
    Square("1:1"),
    Portrait("2:3"),
    Landscape("3:2"),
    Tall("9:16"),
    Wide("16:9"),
}

/** 一张参考图。Image model要的是原图，不经过 [ModelImage] 的Reading the screen压缩。 */
class ImageReference(val bytes: ByteArray, val mime: String)

/** 一次Generate请求。[count] 是希望要几张；Providers实际给几张以结果为准。 */
data class ImageRequest(
    val prompt: String,
    val aspect: ImageAspect = ImageAspect.Square,
    val count: Int = 1,
    val references: List<ImageReference> = emptyList(),
)

/** ProvidersBack的一张图。[width]/[height] 读不出来时为 0，不猜。 */
class GeneratedImage(
    val bytes: ByteArray,
    val mime: String,
    val width: Int,
    val height: Int,
    val revisedPrompt: String? = null,
)

class ImageResponse(val images: List<GeneratedImage>, val usage: Usage? = null)

/**
 * 一个Image modelWhat it can do。Capabilities按实测写，不按Model name猜；Up层只发这里写明的请求。
 * [aspects] 是能Generate的比例；[maxReferences] 是Change图时最多几张参考图；[maxCount] 是一次最多要几张。
 */
data class ImageCapabilities(
    val supportsEdit: Boolean,
    val maxReferences: Int = 0,
    val maxCount: Int = 1,
    val aspects: Set<ImageAspect> = setOf(ImageAspect.Square),
)

/** Images自己的限制：不是Providers的 HTTP 错误，RetryorChange model可能有用。 */
sealed class ImageError(message: String) : Exception(message) {
    /** 这个Model/API typeNot supported这次请求（比例", "Change图", "张数", "参考图）。 */
    class Unsupported(message: String) : ImageError(message)

    /** Back的不是能Speech input的Images（不是 PNG/JPEG/WebP/GIF，orContent坏了）。 */
    class BadImage(message: String) : ImageError(message)

    /** 图太Large，不往Workspace写。 */
    class TooLarge(val bytes: Long) : ImageError("image is too large")
}

/** 从Files头认ImagesFormat和尺寸；认不出为 null。只认ImagesProviders会Back的几种。 */
internal class ImageBytes(val mime: String, val width: Int, val height: Int)

internal fun sniffImage(bytes: ByteArray): ImageBytes? = when {
    bytes.size >= 24 && u8(bytes, 0) == 0x89 && u8(bytes, 1) == 'P'.code && u8(bytes, 2) == 'N'.code && u8(bytes, 3) == 'G'.code ->
        ImageBytes("image/png", be32(bytes, 16), be32(bytes, 20))
    bytes.size >= 3 && u8(bytes, 0) == 0xFF && u8(bytes, 1) == 0xD8 && u8(bytes, 2) == 0xFF ->
        jpeg(bytes)
    bytes.size >= 12 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WEBP" ->
        webp(bytes)
    bytes.size >= 10 && ascii(bytes, 0, 3) == "GIF" ->
        ImageBytes("image/gif", le16(bytes, 6), le16(bytes, 8))
    else -> null
}

/** JPEG 的尺寸在 SOF0/SOF1/SOF2 段里；挨个段Skipped去找。 */
private fun jpeg(b: ByteArray): ImageBytes? {
    var i = 2
    while (i + 9 < b.size) {
        if (u8(b, i) != 0xFF) { i++; continue }
        val marker = u8(b, i + 1)
        if (marker == 0xD8 || marker == 0xD9) { i += 2; continue }
        if (marker in 0xD0..0xD7 || marker == 0x01) { i += 2; continue }
        if (i + 4 > b.size) return null
        val length = be16(b, i + 2)
        if (length < 2) return null
        if (marker in 0xC0..0xC2 || marker in 0xC5..0xC7 || marker in 0xC9..0xCB || marker in 0xCD..0xCF) {
            if (i + 9 > b.size) return null
            return ImageBytes("image/jpeg", be16(b, i + 7), be16(b, i + 5))
        }
        i += 2 + length
    }
    return ImageBytes("image/jpeg", 0, 0)
}

/** WebP：VP8X 有Extensions尺寸，VP8（有损）和 VP8L（None损）各按自己的头读。 */
private fun webp(b: ByteArray): ImageBytes? {
    var i = 12
    while (i + 8 <= b.size) {
        val fourcc = ascii(b, i, 4)
        val size = le32(b, i + 4).coerceAtLeast(0)
        val data = i + 8
        when (fourcc) {
            "VP8X" -> if (data + 10 <= b.size) {
                val w = 1 + (u8(b, data + 4) or (u8(b, data + 5) shl 8) or (u8(b, data + 6) shl 16))
                val h = 1 + (u8(b, data + 7) or (u8(b, data + 8) shl 8) or (u8(b, data + 9) shl 16))
                return ImageBytes("image/webp", w, h)
            }
            "VP8 " -> if (data + 10 <= b.size) {
                val w = le16(b, data + 6) and 0x3FFF
                val h = le16(b, data + 8) and 0x3FFF
                return ImageBytes("image/webp", w, h)
            }
            "VP8L" -> if (data + 5 <= b.size) {
                val bits = le32(b, data + 1)
                val w = 1 + (bits and 0x3FFF)
                val h = 1 + ((bits ushr 14) and 0x3FFF)
                return ImageBytes("image/webp", w, h)
            }
        }
        i = data + size + (size and 1)
    }
    return ImageBytes("image/webp", 0, 0)
}

private fun u8(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF
private fun be16(b: ByteArray, at: Int): Int = (u8(b, at) shl 8) or u8(b, at + 1)
private fun be32(b: ByteArray, at: Int): Int = (u8(b, at) shl 24) or (u8(b, at + 1) shl 16) or (u8(b, at + 2) shl 8) or u8(b, at + 3)
private fun le16(b: ByteArray, at: Int): Int = u8(b, at) or (u8(b, at + 1) shl 8)
private fun le32(b: ByteArray, at: Int): Int = u8(b, at) or (u8(b, at + 1) shl 8) or (u8(b, at + 2) shl 16) or (u8(b, at + 3) shl 24)
private fun ascii(b: ByteArray, at: Int, n: Int): String = String(b, at, n, Charsets.ISO_8859_1)

/** ProvidersBack的图按Content认Format；b64 和 URL 两条路共用。 */
internal fun decodeImage(bytes: ByteArray, revisedPrompt: String? = null): GeneratedImage {
    if (bytes.size > MAX_IMAGE_BYTES) throw ImageError.TooLarge(bytes.size.toLong())
    val info = sniffImage(bytes) ?: throw ImageError.BadImage("response is not a PNG, JPEG, WebP or GIF image")
    return GeneratedImage(bytes, info.mime, info.width, info.height, revisedPrompt)
}

internal fun decodeBase64Image(text: String, revisedPrompt: String? = null): GeneratedImage {
    val bytes = try { Base64.getDecoder().decode(text) } catch (e: IllegalArgumentException) {
        throw ImageError.BadImage("response is not valid base64")
    }
    return decodeImage(bytes, revisedPrompt)
}

/** 一张Generate图的最Large字节数；超过不写进Workspace。 */
internal const val MAX_IMAGE_BYTES = 20 * 1024 * 1024

/** 给 multipart 的Images挑一个Extensions名；不认识时按 png。 */
internal fun extensionOf(mime: String): String = when (mime.substringAfter('/', " ").lowercase()) {
    "jpeg", "jpg" -> "jpg"
    "webp" -> "webp"
    "gif" -> "gif"
    else -> "png"
}

/** 有的ProvidersBack链接:按 http(s)", "LargeSmall", "Files头校验后读进内存。 */
internal suspend fun downloadImageUrl(http: okhttp3.OkHttpClient, url: String, revisedPrompt: String? = null): GeneratedImage {
    val parsed = url.toHttpUrlOrNull() ?: throw ImageError.BadImage("image url is not http(s)")
    if (parsed.scheme != "http" && parsed.scheme != "https") throw ImageError.BadImage("image url is not http(s)")
    val req = okhttp3.Request.Builder().url(parsed).get().build()
    return try {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw ModelError.Server(resp.code)
                val body = resp.body ?: throw ImageError.BadImage("empty image response")
                val declared = body.contentLength()
                if (declared > MAX_IMAGE_BYTES) throw ImageError.TooLarge(declared)
                val out = java.io.ByteArrayOutputStream()
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMAGE_BYTES) throw ImageError.TooLarge(total)
                        out.write(buf, 0, n)
                    }
                }
                decodeImage(out.toByteArray(), revisedPrompt)
            }
        }
    } catch (e: java.io.IOException) {
        throw HttpSupport.networkError(http, req, e)
    }
}
