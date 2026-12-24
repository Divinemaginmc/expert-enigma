package com.wangzan101.vexia_zovex.core.model

/**
 * 一个组的Strategy。v1 实现 [Failover]；[Weighted]", "[LeastLatency]", "[CostFirst] 先留API type,
 * Choose和Records已经能跑,界面Up逐步放开。
 */
enum class GroupStrategy(val wire: String) {
    /** 按 priority 顺序,Use the next model only when the previous one fails. */
    Failover("failover"),

    /** New chat按 weight 分配一个Members,之后粘住;不是按每个请求轮询。 */
    Weighted("weighted"),

    /** 按近期OK率和延迟选;样本少的Members保留一点探索。 */
    LeastLatency("least-latency"),

    /** 按User填的Cost档位选;NoneCostData的Members排在后面。 */
    CostFirst("cost-first");

    companion object {
        fun of(wire: String?): GroupStrategy = entries.firstOrNull { it.wire == wire } ?: Failover
    }
}

/**
 * 组里的一个Members。[configId] 指向 [com.wangzan101.vexia_zovex.settings.ProviderConfig] 的 id;
 * 组Members会让这条Configuring不被 `ProviderStore.prune` 删掉。
 */
data class GroupMember(
    val configId: String,
    /** 越Small越先;同优先级按Members列表顺序。 */
    val priority: Int = 0,
    /** 1..100,只有 [GroupStrategy.Weighted] 用。 */
    val weight: Int = 1,
    val enabled: Boolean = true,
    /** 覆盖角色选的思考档位;null 跟随角色。MembersNot supported时Ignore。 */
    val reasoningEffort: String? = null,
    /** 只有 [GroupStrategy.CostFirst] 用:越Small越便宜;null 表示User没填。 */
    val costRank: Int? = null,
)

/** 限额;v1 不读,v2 接。 */
data class GroupLimits(
    val requestsPerMinute: Int? = null,
    val maxConcurrent: Int? = null,
    val dailyTokens: Long? = null,
    val dailyCostMicros: Long? = null,
)

/**
 * Model groups:一组具体Model,按 [strategy] Choose来Answer。[members] 的顺序是界面Up的顺序;
 * 实际先后看 [GroupMember.priority]。组不能套组。
 */
data class ModelGroup(
    val id: String,
    val name: String,
    val strategy: GroupStrategy = GroupStrategy.Failover,
    val members: List<GroupMember> = emptyList(),
    /** 同一Conversations尽量固定在一个MembersUp,保护前缀缓存;Default开。 */
    val sticky: Boolean = true,
    /** v3:AllowNoneTools", "Read only的并行 racing;Default关。 */
    val raceReadOnly: Boolean = false,
    val limits: GroupLimits = GroupLimits(),
) {
    val enabledMembers: List<GroupMember> get() = members.filter { it.enabled }

    /**
     * 这个组能不能被某个Roles选Medium。Main model要求全员SupportedTool calling;View image要求至少一个MembersCan see images;
     * 轻量不强制(Not supportedTools时 lightSteps 自己不会启用)。[capsOf] 取不到Configuring时按不满足算。
     */
    fun usableFor(role: ModelRole, capsOf: (String) -> Capabilities?): Boolean {
        val caps = enabledMembers.mapNotNull { capsOf(it.configId) }
        if (caps.isEmpty()) return false
        return when (role) {
            ModelRole.Main -> caps.all { it.toolCalls }
            ModelRole.Vision -> caps.any { it.vision }
            ModelRole.Light -> true
        }
    }
}

/** Members的稳定身份:By provider + Model name,不按Configuring id(Configuring删了重建会变)。 */
data class MemberKey(val providerId: String, val model: String) {
    override fun toString(): String = if (providerId.isEmpty()) model else "$providerId/$model"
}

/** 这一次请求对Members的要求;由 ModelCaller 按实际请求算。 */
data class ModelNeed(
    val toolCalls: Boolean = false,
    val vision: Boolean = false,
    val images: Int = 0,
    /** 估算的整份请求 token(Messages + 固定开销),用来筛掉窗口太Small的Members。 */
    val estimatedTokens: Int = 0,
)
