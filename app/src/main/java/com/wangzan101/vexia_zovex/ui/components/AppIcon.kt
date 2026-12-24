package com.wangzan101.vexia_zovex.ui.components

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** PhoneUp某个 App 自己的图标(选 App 的列表共用);Background读,读出来之前留一块浅灰占位。同一进程里读过的不再读。 */
@Composable
fun AppIcon(pkg: String, size: Dp = 30.dp) {
    val pm = LocalContext.current.packageManager
    val px = with(LocalDensity.current) { size.roundToPx() }
    // 同一个LocationUse成别的 App 时(列表重排", "Search筛选)整块按Package名重来:produceState Use key 时会留着Previous match App 的图,不能沿用
    key(pkg, px) {
        val bitmap by produceState(AppIcons.cached(pkg, px)) {
            if (value == null) value = withContext(Dispatchers.IO) { AppIcons.load(pm, pkg, px) }
        }
        val b = bitmap
        if (b != null) Image(b, null, Modifier.size(size))
        else Box(Modifier.size(size).background(VexiaZovexTheme.colors.fill, RoundedCornerShape(size * 0.27f)))
    }
}

private object AppIcons {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun cached(pkg: String, px: Int): ImageBitmap? = cache["$pkg@$px"]

    fun load(pm: PackageManager, pkg: String, px: Int): ImageBitmap? = cache["$pkg@$px"] ?: runCatching {
        val d = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, px)
        d.draw(Canvas(bmp))
        bmp.asImageBitmap()
    }.getOrNull()?.also { cache["$pkg@$px"] = it }
}
