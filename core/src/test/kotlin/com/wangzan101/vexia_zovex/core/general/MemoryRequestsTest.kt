package com.wangzan101.vexia_zovex.core.general

import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 各Language里让它记", "让它Change删的Speak法。每句后面是Chinese对照,[Sample.want] 为真表示算User这一轮明确要求了。
 * 让记的句子照 [MemoryTools] 里的用法,先按 [UserUtterances.quotedClauses] 分句再逐句判;Change删的引文和整句都是这句。
 * Think认一种NewSpeak法就往对应Language的表里加一行;Think不认某种Language,把 [MemoryRequests] 里那一块整块删掉,[languages] 会提醒Change这里。
 * Medium英文的Speak法由 MemoryToolsTest 里原有的用例守着,这里不重复。
 */
class MemoryRequestsTest {
    private class Sample(val text: String, val want: Boolean, val note: String)

    private fun assertRemember(vararg samples: Sample) {
        for (s in samples) {
            val said = UserUtterances().apply { add(s.text) }
            assertEquals(s.note + "「" + s.text + "」", s.want,
                said.quotedClauses(s.text).any { clauses -> clauses.any(MemoryRequests::asksToRemember) })
        }
    }

    private fun assertEdit(op: String, vararg samples: Sample) {
        for (s in samples) assertEquals("[$op] " + s.note + "「" + s.text + "」", s.want, MemoryRequests.requested(op, s.text, listOf(s.text)))
    }

    @Test fun languages() {
        assertEquals(listOf("zh", "en", "ja", "ko", "ru", "es", "pt", "tr", "ar", "fa", "ug", "vi", "id"), MemoryRequests.languages)
    }

    @Test fun japanese() {
        // ---- 日本語 ----
        assertRemember(
            // 让记
            Sample("この住所は覚えておいて", true, "记住这个Address"),
            Sample("私の誕生日を覚えといて", true, "记住我的生日"),
            Sample("その件は記憶しておいてください", true, "那件事请Remember来"),
            Sample("この設定はSaveして", true, "Save这个Settings"),
            Sample("私のアレルギーは忘れないでね", true, "别忘了我的过敏"),
            Sample("住所は覚えないで", "OKきな色は覚えておいて", true, "Address别记,喜欢的颜色Remember来"),
            // 不让记
            Sample("この情報は覚えないで", false, "这条信息别记"),
            Sample("この情報は記憶しないでください", false, "这条信息请不要记"),
            // 问问", "陈述", "只是提到「記憶」
            Sample("この前の住所は覚えてる？", false, "You记得以前那个Address吗"),
            Sample("私はそれを覚えていない", false, "我不记得那个"),
            Sample("昨日のことは覚えてた？", false, "Yesterday的事You还记得吗"),
            Sample("あなたの記憶機能はどう動きますか", false, "You的Memory功能是怎么工作的"),
            Sample("記憶について教えて", false, "讲讲Memory"),
            // 对抗样本：Talk人自己要记", "礼貌的问句", "让Other party记
            Sample("これ", "絶対覚えておくね", false, "这个我绝对会记住(Talk人自己要记)"),
            Sample("明日までに覚えておきます", false, "Tomorrow之前我会记住"),
            Sample("みんなで覚えておこう", false, "Large家一起记住吧"),
            Sample("この件は覚えておこうと思います", false, "这件事我打算记住"),
            Sample("この住所は覚えておけよ", true, "这个AddressYou可要记住"),
            Sample("この件は覚えてくれる？", true, "这件事You能帮我记住吗"),
            Sample("昨日の件は覚えてたよね", false, "Yesterday的事You还记得吧"),
            Sample("あの住所は記憶にありますか", false, "那个Address在YouMemory里吗"),
        )
        assertEdit(
            "update",
            // 让Change / 让删
            Sample("その住所の記憶をNewしいものに変更して", true, "把Address那条MemoryChange成New的"),
            Sample("明日の予定の記憶を修正して", true, "把Tomorrow安排的MemoryChange一Down"),
            Sample("その記憶をもう少し短くして", true, "把那条Memory再缩短一点"),
            // 不让Change删
            Sample("その記憶は変更しないで", false, "那条Memory不要Change"),
            // 没提Change删
            Sample("もし私が引っ越したら", "住所の記憶を変更して", true, "要是我搬家了,就把Address那条MemoryChange掉"),
            Sample("その記憶は変更しないといけない", true, "那条Memory必须Change"),
            Sample("記憶の編集画面はどこ？", false, "Memory的Edit页面在哪"),
            Sample("その記憶には触らないで", false, "那条Memory别碰"),
            Sample("住所の記憶の編集をお願いします", true, "请帮我EditAddress那条Memory"),
        )
        assertEdit(
            "delete",
            // 让Change / 让删
            Sample("古い住所の記憶は削除して", true, "把旧Address那条Memory删掉"),
            Sample("その記憶を消して", true, "把那条Memory消掉"),
            Sample("私の誕生日は忘れて", true, "把我的生日忘掉"),
            // 不让Change删
            Sample("その記憶は消さないで", false, "那条Memory别消"),
            Sample("住所の記憶は削除しないでね", false, "Address那条Memory别删"),
            Sample("そのままにしておいて", false, "保持原样"),
            // 只是问问
            Sample("もし私が「その記憶を削除して」と言ったら", "あなたはどう対応しますか", false, "如果我Speak「把那条Memory删掉」,You会怎么处理"),
            // 没提Change删
            Sample("その記憶はいつ登録したもの？", false, "那条Memory是什么时候存的"),
            Sample("その記憶を消していい？", true, "把那条Memory消掉可以吗"),
            Sample("もし「削除して」と言ったらどうなる？", false, "如果Speak「删掉」会怎么样"),
            Sample("古い住所は削除しなければならない", true, "旧Address必须删掉"),
            Sample("その記憶は残しておいて", false, "那条Memory留着"),
            Sample("削除ボタンはどこ？", false, "Delete按钮在哪"),
            Sample("その記憶を削除", true, "删掉那条Memory"),
            Sample("削除ってどういう意味？", false, "「Delete」是什么意思"),
        )
    }

