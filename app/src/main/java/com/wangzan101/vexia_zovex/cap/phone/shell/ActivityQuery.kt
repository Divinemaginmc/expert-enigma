package com.wangzan101.vexia_zovex.cap.phone.shell

/**
 * 系统API type查不了哪些页面能接一个 Intent 时(有的系统在Apply这一侧的查询里另读Settings,外壳身份读不了就抛错),
 * Change问 `cmd package query-activities`:查询在系统Server里做,只认外壳身份。不依赖安卓类,单元Test直接调。
 */
internal object ActivityQuery {
    /** 命令参数:[action]", "可选 [type]", "[uri]", "[category],限定 [packageName] 时只查这个Package;[user] 查哪份User(DefaultCurrentUser)。 */
    fun args(action: String, type: String? = null, uri: String? = null, category: String? = null, packageName: String? = null, user: String = "current"): List<String> =
        listOf("cmd", "package", "query-activities", "--brief", "--user", user, "-a", action) +
            listOfNotNull(type?.let { "-t" }, type) + listOfNotNull(uri?.let { "-d" }, uri) +
            listOfNotNull(category?.let { "-c" }, category) + listOfNotNull(packageName?.let { "-p" }, packageName)

    /** 从Output里取出每个页面的 (Package名, 完整类名);以点开头的短类名补UpPackage名。 */
    fun parse(output: String): List<Pair<String, String>> = output.lineSequence().mapNotNull { line ->
        val m = COMPONENT.matchEntire(line.trim()) ?: return@mapNotNull null
        val (pkg, cls) = m.destructured
        pkg to if (cls.startsWith(".")) pkg + cls else cls
    }.distinct().toList()

    private val COMPONENT = Regex(" ""([A-Za-z][\w.]*)/([\w.$]+)" "")
}
