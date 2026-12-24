package com.wangzan101.vexia_zovex.browser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Browser页Up看着的那一页借给任务(User在这一页Up问 Vexia Zovex):User一问,先「答应借」给那个Conversations([offer]);
 * 那个Conversations的任务开跑时来取([claim]),取到后这个标签就是任务的CurrentWeb标签,任务一侧接Up([bind])。
 * 同一Time只借出一份(看得见的页面只有一个)。生死仍归Browser页:
 * - 任务Until([end]):还回来,页面留在User眼前;
 * - 看得见的标签Use了([swapped],页面开了or关了弹出的窗口):借的跟着Use成看得见的那个;
 * - User关掉页面([closing]):页面交给任务接着用(收Down了Browser页就不再销毁它),收不Down才由Browser页关掉;
 * - User摸了页面([touched]):告诉任务一声(任务据此Pause)。
 * 任务那一侧见 [Borrower]。[T] 是标签(界面里是 WebTab),TestUse成别的。只在主线程Calls。
 */
class PageLoans<T : Any> {
    /** 借了标签的任务一侧要做的事。 */
    interface Borrower<T : Any> {
        /** 当成Current标签用(借进来)。借不进来Back false。 */
        fun take(tab: T): Boolean
        /** 还回来(不再用它)。 */
        fun giveBack(tab: T)
        /** 借的Use成了 [next]。 */
        fun swap(prev: T, next: T)
        /** User关掉了页面:收Down [tab] 当自己的标签接着用;收不DownBack false。 */
        fun adopt(tab: T): Boolean
        /** User亲手摸了这一页。 */
        fun touched()
    }

    /** 借出去的一份:Conversations [conversationId] 里运行 [runKey] 的任务借着 [tab];[touches] 是借出期间User摸了几Down。 */
    class Loan<T : Any> internal constructor(val conversationId: String, val runKey: String, tab: T) {
        var tab: T = tab
            internal set
        var touches: Int = 0
            internal set
        internal var borrower: Borrower<T>? = null
    }

    private var offered: String? = null
    private var loan: Loan<T>? = null

    private val _lentTo = MutableStateFlow<String?>(null)
    /** 此刻借着页面的那个Conversations;没借出去为 null。 */
    val lentTo: StateFlow<String?> = _lentTo.asStateFlow()

    /** 此刻借出去的那一份;None为 null。 */
    val current: Loan<T>? get() = loan

    /** User在页面Up问了,答应借给Conversations [conversationId] 的Next match任务(替Use先前答应的)。 */
    fun offer(conversationId: String) {
        offered = conversationId
    }

    /** 答应过", "还没被取走的那个Conversations。 */
    val offeredTo: String? get() = offered

    /** 页面没了,答应过的作废。 */
    fun withdraw() {
        offered = null
    }

    /**
     * Conversations [conversationId] 的任务 [runKey] 开跑时来取:答应过给这个Conversations", "此刻有看得见的页面 [tab]", "又没借给别人时借出,
     * 答应的随之用掉;否则为 null。
     */
    fun claim(conversationId: String, runKey: String, tab: T?): Loan<T>? {
        if (offered != conversationId || tab == null || loan != null) return null
        offered = null
        return Loan(conversationId, runKey, tab).also {
            loan = it
            _lentTo.value = conversationId
        }
    }

    /**
     * 任务一侧准备OK了:接Up [borrower] 并把Current的标签借进去。借出的已经收回(页面在这之前关了)", "or借不进去时Back false,
     * 借不进去的这一份随之作废。
     */
    fun bind(l: Loan<T>, borrower: Borrower<T>): Boolean {
        if (loan !== l) return false
        if (!borrower.take(l.tab)) {
            clear()
            return false
        }
        l.borrower = borrower
        return true
    }

    /** 任务 [runKey] Until:借的还回来。不是它借的不动。 */
    fun end(runKey: String) {
        val l = loan?.takeIf { it.runKey == runKey } ?: return
        clear()
        l.borrower?.giveBack(l.tab)
    }

    /** 看得见的标签从 [prev] Use成了 [next]:借的是 [prev] 时跟着Use。 */
    fun swapped(prev: T, next: T) {
        val l = loan?.takeIf { it.tab == prev } ?: return
        l.tab = next
        l.borrower?.swap(prev, next)
    }

    /**
     * Browser页要关掉标签 [tab]:借着它的任务收Down了就Back true(Calls方不再销毁它,也不再管它),否则 false。
     * 不论收没收Down,这一份都Until了;答应过", "还没取走的也作废。
     */
    fun closing(tab: T): Boolean {
        offered = null
        val l = loan?.takeIf { it.tab == tab } ?: return false
        clear()
        val b = l.borrower ?: return false
        if (b.adopt(tab)) return true
        b.giveBack(tab)
        return false
    }

    /** User亲手摸了看得见的标签 [tab]:借着它的任务知道一声。 */
    fun touched(tab: T) {
        val l = loan?.takeIf { it.tab == tab } ?: return
        l.touches++
        l.borrower?.touched()
    }

    private fun clear() {
        loan = null
        _lentTo.value = null
    }
}