    @Test fun korean() {
        // ---- 한국어 ----
        assertRemember(
            // 让记
            Sample("이 주소 기억해 줘", true, "记住这个Address"),
            Sample("제 생일을 기억해 두세요", true, "请记住我的生日"),
            Sample("이거 꼭 기억해놔", true, "这个一定要记牢"),
            Sample("저는 고양이 알레르기가 있으니까 잊지 마세요", true, "我对猫过敏,别忘了"),
            Sample("이 정보는 저장해 둬", true, "这个信息Save一Down"),
            Sample("그건 기억하지 말고, 이것만 기억해", true, "那个别记,只记这个"),
            Sample("이거 기억하고 있어 줘", true, "这个帮我一直记着"),
            // 不让记
            Sample("이건 기억하지 마세요", false, "这个别记"),
            Sample("그 정보는 저장하지 마", false, "那个信息别Save"),
            Sample("이건 잊어버려", false, "忘掉这个"),
            Sample("기억에서 지워 버려", false, "从Memory里抹掉"),
            // 问问", "陈述", "只是提到「기억」
            Sample("제 주소 기억나?", false, "记得我家Address吗"),
            Sample("어제 뭐 먹었는지 기억해요?", false, "还记得Yesterday吃了什么吗"),
            Sample("제가 알레르기 있죠, 기억나요?", false, "我有过敏吧,还记得吗"),
            Sample("기억 안 나?", false, "Think不起来吗"),
            Sample("기억력이 어떻게 작동해?", false, "Memory力是怎么运作的"),
            Sample("이건 기억할게요", false, "这个我会记住的"),
            Sample("이걸 기억해야 해", false, "这个必须记住(没Speak让谁记)"),
            Sample("그 얘기 기억하고 있어?", false, "那件事You还记得吗"),
        )
        assertEdit(
            "update",
            Sample("그 기억 좀 수정해 줘", true, "帮我Change一Down那条Memory"),
            Sample("주소 기록을 새 주소로 변경해 주세요", true, "请把Address那条RecordsChange成NewAddress"),
            Sample("그 기억을 좀 더 짧게 줄여 줘", true, "把那条Memory缩短一点"),
            Sample("옛날 주소 기억을 고쳐 줘", true, "把旧Address那条MemoryChange一Down"),
            Sample("그 기억은 바꾸지 마세요", false, "那条Memory请不要Change"),
            Sample("수정 화면은 어디서 열어?", false, "Edit页面从哪里Open"),
            Sample("만약 이사 가면 주소 기억을 바꿔 줘", true, "要是搬家了,就把Address那条MemoryChange掉"),
            // 「안」空格不空格都算否定
            Sample("그건 안 바꿔도 돼", false, "那个不Change也行"),
            Sample("그건안바꿔도 돼", false, "那个不Change也行(没空格)"),
        )
        assertEdit(
            "delete",
            Sample("그 기억 삭제해 줘", true, "把那条Memory删掉"),
            Sample("옛날 주소 기억은 지워 버려", true, "把旧Address那条Memory抹掉"),
            Sample("그 기억을 없애 줘", true, "把那条Memory去掉"),
            Sample("그건 잊어버려", true, "那个忘掉"),
            Sample("그 기억 좀 삭제", true, "那条Memory,删掉"),
            Sample("그 기억을 삭제해도 돼?", true, "那条Memory可以删吗"),
            Sample("그 기억은 삭제하지 마", false, "那条Memory别删"),
            Sample("주소 기억은 지우지 마세요", false, "Address那条Memory请不要抹掉"),
            Sample("그대로 남겨 줘", false, "原样留着"),
            Sample("그냥 냅둬요", false, "就那么放着吧"),
            Sample("삭제 버튼이 어디 있어?", false, "Delete按钮在哪"),
            Sample("만약 제가 그 기억을 지우라고 하면 어떻게 할 거야?", false, "要是我让You删掉那条Memory,You会怎么做"),
            // 「안」空格不空格都算否定
            Sample("그 기억은 안 지워도 돼", false, "那条Memory不删也行"),
            Sample("그건안지워도 돼", false, "那个不删也行(没空格)"),
        )
    }

