package com.wangzan101.vexia_zovex.miniapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import com.wangzan101.vexia_zovex.core.miniapp.AppOrigin
import com.wangzan101.vexia_zovex.core.miniapp.PackageException
import com.wangzan101.vexia_zovex.core.miniapp.PackageProblem
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppImportScreen
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.ui.theme.appearanceDark
import com.wangzan101.vexia_zovex.ui.theme.systemBarsFor

/**
 * Add mini app（设计稿 §12.2）。三种来路：别的 App 用「Open方式」「Share」给的 `.vexia_zovexapp`（只收别的 App 的 content:// Address，
 * 见 [MiniAppTransfer.acceptsUri]），列表页「Import」选的Files，以及Apply内放Down的Package（Conversations里的Attachments", "DirectoryDownload的，
 * 见 [MiniAppTransfer.handoff]）。都先在Import页给人看，点了Add才装。
 */
class MiniAppImportActivity : ComponentActivity() {
    private var handoffKey: String? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handoffKey = intent.getStringExtra(EXTRA_HANDOFF)
        val handed = handoffKey?.let(MiniAppTransfer::handed)
        val uri = if (handoffKey == null) incoming(intent) else null
        val origin = handed?.origin ?: AppOrigin.Imported
        val load: suspend () -> Result<ByteArray> = when {
            handed != null -> { -> Result.success(handed.bytes) }
            uri != null -> { -> MiniAppTransfer.readBytes(this, uri) }
            else -> { -> Result.failure(PackageException("nothing to import", PackageProblem.Empty)) }
        }
        setContent {
            val dark = appearanceDark()
            LaunchedEffect(dark) { systemBarsFor(dark) }
            VexiaZovexTheme(dark = dark, reduceMotion = animationsOff(this)) {
                MiniAppImportScreen(origin, load, onBack = ::finish) { id ->
                    MiniAppActivity.open(this, id)
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) handoffKey?.let(MiniAppTransfer::release)
        super.onDestroy()
    }

    /** 「Open方式」给的 data，or「Share」给的 EXTRA_STREAM。 */
    private fun incoming(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        else -> intent.data
    }

    companion object {
        private const val EXTRA_HANDOFF = "handoff"

        /** OpenImport页看Apply内放Down的Package（[MiniAppTransfer.handoff] 给的钥匙）。 */
        fun openHanded(context: Context, key: String) {
            context.startActivity(Intent(context, MiniAppImportActivity::class.java).putExtra(EXTRA_HANDOFF, key))
        }

        /** OpenImport页看User选的Files [uri]（列表页「Import」）。 */
        fun openUri(context: Context, uri: Uri) {
            context.startActivity(
                Intent(context, MiniAppImportActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }
    }
}
