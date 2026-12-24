package com.wangzan101.vexia_zovex.wechat

import com.wangzan101.vexia_zovex.channel.PreparedInboundImage
import com.wangzan101.vexia_zovex.channel.prepareInboundImage
import com.wangzan101.vexia_zovex.core.cap.wechat.WechatDownloadedImage

internal fun prepareWechatImage(image: WechatDownloadedImage): PreparedWechatImage =
    prepareInboundImage(image.bytes, image.extension)