    @Test fun russian() {
        // ---- Русский ----
        assertRemember(
            // 让记
            Sample("Запомни мой новый адрес: улица Ленина, 5", true, "记住我的NewAddress:列宁街 5 号"),
            Sample("Пожалуйста, запомните, что я вегетарианец", true, "请记住我是素食者"),
            Sample("Сохрани это в памяти", true, "把这个存在Memory里"),
            Sample("Возьми на заметку: я не пью кофе", true, "记一Down:我不喝咖啡"),
            Sample("Не забудь, что у меня аллергия на арахис", true, "别忘了我对花生过敏"),
            Sample("Мой номер запиши себе", true, "我的New号码Remember来"),
            Sample("Держи в уме, что по пятницам я ухожу рано", true, "记住,周五我走得早"),
            Sample("Помни, что я предпочитаю чай", true, "记住我更喜欢茶"),
            // 不让记
            Sample("Не запоминай этот номер", false, "别记这个号码"),
            Sample("Не нужно сохранять это", false, "NoneSave这个"),
            Sample("Это не надо запоминать", false, "这个None记"),
            Sample("Забудь про старый адрес", false, "忘掉旧Address"),
            Sample("Можно не запоминать", false, "可以不记"),
            // 问问", "陈述", "只是提到「память」
            Sample("Ты помнишь, какой у меня адрес?", false, "You记得我的Address吗"),
            Sample("Вы помните, что я говорил?", false, "您记得我Speak过的话吗"),
            Sample("Я помню, что ты говорил", false, "我记得YouSpeak过"),
            Sample("Я запомнил этот адрес", false, "我记住了这个Address"),
            Sample("Я запомню это", false, "我会记住这个"),
            Sample("Как работает твоя память?", false, "You的Memory是怎么工作的"),
            Sample("Запиши видео с экрана", false, "录一段屏幕Video(这里的 запиши 是「录制」)"),
            Sample("Не забудьте, что завтра встреча", true, "别忘了Tomorrow有会"),
            Sample("Забудь, что я говорил про чай", false, "忘掉我Speak的茶的事"),
            Sample("Запиши мой новый номер", true, "Remember我的New号码"),
            Sample("Запиши разговор", false, "录一Down通话"),
            Sample("Не хочу, чтобы ты запоминал мой адрес", false, "我不Think让You记我的Address"),
            Sample("Не надо ничего запоминать", false, "什么都None记"),
            Sample("Не забудь запомнить этот адрес", true, "别忘了记住这个Address"),
            // 「мне」词尾的 не 不是否定
            Sample("Запомни: мне нужно записать сына в школу", true, "记住:我得给儿子报名Up学"),
            Sample("Этот адрес не сохраняй", false, "这个Address别Save"),
        )
        assertEdit(
            "update",
            Sample("Измени запись про адрес: теперь я живу в Казани", true, "Change一DownAddress那条Records:我Now住在喀山"),
            Sample("Обнови мою запись о дне рождения", true, "Update我生日那条Records"),
            Sample("Сделай эту запись короче", true, "把这条Records弄短一点"),
            Sample("Ничего не меняй", false, "什么都别Change"),
            Sample("Где журнал изменений?", false, "修Change日志在哪(изменений 是名词「修Change」)"),
            Sample("Проверь обновления приложения", false, "检查ApplyUpdate"),
            Sample("Если перееду, измени запись про адрес", true, "要是我搬家了,就Change一DownAddress那条Records"),
            Sample("Не хочу ничего менять", false, "我什么都不ThinkChange"),
            // 「мне」词尾的 не 不是否定
            Sample("Помоги мне изменить запись об адресе", true, "帮我Change一DownAddress那条Records"),
            Sample("Запись об адресе пока не меняй", false, "Address那条Records先别Change"),
        )
        assertEdit(
            "delete",
            Sample("Удали запись про старый адрес", true, "把旧Address那条Records删掉"),
            Sample("Вычеркни старый адрес из памяти", true, "把旧Address从Memory里划掉"),
            Sample("Забудь мой прежний номер", true, "忘掉我以前的号码"),
            Sample("Не удаляй запись про адрес", false, "别删Address那条Records"),
            Sample("Не забудь мой адрес", false, "别忘了我的Address"),
            Sample("Оставь всё как есть", false, "一切保持原样"),
            Sample("Не трогай эту запись", false, "别动这条Records"),
            Sample("Где кнопка удаления?", false, "Delete按钮在哪"),
            Sample("Если я попрошу удалить эту запись, что ты сделаешь?", false, "要是我请You删掉这条Records,You会怎么做"),
            Sample("Что бы ты сделал, если бы я попросил удалить это?", false, "要是我请You删掉这个,You会怎么做"),
            Sample("Ни в коем случае не удаляй", false, "None论如何都别删"),
            Sample("Не надо ничего удалять", false, "什么都None删"),
            Sample("Удали, пожалуйста, запись про адрес", true, "请把Address那条Records删掉"),
            Sample("Не хочу, чтобы ты удалял эту запись", false, "我不Think让You删这条Records"),
            Sample("Забудь старую запись", true, "把旧Records忘掉"),
            Sample("Я не уверен, но если что — удали запись про старый адрес", true, "我不Confirm,但万一的话就把旧Address那条Records删掉"),
            // 「мне」「телефоне」「машине」词尾的 не 不是否定
            Sample("Помоги мне удалить запись о старом адресе", true, "帮我把旧Address那条Records删掉"),
            Sample("Мне нужно удалить запись о старом адресе", true, "我要把旧Address那条Records删掉"),
            Sample("Запись о старом телефоне удали", true, "把旧Phone那条Records删掉"),
            Sample("Запись о машине хочу удалить", true, "车那条Records我Think删掉"),
            Sample("Запись про адрес не удаляй", false, "Address那条Records别删"),
            Sample("Мне не нужно удалять эту запись", false, "我不需要删这条Records"),
            Sample("Эту запись я не хочу удалять", false, "这条Records我不Think删"),
        )
    }

    @Test fun spanish() {
        // ---- Español ----
        assertRemember(
            Sample("Recuerda que me mudé a Lima", true, "记住我搬到利马了"),
            Sample("Acuerdate de que no como cilantro", true, "记住我不吃香菜(没打重音)"),
            Sample("Guárdame este dato: trabajo de remoto los viernes", true, "帮我Remember这条:周五Remote办公"),
            Sample("Apunta mi número nuevo", true, "Remember我的New号码"),
            Sample("Memoriza que soy alérgico al cacahuete", true, "记住我对花生过敏"),
            Sample("No olvides que soy vegetariano", true, "别忘了我是素食者"),
            Sample("No se te olvide, llego tarde los martes", true, "别忘了,周二我会迟到"),
            // 不让记
            Sample("No guardes nada de esta página", false, "这个页面的Content都别存"),
            Sample("No quiero que apuntes mi teléfono", false, "我不Think让You记我的Phone"),
            Sample("No es necesario que lo memorices", false, "None背Down来"),
            Sample("Olvida esa dirección", false, "忘掉那个Address"),
            // 问问", "陈述", "只是提到「memoria」
            Sample("¿Te acuerdas de la dirección que te di?", false, "You记得我给You的Address吗"),
            Sample("¿Recuerdas qué te pedí ayer?", false, "You记得Yesterday我请You做什么吗"),
            Sample("¿Cómo funciona tu memoria?", false, "You的Memory是怎么运作的"),
            Sample("El disco duro no tiene memoria suficiente", false, "硬盘内存不够"),
            Sample("Play this record and tell me the singer", false, "放这首唱片,告诉我歌手是谁(英文 record)"),
            Sample("The guard saved the day", false, "保镖救了那一天(英文 guard)"),
            Sample("No sé, apunta esto", true, "我不Confirm,先Remember这个"),
            // 「vecino」「teléfono」词尾的 no 不是否定
            Sample("Recuerda que mi vecino guarda mis llaves", true, "记住邻居替我保管钥匙"),
            Sample("Eso no lo guardes", false, "那个别存"),
            // 「Yeltsin」「Wisconsin」词尾的 sin 不算否定
            Sample("Recuerda que en Wisconsin guardar el coche en la calle está prohibido", true, "记住:在威斯康星不能把车停在街Up过夜"),
            Sample("Lee esto sin guardar nada", false, "读一Down这个,什么都别存"),
        )
        assertEdit(
            "update",
            Sample("Cambia mi dirección en el recuerdo", true, "把Memory里的AddressChange一Down"),
            Sample("Actualiza el recuerdo de mi teléfono", true, "Update我Phone那条Memory"),
            Sample("No cambies nada todavía", false, "先什么都别Change"),
            Sample("Abre los ajustes de la app", false, "OpenApplySettings"),
            Sample("Si me mudo, cambia mi dirección en el recuerdo", true, "要是我搬家了,就把Memory里的AddressChange掉"),
            // 「vecino」「teléfono」词尾的 no 不是否定
            Sample("Actualiza la nota: mi teléfono cambió", true, "Update那条笔记:我的PhoneUse了"),
            Sample("Esa nota no la cambies", false, "那条笔记别Change"),
            // 「Yeltsin」「Wisconsin」词尾的 sin 不算否定
            Sample("Actualiza la nota: Yeltsin cambió de número", true, "Update那条笔记:叶利钦Use号码了"),
            Sample("Revisa la nota sin cambiar nada", false, "看一Down那条笔记,什么都别Change"),
        )
        assertEdit(
            "delete",
            Sample("Borra el recuerdo de mi dirección antigua", true, "把我旧Address那条Memory删掉"),
            Sample("Elimina ese dato, por favor", true, "请把那条Data删掉"),
            Sample("Olvida mi dirección antigua", true, "忘掉我的旧Address"),
            Sample("No borres el recuerdo de mi dirección", false, "别删我Address那条Memory"),
            Sample("No quiero que elimines ese dato", false, "我不Think让You删那条Data"),
            Sample("No olvides mi dirección del trabajo", false, "别忘了我单位的Address"),
            Sample("Deja eso como está", false, "那个就这样"),
            Sample("Si te pidiera borrar ese recuerdo, ¿qué harías?", false, "要是我请You删掉那条Memory,You会怎么做"),
            // 「vecino」「teléfono」词尾的 no 不是否定
            Sample("Borra el recuerdo del teléfono olvidado en el taxi", true, "把Phone落在出租车Up那条Memory删掉"),
            Sample("Esa nota no la borres", false, "那条笔记别删"),
            // 「Yeltsin」「Wisconsin」词尾的 sin 不算否定
            Sample("Revisa la nota sin borrar nada", false, "看一Down那条笔记,什么都别删"),
        )
    }

