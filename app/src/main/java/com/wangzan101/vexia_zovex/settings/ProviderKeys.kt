package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.KeyLedger
import com.wangzan101.vexia_zovex.core.model.KeyPoolManager
import kotlinx.coroutines.flow.StateFlow

// Providers存储:API key 的增删", "轮Use与额度Connection
/** Providers的所有Configuring密钥 (KeyPool)。 */
fun ProviderStore.providerKeys(providerId: String): List<String> {
    val raw = providerKey(providerId) ?: return emptyList()
    return KeyPoolManager.shared.parseKeys(raw)
}

/** 向Providers密钥池Medium追加New密钥。 */
fun ProviderStore.addProviderKey(providerId: String, newKey: String) {
    synchronized(this) {
        val current = providerKeys(providerId)
        val added = KeyPoolManager.shared.parseKeys(newKey)
        val combined = (current + added).distinct()
        setKey(providerId, combined.joinToString(", "))
    }
}

/** 从Providers密钥池MediumRemove指定密钥。 */
fun ProviderStore.removeProviderKey(providerId: String, keyToRemove: String) {
    synchronized(this) {
        val current = providerKeys(providerId)
        val remaining = current.filterNot { it == keyToRemove }
        setKey(providerId, remaining.joinToString(", "))
    }
}

/** ProvidersCurrent活跃Ready的密钥 (优先从 KeyPool MediumAutomatic轮询", "避开限流密钥)。 */
fun ProviderStore.activeApiKey(providerId: String): String? {
    val raw = providerKey(providerId) ?: return null
    KeyPoolManager.shared.register(providerId, raw)
    return KeyPoolManager.shared.getActiveKey(providerId) ?: providerKeys(providerId).firstOrNull()
}

/**
 * 每次请求现取一把密钥交给池轮Use:池里有Ready密钥给池里那把,全在冷却/耗尽时落回第一把如实报错。
 * Up游拒了这把(见 [com.wangzan101.vexia_zovex.core.model.keyRejectionOf])时按Status记账(429 冷却", "401/403 耗尽),
 * 用OK了把它Restore成Ready(落回被标过的那把也算)。没存 Key 时为 null。
 * ConversationsModel和不走Conversations的Capabilities(Images", "Read aloud", "Video", "决策", "Search接地)都经这里取密钥,免得把逗号/Use行连起来的整串当成一把Send去。
 */
fun ProviderStore.keyRotation(providerId: String): ProviderKeyRotation? {
    if (providerKey(providerId) == null) return null
    return ProviderKeyRotation(
        nextKey = { activeApiKey(providerId) },
        keyLedger = KeyPoolManager.shared.ledger(providerId),
    )
}

/** 一次请求按密钥池轮Use用的两样:现取Down一把密钥,和每把用Down来的记账(被拒冷却/耗尽,用OK了RestoreReady)。 */
class ProviderKeyRotation(
    val nextKey: () -> String?,
    val keyLedger: KeyLedger,
)

/** 这个ModelConfiguring所属Providers的 Key。动态优先从 KeyPool MediumBack健康的活跃密钥。 */
fun ProviderStore.apiKey(configId: String): String? =
    _configs.value.firstOrNull { it.id == configId }?.let { activeApiKey(it.providerId) }

/** Providers的 Key 原文。解不开(例如密钥库被系统清掉)时当作None Key。 */
fun ProviderStore.providerKey(providerId: String): String? {
    val enc = synchronized(this) { keys[providerId] } ?: return null
    return runCatching { String(cipher.decrypt(decode(enc))) }.getOrNull()
}

/** 只为仍匹配这次额度查询的ProvidersConfiguring取 Key;存着多把时只取池里的一把,不能把整串当成一把Send去。 */
internal fun ProviderStore.allowanceKey(provider: Provider, revision: Long): String? = synchronized(this) {
    if (matchesAllowanceConnection(provider, revision)) providerKeys(provider.id).firstOrNull() else null }

internal fun ProviderStore.matchesAllowanceConnection(provider: Provider, revision: Long): Boolean {
    val current = provider(provider.id) ?: return false
    return current.baseUrl == provider.baseUrl && current.kind == provider.kind && current.signIn == provider.signIn &&
        (_providerKeyRevisions.value[provider.id] ?: 0L) == revision
}

/** 这个Providers存了 Key None(本地Server可以不填)。 */
fun ProviderStore.hasKey(providerId: String): Boolean = synchronized(this) { providerId in keys }

/**
 * 各Providers池里被Up游Refuse过(401/403)", "这次运行里不再参与轮Use的 Key(Providers id → Rejected的 Key);
 * 重NewSave这家的 Key orEnable again后不再有。见 [KeyPoolManager.rejected]。
 */
val ProviderStore.rejectedProviderKeys: StateFlow<Map<String, Set<String>>> get() = KeyPoolManager.shared.rejected

/** 让这家ProvidersRejected过的 Key 重New参与轮Use。 */
fun ProviderStore.reactivateProviderKeys(providerId: String) = KeyPoolManager.shared.reactivate(providerId)

internal fun ProviderStore.setKey(providerId: String, apiKey: String) {
    keys = if (apiKey.isEmpty()) keys - providerId else keys + (providerId to encode(cipher.encrypt(apiKey.toByteArray())))
    writeAtomically(keyFile, keysJson())
    val revisions = _providerKeyRevisions.value
    _providerKeyRevisions.value = revisions + (providerId to ((revisions[providerId] ?: 0L) + 1))
    KeyPoolManager.shared.register(providerId, apiKey)
}

/** Use掉一个Providers的 Key(它Down面的Model都用这一个)。 */
fun ProviderStore.updateProviderKey(providerId: String, apiKey: String) {
    synchronized(this) {
        if (provider(providerId) != null) setKey(providerId, apiKey)
    }
}
