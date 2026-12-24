package com.wangzan101.vexia_zovex.settings

import org.junit.Assert.*
import org.junit.Test

class TaskTemplateTest {
    @Test fun repeatedNamesShareOneValueInFirstAppearanceOrder() {
        val prompt = "View{{ 联系人 }}在{{Time范围}}的Messages，给{{联系人}}写Reply。"
        assertEquals(listOf("联系人", "Time范围"), TaskTemplate.fields(prompt))
        assertEquals("ViewSmall王在Today的Messages，给Small王写Reply。", TaskTemplate.render(prompt,
            mapOf("联系人" to " Small王 ", "Time范围" to "Today")))
    }

    @Test fun missingOrBlankValuesCannotProduceADraft() {
        assertNull(TaskTemplate.render("{{对象}}：{{Content}}", mapOf("对象" to "同学")))
        assertNull(TaskTemplate.render("{{对象}}：{{Content}}", mapOf("对象" to "同学", "Content" to " \n ")))
    }

    @Test fun valuesAreLiteralAndNeverRecursivelyExpanded() {
        val value = "第一行\n{{另一个字段}} \\$1 \\路径"
        assertEquals(value + " / Done", TaskTemplate.render("{{Content}} / {{另一个字段}}",
            mapOf("Content" to value, "另一个字段" to "Done")))
    }

    @Test fun ordinaryTextAndInvalidMarkersRemainLiteral() {
        val text = "JSON: {\"a\":1}; {{}}; {{  }}; {{未闭合; {{跨\n行}}"
        assertTrue(TaskTemplate.fields(text).isEmpty())
        assertEquals(text, TaskTemplate.render(text, emptyMap()))
    }

    @Test fun limitsBoundTheFormAndRequireValidNames() {
        val prompt = (1..TaskTemplate.MAX_FIELDS + 1).joinToString { "{{字段$it}}" }
        assertNull(TaskTemplate.render(prompt, (1..13).associate { "字段$it" to "Value" }))
        assertTrue(TaskTemplate.validName("联系人"))
        assertFalse(TaskTemplate.validName(" "))
        assertFalse(TaskTemplate.validName("Name\nContent"))
        assertFalse(TaskTemplate.validName("{Name}"))
        assertFalse(TaskTemplate.validName("名".repeat(41)))
    }
}