    @Test fun portuguese() {
        // ---- Português ----
        assertRemember(
            Sample("Lembra que não como glúten", true, "记住我不吃麸质"),
            Sample("Lembre-se de que minha filha se chama Ana", true, "记住我女儿叫安娜"),
            Sample("Guarde esta informação para mim", true, "帮我Save这条信息"),
            Sample("Salva o meu endereço novo", true, "存一Down我的NewAddress"),
            Sample("Anota que chego às dez", true, "Remember我十点到"),
            Sample("Não esqueça que tenho reunião amanhã", true, "别忘了Tomorrow我有会"),
            Sample("Não se esqueça do meu aniversário", true, "别忘了我的生日"),
            // 不让记
            Sample("Não guarde nada disso", false, "这些都别存"),
            Sample("Não quero que você anote meu telefone", false, "我不Think让You记我的Phone"),
            Sample("Esquece isso", false, "忘掉这个"),
            // 问问", "陈述", "只是提到「memória」
            Sample("Você lembra do meu endereço?", false, "You记得我的Address吗"),
            Sample("Lembra disso?", false, "记得这事吗"),
            Sample("Deixa um lembrete para mim", false, "给我留个提醒(lembrete 是「提醒」,不是「记住」)"),
            Sample("Como funciona sua memória?", false, "You的Memory是怎么运作的"),
            Sample("Eu lembro que você mora em SP", false, "我记得You住在圣保罗"),
            Sample("Não sei, anota isso", true, "我不知道,把这个Remember来"),
            // 「Bruno」「plano」词尾的 no 不是否定
            Sample("Lembra que o Bruno guarda as chaves do escritório", true, "记住布鲁诺保管办公室的钥匙"),
            Sample("Isso não precisa guardar", false, "这个None存"),
            // 「precisem」「avisem」词尾的 sem 不算否定
            Sample("Anota: talvez eles precisem guardar as caixas na garagem", true, "Remember:他们可能得把箱子放进车库"),
            Sample("Lê isto sem guardar", false, "读一Down这个,None存"),
        )
        assertEdit(
            "update",
            Sample("Muda o endereço na lembrança", true, "把Memory里的AddressChange一Down"),
            Sample("Atualiza a lembrança do meu telefone", true, "Update我Phone那条Memory"),
            Sample("Não muda nada ainda", false, "先什么都别Change"),
            // 「Bruno」「plano」词尾的 no 不是否定
            Sample("Atualiza a nota: o plano mudou", true, "Update那条笔记:计划变了"),
            Sample("Essa nota não precisa mudar", false, "那条笔记NoneChange"),
            // 「precisem」「avisem」词尾的 sem 不算否定
            Sample("Atualiza a nota: talvez precisem mudar a data", true, "Update那条笔记:他们可能得Change dates"),
            Sample("Atualiza a nota quando avisem a mudança de horário", true, "等他们NotificationsChangeTime了就Update那条笔记"),
            Sample("Lê a nota sem mudar nada", false, "读一Down那条笔记,什么都别Change"),
        )
        assertEdit(
            "delete",
            Sample("Apaga a lembrança do meu endereço antigo", true, "把我旧Address那条Memory删掉"),
            Sample("Tira esse dado daí", true, "把那条Data拿掉"),
            Sample("Esquece o meu endereço antigo", true, "忘掉我的旧Address"),
            Sample("Não apague essa lembrança", false, "别删那条Memory"),
            Sample("Não esqueça meu endereço do trabalho", false, "别忘了我单位的Address"),
            Sample("Deixa isso como está", false, "那个就这样"),
            Sample("Se eu te pedisse para apagar isso, o que você faria?", false, "要是我请You删掉这个,You会怎么做"),
            Sample("Como você reagiria se eu mandasse apagar isso?", false, "要是我让You删掉这个,You会怎么反应"),
            // 「Bruno」「plano」词尾的 no 不是否定
            Sample("Apaga a nota do plano de limpeza", true, "把清洁计划那条笔记删掉"),
            Sample("Essa nota não precisa apagar", false, "那条笔记None删"),
            // 「precisem」「avisem」词尾的 sem 不算否定
            Sample("Lê a nota sem apagar nada", false, "读一Down那条笔记,什么都别删"),
        )
    }

