package com.wangzan101.vexia_zovex.voice.ondevice

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 加载OK本机Speech inputModel都放这里:每个Package(id + Versions)只加载一次,之后常驻;
 * 闲置 [idleMs] or系统内存紧张([release])时释放,Down次用到再加载。
 *
 * 加载在 [scope] 里跑,不跟着Calls方:按DownTalk时 [prewarm] From加载,Calls方Cancelor等超时,加载照样做完留着用。
 * 释放时正在Speech input的那次不会被拆掉原生对象,而是等它Until再关;那次照常拿到Text,之后再用这个句柄才报 [OnDeviceSttException]。
 * Speech input本身也在 [scope] 里跑(见 [Held.transcribe]):原生解码Cancel不了,Calls方的超时要能立刻Back。
 */
class OnDeviceEngines(
    private val backends: OnDeviceBackends,
    private val scope: CoroutineScope,
    private val idleMs: Long = IDLE_MS,
    private val options: EngineOptions = EngineOptions.default(),
    private val loadDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** 一个Package的加载:[ready] Done后就是Ready的Model。 */
    private inner class Slot(val version: Int) {
        val ready = CompletableDeferred<Held>()
        @Volatile var held: Held? = null
        /** 有人等这次加载等到了超时;之后再来的不再干等,直接报超时,直到它真加载完。 */
        @Volatile var timedOut = false
    }

    private val lock = Any()
    private val slots = HashMap<String, Slot>()

    /** 提前在Background加载(按DownTalk时调),不等结果;Error留到 [engine] 时再报。 */
    fun prewarm(pack: InstalledVoicePack) {
        if (usable(pack)) slot(pack)
    }

    /** 这个Package加载OKModel;还没加载就加载,最多等 [OnDeviceTimeout.LOAD_TIMEOUT_MS]。 */
    suspend fun engine(pack: InstalledVoicePack): OnDeviceSttEngine {
        if (!usable(pack)) throw OnDeviceSttException(OnDeviceSttException.Kind.Unsupported, "no backend for ${pack.entry.backend}/${pack.entry.family} on this device")
        val slot = slot(pack)
        val timeout = { OnDeviceSttException(OnDeviceSttException.Kind.Timeout, "loading ${pack.entry.id} took over ${OnDeviceTimeout.LOAD_TIMEOUT_MS} ms") }
        // 卡住的加载还没做完:不再每次干等一整个Up限;它晚些Done照常用
        if (slot.timedOut && !slot.ready.isCompleted) throw timeout()
        val held = withTimeoutOrNull(OnDeviceTimeout.LOAD_TIMEOUT_MS) { slot.ready.await() }
            ?: run {
                slot.timedOut = true
                throw timeout()
            }
        held.touch()
        return held
    }

    /** 释放所有Model(系统内存紧张时调)。 */
    fun release() {
        val all = synchronized(lock) { slots.values.toList().also { slots.clear() } }
        all.forEach { retire(it, OnDeviceSttException.Kind.OutOfMemory) }
    }

    /** 释放一个Package(DeleteorUseVersions时调)。 */
    fun release(packId: String) {
        synchronized(lock) { slots.remove(packId) }?.let { retire(it, OnDeviceSttException.Kind.Missing) }
    }

    private fun usable(pack: InstalledVoicePack): Boolean =
        backends.find(pack.entry.backend)?.let { it.supports(pack.entry.family) && it.abiSupported() } == true

    /** CurrentVersions的加载(在做or做完);None就From一个。旧Versions先释放,不和NewVersions同时占内存。 */
    private fun slot(pack: InstalledVoicePack): Slot {
        var stale: Slot? = null
        var created = false
        val slot = synchronized(lock) {
            slots[pack.entry.id]?.takeIf { it.version == pack.entry.version }
                ?: Slot(pack.entry.version).also { stale = slots.put(pack.entry.id, it); created = true }
        }
        stale?.let { retire(it, OnDeviceSttException.Kind.Missing) }
        if (created) start(pack, slot)
        return slot
    }

    private fun start(pack: InstalledVoicePack, slot: Slot) {
        val backend = backends.find(pack.entry.backend)!!
        scope.launch(loadDispatcher) {
            val outcome = try {
                Result.success(backend.load(pack, options))
            } catch (e: CancellationException) {
                Result.failure(e)
            } catch (e: OnDeviceSttException) {
                Result.failure(e)
            } catch (e: OutOfMemoryError) {
                Result.failure(OnDeviceSttException(OnDeviceSttException.Kind.OutOfMemory, "out of memory loading ${pack.entry.id}", e))
            } catch (e: UnsatisfiedLinkError) {
                Result.failure(OnDeviceSttException(OnDeviceSttException.Kind.Unsupported, "native library unavailable", e))
            } catch (e: Throwable) {
                Result.failure(OnDeviceSttException(OnDeviceSttException.Kind.Corrupt, "failed to load ${pack.entry.id}: ${e.message}", e))
            }
            outcome.fold(
                onSuccess = { engine ->
                    val held = Held(pack.entry.id, slot, engine)
                    slot.held = held
                    // 加载途Medium被释放了:直接关掉,不留着
                    if (slot.ready.complete(held)) held.touch() else engine.close()
                },
                onFailure = { error ->
                    // Error的加载不留:Down次用到重New试
                    synchronized(lock) { if (slots[pack.entry.id] === slot) slots.remove(pack.entry.id) }
                    slot.ready.completeExceptionally(error)
                },
            )
        }
    }

    /** 还在加载的,等它加载完就关;已经加载OK,等正在进行的Speech inputUntil再关。 */
    private fun retire(slot: Slot, kind: OnDeviceSttException.Kind) {
        if (slot.ready.completeExceptionally(OnDeviceSttException(kind, "voice pack released"))) return
        slot.held?.retire(kind)
    }

    /** 闲置到时:没在Speech input就释放;正在Speech input的那次Until后会重New计时。 */
    private fun idle(held: Held) {
        synchronized(lock) {
            if (slots[held.packId] === held.slot && held.retireIfIdle()) slots.remove(held.packId)
        }
    }

    /** 交给Calls方的句柄:记着正在进行的Speech input,释放时等它们Until再关原生Model。 */
    private inner class Held(val packId: String, val slot: Slot, private val inner: OnDeviceSttEngine) : OnDeviceSttEngine {
        private var inFlight = 0
        /** Calls方已经不等", "但原生解码还没Until的次数。 */
        private var abandoned = 0
        private var retired: OnDeviceSttException.Kind? = null
        private var idleJob: Job? = null

        /**
         * 原生解码会一直占着线程(JNI Calls,Cancel不了),所以放在 [scope] 里单独跑,Calls方只是等它:
         * Calls方超时orCancel就立刻Back,解码在Background跑完。[inFlight] 按解码真正Until算,
         * 释放or闲置都等它Until才关原生Model。被丢Down的解码还没Until时,New的Speech input直接报超时(UseNext match),
         * 不再Queue等同一把锁,也不会一次次占住More线程。
         */
        override suspend fun transcribe(pcm: ShortArray, language: String?): String {
            synchronized(this) {
                retired?.let { throw released(it) }
                if (abandoned > 0) {
                    throw OnDeviceSttException(OnDeviceSttException.Kind.Timeout, "an earlier recognition with $packId is still running")
                }
                inFlight++
                idleJob?.cancel()
            }
            val call = Call()
            val work = scope.async { decode(pcm, language) }
            work.invokeOnCompletion { finished(call) }
            val text = try {
                work.await()
            } catch (e: CancellationException) {
                synchronized(this) {
                    if (!work.isCompleted) {
                        call.gaveUp = true
                        abandoned++
                    }
                }
                throw e
            }.getOrThrow()
            // 解码途Medium被释放(Delete", "UseVersions", "内存紧张)也照常交出Text:原生对象等这次解码Until才关,
            // 后端把解码和Turn off排在一起,Text是有效的;只有之后再来的Speech input才报已释放
            return text
        }

        /** 一次Speech input:Calls方有None丢Down它;只在 synchronized(Held) 里读写。 */
        private inner class Call {
            var gaveUp = false
        }

        /** 真正的解码;错误都装进结果里,不让它从 [scope] 里往外抛。 */
        private suspend fun decode(pcm: ShortArray, language: String?): Result<String> = try {
            Result.success(inner.transcribe(pcm, language))
        } catch (e: CancellationException) {
            Result.failure(e)
        } catch (e: OnDeviceSttException) {
            Result.failure(e)
        } catch (e: OutOfMemoryError) {
            Result.failure(OnDeviceSttException(OnDeviceSttException.Kind.OutOfMemory, "out of memory transcribing with $packId", e))
        } catch (e: Throwable) {
            // Model已经加载OK,解码出意外不是Files损坏:报 Failed,界面只Speak「请Retry」,不让UserDownload again
            Result.failure(OnDeviceSttException(OnDeviceSttException.Kind.Failed, "on-device model $packId failed to transcribe: ${e.message}", e))
        }

        /** 一次解码真正Until(不管Calls方还等不等):已释放且None别的在跑就关原生Model,否则重New计闲置。 */
        private fun finished(call: Call) {
            val closeNow = synchronized(this) {
                inFlight--
                if (call.gaveUp) abandoned--
                if (retired == null) {
                    scheduleIdle()
                    false
                } else {
                    inFlight == 0
                }
            }
            if (closeNow) runCatching { inner.close() }
        }

        fun touch() = synchronized(this) { if (retired == null && inFlight == 0) scheduleIdle() }

        /** None正在进行的Speech input时释放并关掉,Back是否释放了;检查和释放是一步,不会撞Up刚From的Speech input。 */
        fun retireIfIdle(): Boolean {
            synchronized(this) {
                if (retired != null || inFlight > 0) return false
                retired = OnDeviceSttException.Kind.OutOfMemory
                idleJob?.cancel()
            }
            // 在 scope 里闲置到时Calls,原生 close Error不能往外抛
            runCatching { inner.close() }
            return true
        }

        fun retire(kind: OnDeviceSttException.Kind) {
            val closeNow = synchronized(this) {
                if (retired != null) return
                retired = kind
                idleJob?.cancel()
                inFlight == 0
            }
            // 可能在主线程Up(onTrimMemory)Calls,原生 close Error不能往外抛
            if (closeNow) runCatching { inner.close() }
        }

        /**
         * 不做事:这是共用的Model,Calls方 `engine(pack).use {}` 不该把它扔掉。
         * 释放只经 [OnDeviceEngines.release]", "`release(packId)` 和闲置计时。
         */
        override fun close() = Unit

        private fun scheduleIdle() {
            idleJob?.cancel()
            idleJob = scope.launch {
                delay(idleMs)
                idle(this@Held)
            }
        }

        private fun released(kind: OnDeviceSttException.Kind) = OnDeviceSttException(kind, "on-device model $packId was released")
    }

    companion object {
        const val IDLE_MS = 5 * 60_000L

        /** App 里共用的一份;`VexiaZovexApp.onTrimMemory` 内存紧张时调 [release]。 */
        val shared: OnDeviceEngines by lazy {
            OnDeviceEngines(OnDeviceBackends(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        }
    }
}
