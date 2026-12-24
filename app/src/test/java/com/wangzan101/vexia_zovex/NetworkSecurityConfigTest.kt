package com.wangzan101.vexia_zovex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 网络安全Configuring的守护:企业内网Self-hostedServer靠这两条声明直连(明文 http + User安装的 CA),
 * 删掉任何一条都会退化成「只信系统证书的加密端点」,#361 的场景重New连不Up。
 */
class NetworkSecurityConfigTest {

    private fun baseConfig(): Element {
        val file = File("src/main/res/xml/network_security_config.xml")
        assertTrue("network security config not found from ${File(".").absolutePath}", file.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val configs = doc.getElementsByTagName("base-config")
        assertEquals("expected exactly one base-config", 1, configs.length)
        return configs.item(0) as Element
    }

    /** User自己在本机or局域网跑的ModelServer多半只有 http,这条删了它们全连不Up。 */
    @Test
    fun cleartextStaysPermitted() {
        assertEquals("true", baseConfig().getAttribute("cleartextTrafficPermitted"))
    }

    /**
     * 公司内部 CA 签发的Self-hosted端点(GPUStack/vLLM 一类)全靠User CA 这条:显式声明锚点后System default
     * 不再接受User证书,普通UserNone root 装不进系统信任区。装 CA 需User在系统Settings里主动Actions。
     */
    @Test
    fun trustAnchorsIncludeUserInstalledCertificates() {
        val anchors = baseConfig().getElementsByTagName("certificates")
        val sources = (0 until anchors.length).map { (anchors.item(it) as Element).getAttribute("src") }
        assertEquals(setOf("system", "user"), sources.toSet())
    }
}