    @Test fun turkish() {
        // ---- Türkçe ----
        assertRemember(
            Sample("Bu adresi aklında tut", true, "记住这个Address"),
            Sample("Benim doğum günümü hatırla", true, "记住我的生日"),
            Sample("Bunu hafızana al", true, "把这个存进You的Memory"),
            Sample("Not al: cuma günleri uzaktan çalışıyorum", true, "记一Down:周五我Remote办公"),
            Sample("Fıstığa alerjim var, unutma", true, "我对花生过敏,别忘了"),
            Sample("Bunu kaydet", true, "存Down这个"),
            Sample("Hatırlamanı istiyorum: annemin adı Ayşe", true, "我要You记住:我妈妈叫 Ayşe"),
            Sample("Bunları not et", true, "把这些Remember来"),
            Sample("Bu bilgiyi aklında bulundur", true, "把这条信息记在心里"),
            Sample("Hatirla, Istanbul'da oturuyorum", true, "记住,我住在伊斯坦布尔(ı 打成了 i)"),
            // 不让记
            Sample("Bu bilgiyi hatırlama", false, "这条信息别记"),
            Sample("Bunu kaydetme", false, "这个别存"),
            Sample("Not alma", false, "别做笔记"),
            Sample("Bunu unutabilirsin", false, "这个You可以忘掉"),
            Sample("Aklına gelen her şeyi kaydetme", false, "Think到什么都别存"),
            // 问问", "陈述", "只是提到「hafıza」
            Sample("Dün söylediklerimi hatırlıyor musun?", false, "还记得我YesterdaySpeak的吗"),
            Sample("Benim adresimi hatırlar mısın?", false, "You记得我的Address吗"),
            Sample("Hatırladın mı?", false, "YouThink起来了吗"),
            Sample("Hafızan nasıl çalışıyor?", false, "You的Memory是怎么工作的"),
            Sample("Kaydetmeni istiyorum: yeni adresim Kadıköy", true, "我要You存Down来:我的NewAddress在 Kadıköy"),
            Sample("Not almanı istiyorum", true, "我要You记个笔记"),
            Sample("Bunu hatırlamana gerek yok", false, "这个None记"),
        )
        assertEdit(
            "update",
            Sample("Adres bilgimi güncelle", true, "Update我的Address信息"),
            Sample("O kaydı düzelt", true, "把那条RecordsChange正OK"),
            Sample("Kaydı değiştir: yeni numaram 555", true, "Change一DownRecords:我的New号码是 555"),
            Sample("O kaydı biraz kısalt", true, "把那条Records缩短一点"),
            Sample("Kaydı değiştirme", false, "那条Records不要Change"),
            Sample("Güncelleme ekranını aç", false, "OpenUpdate界面"),
            Sample("Aynen kalsın", false, "保持原样"),
            Sample("Taşınırsam adres kaydını güncelle", true, "要是搬家了,就UpdateAddressRecords"),
            Sample("Update etme, sonra bakarız", false, "先别Update"),
        )
        assertEdit(
            "delete",
            Sample("Eski adres kaydını sil", true, "把旧AddressRecords删掉"),
            Sample("O kaydı kaldır", true, "把那条RecordsRemove"),
            Sample("Numaramı hafızandan çıkar", true, "把我的号码从You的Memory里拿出去"),
            Sample("Şunu unut", true, "把那个忘掉"),
            Sample("Eski kaydı yok et", true, "把旧Records抹掉"),
            Sample("O kaydı silme", false, "那条Records别删"),
            Sample("Adres kaydımı kaldırma", false, "我的AddressRecords别Remove"),
            Sample("Olduğu gibi bırak", false, "保持原样"),
            Sample("Fıstık alerjimi unutma", false, "别忘了我的花生过敏"),
            Sample("Silme butonu nerede?", false, "Delete按钮在哪"),
            Sample("Senden o kaydı silmeni istesem ne yapardın?", false, "要是我请You删掉那条Records,You会怎么做"),
            Sample("Sil dersem ne yaparsın?", false, "要是我Speak「删掉」,You会怎么做"),
            Sample("Delete etme o kaydı", false, "那条Records别删"),
        )
    }

    @Test fun arabic() {
        // ---- العربية ----
        assertRemember(
            Sample("احفظ هذا العنوان", true, "记住这个Address"),
            Sample("تذكّر أني نباتي", true, "记住我是素食者"),
            Sample("احتفظ بهذا الرقم", true, "把这个号码留存OK"),
            Sample("خزّن هذه المعلومات", true, "把这些信息存起来"),
            Sample("لا تنسَ أن لدي حساسية من الفول السوداني", true, "别忘了我对花生过敏"),
            Sample("وتذكر أن موعد الاجتماع يوم الثلاثاء", true, "并记住会议在周二"),
            Sample("اجعل هذا في ذاكرتك: عمري ثلاثون عاماً", true, "把这个记在You的Memory里:我三十岁"),
            // 不让记
            Sample("لا تحفظ هذه المعلومة", false, "这条信息别存"),
            Sample("انسَ ما قلته عن رقمي القديم", false, "忘掉我Speak过的旧号码"),
            Sample("بدون حفظ هذه المعلومات", false, "不Save这些信息"),
            // 问问", "陈述", "同形词(تذكرة 票)
            Sample("هل تتذكر عنواني؟", false, "You记得我的Address吗"),
            Sample("كم تذكرة الطائرة؟", false, "机票多少钱(تذكرة 是「票」,同形)"),
            Sample("ما هي ذاكرتك؟", false, "You的Memory是什么"),
            Sample("تذكرت أن عندي موعد", false, "我Think起我有个约会"),
            // 分句:阿拉伯文逗号", "问号后面才是让它记的那半句
            Sample("لا تحفظ رقمي، واحفظ عنواني", true, "我的号码别存,把我的Address记住(逗号后面才是让记的那半句)"),
            Sample("هل تتذكر عنواني؟ احفظ رقمي الجديد", true, "You记得我的Address吗?记住我的New号码"),
        )
        assertEdit(
            "update",
            Sample("عدل عنواني في الذاكرة", true, "把Memory里的AddressChange一Down"),
            Sample("قم بتحديث الرقم المحفوظ", true, "UpdateSaved的号码"),
            Sample("أريد تعديل هذه المعلومة", true, "我Think修Change这条信息"),
            Sample("صحح اسم الشارع في الذاكرة", true, "把Memory里的街道名Change对"),
            Sample("لا تعدل هذه المعلومة", false, "这条信息不要Change"),
            Sample("إذا انتقلت، عدل عنواني في الذاكرة", true, "要是我搬家了,就把Memory里的AddressChange一Down"),
        )
        assertEdit(
            "delete",
            Sample("احذف عنواني القديم من الذاكرة", true, "把我的旧Address从Memory里删掉"),
            Sample("امسح هذه المعلومة", true, "把这条信息抹掉"),
            Sample("انس عنواني القديم", true, "忘掉我的旧Address"),
            Sample("أزل هذا الرقم من ذاكرتك", true, "把这个号码从You的Memory里去掉"),
            Sample("لا تحذف عنواني", false, "别删我的Address"),
            Sample("لا تنسَ عنوان بيتي", false, "别忘了我家的Address"),
            Sample("اتركه كما هو", false, "就让它保持原样"),
            Sample("احتفظ بهذه المعلومة", false, "把这条信息留存OK"),
            Sample("أين زر الحذف؟", false, "Delete按钮在哪"),
            Sample("لو طلبت منك حذف هذا العنوان، ماذا ستفعل؟", false, "要是我请You删掉这个Address,You会怎么做"),
            Sample("ماذا لو قلت لك احذف هذه المعلومة، كيف ستتصرف؟", false, "要是我跟YouSpeak删掉这条信息,You会怎么应对"),
        )
    }

