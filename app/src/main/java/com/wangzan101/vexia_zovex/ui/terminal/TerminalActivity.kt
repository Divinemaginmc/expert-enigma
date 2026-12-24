package com.wangzan101.vexia_zovex.ui.terminal

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.ui.theme.appearanceDark
import com.wangzan101.vexia_zovex.ui.theme.systemBarsFor

/**
 * UserTerminal:一个独立页面,里面是这个Conversation workspaces的 shell。不经过Model,不写Run records;
 * Leave页面不会Until会话(转屏", "按 Home 再回来都还在),进程被杀时随 App 一起Until。
 */
class TerminalActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val conversationId = intent.getStringExtra(EXTRA_CONVERSATION)
        val workspaceKey = intent.getStringExtra(EXTRA_WORKSPACE)?.let(WorkspaceKey::parse)
        if (conversationId == null && workspaceKey == null) { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE)
        val app = applicationContext as VexiaZovexApp
        setContent {
            val dark = appearanceDark()
            LaunchedEffect(dark) { systemBarsFor(dark) }
            VexiaZovexTheme(dark = dark, reduceMotion = animationsOff(this)) {
                TerminalRoute(app, conversationId, workspaceKey, title, onDone = ::finish)
            }
        }
    }

    companion object {
        const val EXTRA_CONVERSATION = "conversationId"
        const val EXTRA_WORKSPACE = "workspaceKey"
        const val EXTRA_TITLE = "title"
    }
}

/** 从ConversationsMenuorSettings里的Workspace行Open terminal。 */
object TerminalLauncher {
    fun open(context: Context, conversationId: String, title: String?) {
        val intent = Intent(context, TerminalActivity::class.java)
            .putExtra(TerminalActivity.EXTRA_CONVERSATION, conversationId)
            .putExtra(TerminalActivity.EXTRA_TITLE, title)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openWorkspace(context: Context, workspace: WorkspaceKey, title: String?) {
        val intent = Intent(context, TerminalActivity::class.java)
            .putExtra(TerminalActivity.EXTRA_WORKSPACE, workspace.wire)
            .putExtra(TerminalActivity.EXTRA_TITLE, title)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
