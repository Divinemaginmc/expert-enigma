package com.wangzan101.vexia_zovex.settings.ui.models

import android.content.Context
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.settings.Ability
import com.wangzan101.vexia_zovex.settings.AesGcmKeyCipher
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.ImageModelSettings
import com.wangzan101.vexia_zovex.settings.ImageProtocol
import com.wangzan101.vexia_zovex.settings.ImageService
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.VideoSettings
import com.wangzan101.vexia_zovex.settings.connect
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import javax.crypto.KeyGenerator

/**
 * Images", "Video model页:AddedProviders的Model直接单选,选Medium的那一行Right边是「Try / Try」;
 * 一家能做的都没接时列「Can do this, not added yet」;以前单独加的Server列成一组", "能删;可灵在Video页有自己的填 Key 页。
 * 测完把两页的Settings还原。
 */
@RunWith(AndroidJUnit4::class)
class MediaServiceScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences(FeatureFlags.PREFS, Context.MODE_PRIVATE)
    private val saved = mutableMapOf<String, String?>()
    private val keys = listOf("image_settings", "image_service_keys", "video_settings", "video_service_keys")

    @Before fun clear() {
        keys.forEach { saved[it] = prefs.getString(it, null) }
        prefs.edit().apply { keys.forEach(::remove) }.commit()
    }

    @After fun restore() {
        prefs.edit().apply { keys.forEach { k -> saved[k]?.let { putString(k, it) } ?: remove(k) } }.commit()
    }

    private fun store(): ProviderStore {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return ProviderStore(tmp.root, AesGcmKeyCipher { key })
    }

    @Test fun withNoImageProviderItListsVendorsAndAddProviderOpensTheFilteredDirectory() {
        val asked = mutableListOf<VendorDirectoryRequest.Ask>()
        compose.setContent { VexiaZovexTheme { ImageModelScreen(store(), onBack = {}, onAsk = { asked += it }) } }
        compose.onNodeWithTag("image-none").assertIsSelected()
        compose.onNodeWithTag("unconnected-zhipu").performScrollTo()
        compose.onNodeWithTag("media-add-provider").performScrollTo().performClick()
        assertEquals(listOf(VendorDirectoryRequest.Ask(Ability.Image)), asked)
    }

    @Test fun aConnectedProvidersImageModelsArePickedDirectly() {
        val s = store()
        s.connect("智谱", ProviderConfig.Kind.OpenAiCompat, "https://open.bigmodel.cn/api/paas/v4", "key", emptyList<ListedModel>())
        compose.setContent { VexiaZovexTheme { ImageModelScreen(s, onBack = {}) } }
        compose.onNodeWithTag("unconnected-bailian").assertDoesNotExist()
        compose.onNodeWithTag("media-try").assertDoesNotExist()
        compose.onNodeWithTag("media-model-cogview-4-250304").performScrollTo().performClick()
        val choice = ImageModelSettings.get(context).state.value.choice!!
        assertEquals("cogview-4-250304", choice.model)
        assertEquals(ImageProtocol.Zhipu, choice.protocol)
        compose.onNodeWithTag("media-try").assertExists()
        compose.onNodeWithText("Try").assertExists()
    }

    @Test fun anOldImageServiceIsAGroupThatTakesATypedModelAndCanBeDeleted() {
        val service = ImageService("image-service-1", "relay.example.com", "https://relay.example.com/v1", ImageProtocol.OpenAiImages)
        prefs.edit().putString("image_settings",
            " ""{"services":[{"id":"${service.id}","name":"${service.name}","baseUrl":"${service.baseUrl}","protocol":"${service.protocol.wire}"}]}" "",
        ).commit()
        compose.setContent { VexiaZovexTheme { ImageModelScreen(store(), onBack = {}) } }
        compose.onNodeWithText("relay.example.com").assertExists()
        compose.onNodeWithTag("media-manual-${service.id}").performScrollTo().performTextInput("flux")
        compose.onNodeWithTag("media-manual-use-${service.id}").performClick()
        assertEquals("flux", ImageModelSettings.get(context).state.value.choice!!.model)
        compose.onNodeWithTag("media-model-flux").assertIsSelected()

        compose.onNodeWithText("Delete this image service").performScrollTo().performClick()
        compose.onNodeWithTag("image-none").assertIsSelected()
        assertNull(ImageModelSettings.get(context).state.value.choice)
    }

    @Test fun klingHasItsOwnKeyPageAndItsFirstModelIsSelected() {
        compose.setContent { VexiaZovexTheme { VideoModelScreen(store(), onBack = {}) } }
        compose.onNodeWithTag("video-none").assertIsSelected()
        compose.onNodeWithTag("unconnected-kling").performScrollTo().performClick()
        compose.onNodeWithTag("video-vendor-key").performTextInput("kling-key")
        compose.onNodeWithTag("video-vendor-save").performClick()

        val settings = VideoSettings.get(context)
        val choice = settings.state.value.choice!!
        assertEquals("kling-4.0", choice.model)
        assertEquals("kling", choice.backendId)
        assertEquals("kling-key", settings.serviceKey(choice.providerId))
        compose.onNodeWithTag("media-model-kling-4.0").assertIsSelected()
        compose.onNodeWithText("Try").assertExists()
        compose.onNodeWithTag("unconnected-kling").assertDoesNotExist()
    }
}