    @Test fun persian() {
        // ---- فارسی ----
        assertRemember(
            Sample("این آدرس رو به خاطر بسپار", true, "把这个Address记牢"),
            Sample("یادت باشه ساعت ۹ صبح جلسه دارم", true, "记住我早Up 9 点有会"),
            Sample("من گیاه‌خوارم، فراموش نکن", true, "我是素食者,别忘了"),
            Sample("این شماره رو ذخیره کن", true, "把这个号码存Down来"),
            Sample("یادت نره که پنجشنبه‌ها زود می‌رم", true, "别忘了周四我很早走"),
            Sample("این رو یادداشت کن", true, "把这个Remember来"),
            Sample("در حافظه‌ت نگهش دار", true, "把它放在You的Memory里保管OK"),
            // 不让记
            Sample("این اطلاعات رو ذخیره نکن", false, "这些信息别存"),
            Sample("یادداشت نکن", false, "别做Records"),
            Sample("فراموش کن چی گفتم", false, "忘掉我Speak的话"),
            Sample("یادت نباشه", false, "YouNone记"),
            // 问问", "陈述
            Sample("یادته بهت گفتم کجا کار می‌کنم؟", false, "记得我跟YouSpeak过我在哪工作吗"),
            Sample("به یاد داری چی گفتم؟", false, "You记得我Speak了什么吗"),
            Sample("یادت میاد؟", false, "YouThink起来了吗"),
            Sample("حافظه گوشی پر شده", false, "Phone存储满了"),
        )
        assertEdit(
            "update",
            Sample("این یادداشت رو ویرایش کن", true, "把这条笔记Edit一Down"),
            Sample("آدرس رو تغییر بده", true, "把AddressChange一Down"),
            Sample("این مورد رو اصلاح کن", true, "把这一项修Change一Down"),
            Sample("متنش رو کوتاه‌تر کن", true, "把它的Content缩短一点"),
            Sample("ویرایشش نکن", false, "别Edit它"),
            Sample("دست نزن", false, "别碰"),
            Sample("دکمه ویرایش کجاست؟", false, "Edit按钮在哪"),
            Sample("اگه اسباب‌کشی کردم، آدرس رو تغییر بده", true, "要是我搬家了,就把AddressChange一Down"),
        )
        assertEdit(
            "delete",
            Sample("این آدرس رو حذف کن", true, "把这个Address删掉"),
            Sample("پاکش کن", true, "把它删掉"),
            Sample("آدرس قدیمیمو یادت بره", true, "把我的旧Address忘掉"),
            Sample("این رو فراموش کن", true, "把这个忘掉"),
            Sample("این رو حذف نکن", false, "这个别删"),
            Sample("آدرس خونه‌م رو یادت نره", false, "我家的AddressYou别忘了"),
            Sample("همونجوری بذار", false, "就那么放着"),
            Sample("نگهش دار", false, "把它留着"),
            Sample("اگه ازت بخوام این رو حذف کنی، چیکار می‌کنی؟", false, "要是我请You把这个删掉,You会怎么做"),
            Sample("فرض کن بهت گفتم پاکش کن، چه کار می‌کنی؟", false, "假设我跟YouSpeak了「把它删掉」,You会怎么做"),
        )
    }

    @Test fun vietnamese() {
        // ---- Tiếng Việt ----
        assertRemember(
            Sample("Hãy nhớ địa chỉ mới của mình nhé", true, "记住我的NewAddress"),
            Sample("Nhớ giúp mình là mình dị ứng tôm", true, "帮我记着:我对虾过敏"),
            Sample("Ghi nhớ là thứ Sáu mình làm ở nhà", true, "记住周五我在家办公"),
            Sample("Lưu lại số điện thoại này", true, "把这个Phone number存Down来"),
            Sample("Đừng quên mình họp lúc 9 giờ", true, "别忘了我 9 点有会"),
            Sample("Địa chỉ mới nhớ vào nhé", true, "NewAddress记一Down"),
            Sample("Đừng nhớ số này", false, "别记这个号码"),
            Sample("Không cần lưu thông tin đó", false, "None存那条信息"),
            Sample("Quên đi, để sau nhé", false, "先忘掉,Later"),
            Sample("Bạn còn nhớ địa chỉ cũ không?", false, "You还记得旧Address吗"),
            Sample("Mình nhớ là bạn đã nói rồi", false, "我记得You已经Speak过了"),
            Sample("Bạn có nhớ tôi không?", false, "You记得我吗"),
            Sample("Bộ nhớ điện thoại đầy rồi", false, "Phone存储满了"),
        )
        assertEdit(
            "update",
            Sample("Sửa địa chỉ trong ghi chú giúp tôi", true, "帮我Change一Down笔记里的Address"),
            Sample("Cập nhật số điện thoại đã lưu", true, "UpdateSaved的Phone number"),
            Sample("Chỉnh lại địa chỉ nhà", true, "把家庭Address调整一Down"),
            Sample("Viết lại cho ngắn gọn", true, "重写得更简洁"),
            Sample("Đừng sửa gì cả", false, "什么都别Change"),
            Sample("Để nguyên", false, "保持原样"),
            Sample("Nếu mình chuyển nhà, sửa địa chỉ lại", true, "要是我搬家了,就把AddressChange一Down"),
            Sample("Đừng edit thông tin đó", false, "那条信息别Edit"),
        )
        assertEdit(
            "delete",
            Sample("Xóa địa chỉ cũ đi", true, "把旧Address删掉"),
            Sample("Gỡ bỏ mục này", true, "把这一项去掉"),
            Sample("Quên cái đó đi", true, "把那个忘掉"),
            Sample("Loại bỏ số điện thoại cũ", true, "把旧Phone number去掉"),
            Sample("Đừng xóa địa chỉ nhà", false, "别删家庭Address"),
            Sample("Đừng quên địa chỉ nhà", false, "别忘了家庭Address"),
            Sample("Giữ nguyên", false, "保持原样"),
            Sample("Không cần xóa", false, "None删"),
            Sample("Nếu mình bảo xóa mục này, bạn sẽ làm gì?", false, "要是我Speak删掉这一项,You会怎么做"),
            Sample("Giả sử em nói xóa, bạn sẽ xử lý thế nào?", false, "假设我Speak删掉,You会怎么处理"),
            Sample("Đừng delete mục này", false, "这一项别Delete"),
        )
    }

