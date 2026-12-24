package com.wangzan101.vexia_zovex.discord

import android.content.Context
import com.wangzan101.vexia_zovex.channel.ChannelImagePolicy
import com.wangzan101.vexia_zovex.channel.PreparedInboundImage
import com.wangzan101.vexia_zovex.channel.RemoteImage
import com.wangzan101.vexia_zovex.channel.SavedChannelImage
import com.wangzan101.vexia_zovex.channel.StoredRemoteImages
import com.wangzan101.vexia_zovex.channel.prepareInboundImage
import com.wangzan101.vexia_zovex.channel.withInboundExtension
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordApi
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordAttachment
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordMessage
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import java.io.File
import java.io.InputStream

interface DiscordImages {
    suspend fun saveIncoming(message: DiscordMessage, peer: ChannelPeer, maxBytes: Long): List<SavedDiscordImage>
    suspend fun verify(peer: ChannelPeer, image: Delivery.Image): Boolean
    suspend fun read(peer: ChannelPeer, image: Delivery.Image): ByteArray
}

typealias SavedDiscordImage = SavedChannelImage

/** Messages带的图;没带图而Quoted了带图的Messages时用被QuotedMessages的图([ChannelImagePolicy.withQuoted])。 */
fun DiscordMessage.imageAttachments(): List<DiscordAttachment> =
    ChannelImagePolicy.withQuoted(attachments.filter { it.isImage() }) {
        referencedMessage?.attachments.orEmpty().filter { it.isImage() }
    }

/** Discord 的图按Attachments URL Download,落盘规则走 [StoredRemoteImages]。 */
class StoredDiscordImages(private val remote: StoredRemoteImages) : DiscordImages {
    constructor(
        tempDir: File,
        workspace: (String) -> File,
        gate: WorkspaceFileGate,
        tree: SandboxTree,
        download: suspend (String, Long) -> ByteArray,
        maxDownloadBytes: () -> Long,
        room: (String) -> Boolean,
        openExport: (String) -> InputStream?,
        prepare: (ByteArray, String) -> PreparedInboundImage = ::prepareInboundImage,
    ) : this(StoredRemoteImages(tempDir, workspace, gate, tree, download, maxDownloadBytes, room, openExport, prepare))

    override suspend fun saveIncoming(message: DiscordMessage, peer: ChannelPeer, maxBytes: Long): List<SavedDiscordImage> {
        // Messages ID 只用来区分不同Messages:去掉路径分隔符等字符并限长,避免拼进Files名后带路径or超长。
        val prefix = "discord_${StoredRemoteImages.safeName(message.id, "unknown").take(32)}_"
        val images = message.imageAttachments().mapIndexed { index, att ->
            val file = StoredRemoteImages.safeName(att.filename, "img_$index.jpg").takeLast(64)
            RemoteImage(att.url.ifBlank { att.proxyUrl.orEmpty() }, att.contentType, att.filename) { ext ->
                prefix + withInboundExtension(file, ext)
            }
        }
        return remote.saveIncoming(images, peer, maxBytes)
    }

    override suspend fun verify(peer: ChannelPeer, image: Delivery.Image) = remote.verify(peer, image)
    override suspend fun read(peer: ChannelPeer, image: Delivery.Image) = remote.read(peer, image)
}

internal fun androidDiscordImages(context: Context, api: DiscordApi, maxDownloadBytes: () -> Long): DiscordImages =
    StoredDiscordImages(
        StoredRemoteImages.android(context, "discord-images", { url, limit -> api.downloadAttachment(url, limit) }) {
            ChannelImagePolicy.byteLimit(maxDownloadBytes(), DiscordApi.MAX_DOWNLOAD_BYTES)
        },
    )
