package com.wangzan101.vexia_zovex.task

import androidx.test.platform.app.InstrumentationRegistry

/** 真机Test用:被测 App 进程里那一份任务环境(UseModel source", "评测钩子", "Look at screen画面)。 */
internal val testTasks: TaskEnvironment
    get() = TaskEnvironment.of(InstrumentationRegistry.getInstrumentation().targetContext)