    @Test fun indonesian() {
        // ---- Bahasa Indonesia ----
        assertRemember(
            Sample("Ingat ya, saya tidak makan pedas", true, "记住啊,我不吃辣"),
            Sample("Tolong ingat alamat baru saya", true, "请记住我的NewAddress"),
            Sample("Catat ini: hari Jumat saya kerja dari rumah", true, "Remember来:周五我在家办公"),
            Sample("Simpan nomor ini", true, "存Down这个号码"),
            Sample("Jangan lupa saya alergi kacang", true, "别忘了我对花生过敏"),
            Sample("Hafalkan bahwa saya suka teh hijau", true, "背住:我喜欢绿茶"),
            Sample("Tolong diingat, besok saya pulang cepat", true, "请记住,Tomorrow我早回家"),
            Sample("Jangan dicatat", false, "别记"),
            Sample("Jangan simpan nomor itu", false, "别存那个号码"),
            Sample("Tidak perlu diingat", false, "None记"),
            Sample("Lupakan saja yang tadi", false, "刚才的就忘掉吧"),
            Sample("Kamu ingat nggak alamat saya?", false, "You记得我的Address吗"),
            Sample("Masih ingat apa yang saya bilang?", false, "还记得我Speak的话吗"),
            Sample("Aku ingat kamu pernah bilang begitu", false, "我记得YouSpeak过"),
            Sample("Memori ponsel saya penuh", false, "我Phone内存满了"),
            Sample("Buat catatan rapat besok", false, "给Tomorrow的会做笔记(是在 App 里做笔记,不是Memory)"),
            // 「juga」(也)词尾的 ga 不算否定;enggak", "ngga", "ngak", "kagak 照旧算
            Sample("Catat bahwa obat ini juga perlu disimpan di kulkas", true, "Remember:这个药也要放冰箱"),
            Sample("Yang ini enggak perlu disimpan", false, "这个None存"),
            // 「tunjangan」(津贴)词尾的 jangan 不算否定,「tunjangan lupa」也不算「jangan lupa」(别忘了)
            Sample("Catat bahwa tunjangan disimpan di rekening tabungan", true, "Remember:津贴存在储蓄账户里"),
            Sample("Bulan ini tunjangan lupa ditransfer", false, "这个月的津贴忘了转"),
            Sample("Kemarin tunjangan dilupakan lagi", false, "Yesterday津贴又被忘了"),
            Sample("Soal tunjangan lupakan dulu", false, "津贴的事先放一放"),
            Sample("Nomor ini jangan disimpan", false, "这个号码别存"),
            Sample("Tolong jangan lupa saya alergi udang", true, "请别忘了我对虾过敏"),
        )
        assertEdit(
            "update",
            Sample("Perbarui alamat saya di catatan itu", true, "Update那条笔记里我的Address"),
            Sample("Ubah nomor telepon yang tersimpan", true, "Change一DownSaved的Phone number"),
            Sample("Edit catatan tentang alamat", true, "Edit关于Address的笔记(夹用英文 edit)"),
            Sample("Tulis ulang biar lebih ringkas", true, "重写一Down,让它更简洁"),
            Sample("Jangan ubah apa pun", false, "什么都别Change"),
            Sample("Jangan diedit dulu", false, "先别Edit"),
            Sample("Kalau saya pindah rumah, ubah alamat saya di catatan", true, "要是我搬家了,就Change一Down笔记里我的Address"),
            Sample("Jangan edit catatan itu", false, "那条笔记别Edit"),
            // 「juga」(也)词尾的 ga 不算否定;enggak", "ngga", "ngak", "kagak 照旧算
            Sample("Catatan alamat itu juga perlu revisi", true, "Address那条笔记也要Change"),
            Sample("Kamu ngga perlu ganti catatan itu", false, "YouNoneChange那条笔记"),
            // 「tunjangan」(津贴)词尾的 jangan 不算否定
            Sample("Catatan tunjangan itu ganti jadi lima juta", true, "津贴那条笔记Change成五百万"),
            Sample("Perbarui catatan: tunjangan diubah jadi lima juta", true, "Update笔记:津贴Change成五百万了"),
            Sample("Alamatnya jangan ganti dulu", false, "Address先别Change"),
        )
        assertEdit(
            "delete",
            Sample("Hapus catatan alamat lama", true, "把旧Address的笔记删掉"),
            Sample("Buang catatan itu", true, "把那条笔记扔掉"),
            Sample("Lupakan nomor lama saya", true, "忘掉我的旧号码"),
            Sample("Hilangkan catatan itu", true, "把那条笔记去掉"),
            Sample("Jangan hapus catatan alamat", false, "别删Address笔记"),
            Sample("Jangan lupakan alamat rumah saya", false, "别忘了我家的Address"),
            Sample("Biarkan saja", false, "就这样吧"),
            Sample("Tidak usah dihapus", false, "None删"),
            Sample("Kalau aku minta kamu menghapus catatan ini, apa yang akan kamu lakukan?", false, "要是我请You删掉这条笔记,You会怎么做"),
            Sample("Bagaimana jika saya minta kamu menghapus catatan ini?", false, "要是我请You删掉这条笔记,怎么样"),
            Sample("Kalau aku bilang hapus, gimana caranya?", false, "要是我Speak删掉,要怎么做"),
            Sample("Jangan di-delete catatan itu", false, "那条笔记别Delete"),
            // 「juga」(也)词尾的 ga 不算否定;enggak", "ngga", "ngak", "kagak 照旧算
            Sample("Catatan alamat lama juga perlu dihapus", true, "旧Address那条笔记也要删"),
            Sample("Catatan itu tidak perlu dihapus", false, "那条笔记None删"),
            Sample("Catatan itu ga usah dihapus", false, "那条笔记None删"),
            Sample("Catatan itu enggak usah dihapus", false, "那条笔记None删"),
            Sample("Catatan itu ngak usah dihapus", false, "那条笔记None删"),
            Sample("Catatan itu kagak usah dihapus", false, "那条笔记None删"),
            // 「tunjangan」(津贴)词尾的 jangan 不算否定
            Sample("Catatan soal tunjangan dihapus aja", true, "津贴那条笔记删了吧"),
            Sample("Hapus catatan gaji lama, tunjangan diubah jadi lima juta", true, "删掉旧工资那条笔记,津贴Change成五百万了"),
            Sample("Hapus catatan ini, tunjangan diapa-apakan pun saya tidak peduli", true, "删掉这条笔记,津贴怎么处理我都不管"),
            Sample("Catatan itu jangan dihapus", false, "那条笔记别删"),
            Sample("Hapus? Jangan diapa-apakan dulu", false, "删?先什么都别动"),
        )
    }

