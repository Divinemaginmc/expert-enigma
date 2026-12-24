package com.wangzan101.vexia_zovex.core.safety.verify

import com.wangzan101.vexia_zovex.core.screen.observation.InputHints
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.observation.Place

/** Test用:按给的Reading the screen", "命令Output", "Tools事实依次记进一份账本(第几步按先后编号)。 */
fun ledgerOf(screens: List<String> = emptyList(), outputs: List<String> = emptyList(), facts: List<String> = emptyList()): EvidenceLedger =
    EvidenceLedger().also { l ->
        var step = 0
        screens.forEach { l.add(++step, ObsKind.Read, null, 0, it) }
        outputs.forEach { l.add(++step, ObsKind.Output, null, 0, it) }
        facts.forEach { l.add(++step, ObsKind.Fact, null, 0, it) }
    }

/** Test里写URLorPackage名当地方:http 开头的是Web,其余是 App。 */
fun placeOf(where: String?): Place? = where?.let { if (it.startsWith("http")) Place.page(it) else Place.app(it) }

/** Test用的简写:第 [step] 步在 [where] 读到 [text]。 */
fun EvidenceLedger.add(
    step: Int, kind: ObsKind, where: String?, atMs: Long, text: String,
    inputs: List<String>? = null, focused: String? = null, authored: String? = null, title: String? = null,
): Observation? = add(obs(step, kind, where, text, inputs, focused, authored, title), step, atMs)

/** Test用:一条观察。 */
fun obs(
    step: Int, kind: ObsKind, where: String?, text: String,
    inputs: List<String>? = null, focused: String? = null, authored: String? = null, title: String? = null,
) = Observation(kind, text, place = placeOf(where), title = title, authored = authored, inputs = inputs?.let { InputHints(it, focused) }, step = step)

/** Test用:再看一眼读到的Text(空串为什么也没读到)。 */
fun freshOf(text: String): List<Observation> = if (text.isEmpty()) emptyList() else listOf(Observation(ObsKind.Read, text, inputs = InputHints(emptyList())))
