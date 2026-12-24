package com.wangzan101.vexia_zovex.teach

import com.wangzan101.vexia_zovex.core.learn.teach.TeachCodec
import com.wangzan101.vexia_zovex.core.learn.teach.TeachSession
import com.wangzan101.vexia_zovex.core.learn.teach.TeachSkill
import com.wangzan101.vexia_zovex.core.learn.teach.TeachTrace
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import java.io.File

/** 一份示范轨迹，只留合并后的步骤。Discard", "Refuse", "Deleteor收Down后整个Directory删掉。 */
class TeachFiles(dir: File) {
    private val root = File(dir, "teach")
    private val file = File(root, "session.json")

    @Synchronized fun load(): TeachSession? {
        if (!file.isFile) return null
        val text = try {
            file.readText()
        } catch (e: Exception) {
            delete()
            return null
        }
        val session = try {
            TeachCodec.decode(text)
        } catch (e: Exception) {
            delete()
            return null
        }
        if (!TeachSkill.ID.matches(session.id)) {
            delete()
            return null
        }
        val redacted = TeachTrace.redactStored(session)
        if (redacted != session) runCatching { save(redacted) }
        return redacted
    }

    @Synchronized fun save(session: TeachSession) {
        if (!TeachSkill.ID.matches(session.id)) return
        root.mkdirs()
        AtomicFiles.write(file, TeachCodec.encode(session), durable = false)
    }

    @Synchronized fun delete() {
        root.deleteRecursively()
    }
}