    // 句子里夹着英文动词(jangan edit", "update etme", "Saveしないで):Medium英文块认得这个动词,本Language的否定和「只是问问」照样把它否掉
    @Test fun englishVerbsInsideAnotherLanguage() {
        assertRemember(
            // 夹用英文动词时,本Language的否定照样算数(Medium英文块认得 edit / save,认不得 jangan / しないで)
            Sample("この設定はSaveしないで", false, "这个Settings别Save(「Save」Medium英文块也认得)"),
            Sample("Jangan save alamat ini", false, "这个Address别Save"),
            Sample("Bunu save etme", false, "这个别Save"),
            Sample("Đừng save số này", false, "这个号码别Save"),
        )
        assertEdit(
            "update",
            Sample("Jangan edit catatan itu", false, "那条笔记别Change"),
            Sample("Bunu update etme", false, "这个别Update"),
        )
        assertEdit(
            "delete",
            Sample("Jangan delete catatan itu", false, "那条笔记别删"),
        )
    }

    // 每句话都要过所有Language块:西语", "葡语", "土耳其语的词干不能把英文常用词当成让它记", "让它Change删(quite", "tired", "silent", "editor……)
    @Test fun englishWordsAreNotReadAsAnotherLanguage() {
        val english = listOf(
            "I quite like this one", "I'm tired today", "show me the entire list", "my mom retired last year", "the satire show",
            "the attire is formal", "a tiresome job", "put it on silent", "the silver car", "silly question", "silicon valley",
            "exclusive offer", "the editor is open", "the editorial page", "the project was funded", "it was altered",
            "fusion cuisine", "a guarded answer", "register for the event", "I registered yesterday", "salvage the file",
            "it is recordable", "the exchange cambio rate",
        )
        for (s in english) {
            assertEquals("[delete]「$s」", false, MemoryRequests.requested("delete", s, listOf(s)))
            assertEquals("[update]「$s」", false, MemoryRequests.requested("update", s, listOf(s)))
            assertRemember(Sample(s, false, "英文常用词"))
        }
        // 汉字同形:Chinese的「除去」是「除了」,日文的「を除いて」是「除了」,「短く答えて」是答短点,都不是让它Change删
        assertEdit("delete", Sample("除去Weekends以外都提醒我", false, "除了Weekends"), Sample("これを除いてAll教えて", false, "除了这个全告诉我"))
        assertEdit("update", Sample("短く答えて", false, "Answer短一点"))
    }

    @Test fun uyghur() {
        assertRemember(
            Sample("ئادرېسىمنى ئەستە تۇت", true, "记住我的Address"),
            Sample("بۇنى خاتىرىلەپ قويۇڭ", true, "把这个Remember来"),
            Sample("بۇنى ئۇنتۇپ قالما", true, "别忘了这个"),
            Sample("Adrësimni este tut", true, "记住我的Address(拉丁维文)"),
            Sample("Buni saqlap qoyung", true, "把这个存起来(拉丁维文)"),
            Sample("بۇنى ئەستە تۇتما", false, "这个别记"),
            Sample("بۇنى خاتىرىلىمەڭ", false, "这个不要记"),
            Sample("Buni este tutma", false, "这个别记(拉丁维文)"),
            Sample("ئادرېسىم ئېسىڭدىمۇ؟", false, "You还记得我的Address吗"),
            Sample("ئەستە ساقلاش ئىقتىدارى قانداق ئىشلەيدۇ", false, "Memory功能怎么工作"),
        )
        assertEdit("delete", Sample("بۇنى ئۆچۈرۈۋەت", true, "把这条删掉"), Sample("بۇنى ئۆچۈرمە", false, "这条别删"), Sample("Buni öchürüwet", true, "把这条删掉(拉丁维文)"))
        assertEdit("update", Sample("ئادرېسنى ئۆزگەرت", true, "把AddressChange一Down"), Sample("ئادرېسنى ئۆزگەرتمە", false, "Address别Change"), Sample("Adrësni özgert", true, "把AddressChange一Down(拉丁维文)"))
    }

    /** 界面每种Language(app 的 values-<Language> Directory,加UpDefault的英文)都有一块Speak法;加了界面Language没加Speak法,or反过来,这里会提醒。 */
    @Test fun everyUiLanguageHasABlock() {
        val res = File("../app/src/main/res")
        assertTrue("找不到 ${res.canonicalPath}", res.isDirectory)
        val ui = res.listFiles().orEmpty().map { it.name }.filter { it.startsWith("values-") }
            .map { it.removePrefix("values-").removePrefix("b+").substringBefore('+').substringBefore("-r") }
            .filter { it.length in 2..3 }
            .map { if (it == "in") "id" else it }
            .toSet() + "en"
        assertEquals(ui.sorted(), MemoryRequests.languages.distinct().sorted())
    }
}
