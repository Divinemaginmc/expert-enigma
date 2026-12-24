package com.wangzan101.vexia_zovex.ui.viewer

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.ui.theme.systemBarsFor

/**
 * App 里的FilesView页:Web", "Markdown", "PDF", "Images和文本类Files在这里直接看,None另找 App。
 * 自成一个 Activity,Conversations里的Files卡片之外,别处(Floating capsule", "Notifications)也能用 [FileViewer.open] Open。
 */
class FileViewerActivity : ComponentActivity() {
    // 安卓 12 及以前套Up App 里选的Language;13 起系统自己套
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) { finish(); return }
        val name = intent.getStringExtra(EXTRA_NAME) ?: uri.lastPathSegment.orEmpty()
        val kind = FileViewer.kindOf(this, uri, name)
        setContent {
            val dark = com.wangzan101.vexia_zovex.ui.theme.appearanceDark()
            androidx.compose.runtime.LaunchedEffect(dark) { systemBarsFor(dark) }
            VexiaZovexTheme(dark = dark, reduceMotion = animationsOff(this)) {
                com.wangzan101.vexia_zovex.ui.AdaptiveWindow {
                    FileViewerScreen(uri, name, kind, onBack = ::finish)
                }
            }
        }
    }

    companion object {
        const val EXTRA_NAME = "name"
    }
}

/** OpenFiles的入口:能在 App 里看的进 [FileViewerActivity],其余交给系统里能Open它的 App。 */
object FileViewer {
    fun kindOf(context: Context, uri: Uri, name: String): ViewerKind? =
        ViewerKinds.of(runCatching { context.contentResolver.getType(uri) }.getOrNull(), name)

    fun open(context: Context, uri: Uri, name: String) {
        if (kindOf(context, uri, name) == null) { openElsewhere(context, uri, name); return }
        val intent = Intent(context, FileViewerActivity::class.java).setData(uri).putExtra(FileViewerActivity.EXTRA_NAME, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Open with another app:系统的Choose面板,None能Open的 App 时Notes一句。 */
    fun openElsewhere(context: Context, uri: Uri, name: String) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(context, uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        start(context, Intent.createChooser(intent, name), tr(R.string.viewer_no_open_app))
    }

    /** Share:把Files发给别的 App(带ReadGrant)。[exclude] 是Share面板里不列的目标(比如 Vexia Zovex 自己收不了的入口)。 */
    fun share(context: Context, uri: Uri, name: String, exclude: List<ComponentName> = emptyList()) {
        val intent = Intent(Intent.ACTION_SEND).setType(mimeOf(context, uri)).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, name)
        if (exclude.isNotEmpty()) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, exclude.toTypedArray())
        start(context, chooser, tr(R.string.viewer_no_share_app))
    }

    /** Save to phone:Make a copy进「Download/Vexia Zovex」,别的 App 也能Open;完了Notes一句。 */
    fun saveToPhone(context: Context, uri: Uri, name: String) {
        val app = context.applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main).launch {
            val ok = runCatching { com.wangzan101.vexia_zovex.cap.sandbox.ShareExporter(app).exportUri(uri, name) }.isSuccess
            Toast.makeText(app, tr(if (ok) R.string.viewer_saved_to_phone else R.string.viewer_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    private fun mimeOf(context: Context, uri: Uri): String =
        runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "*/*"

    private fun start(context: Context, chooser: Intent, failure: String) {
        try {
            context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, failure, Toast.LENGTH_SHORT).show()
        }
    }
}
