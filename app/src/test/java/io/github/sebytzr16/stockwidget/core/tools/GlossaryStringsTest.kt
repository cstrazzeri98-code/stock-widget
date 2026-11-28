package io.github.sebytzr16.stockwidget.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every glossary id must have a title and a definition in res/values/strings.xml. */
class GlossaryStringsTest {

    private fun stringsXml(): String {
        val candidates = listOf(
            "src/main/res/values/strings.xml",
            "app/src/main/res/values/strings.xml",
            "../app/src/main/res/values/strings.xml",
        )
        val file = candidates.map(::File).firstOrNull { it.isFile }
        assertNotNull("strings.xml not found from ${File(".").absolutePath}", file)
        return file!!.readText(Charsets.UTF_8)
    }

    private fun keys(xml: String): Set<String> =
        Regex("<string name=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toSet()

    @Test
    fun everyTermHasTitleAndDefinitionResources() {
        val keys = keys(stringsXml())
        val missing = Glossary.terms.flatMap { term ->
            listOf(term.titleKey, term.definitionKey).filterNot { it in keys }
        }
        assertTrue("missing glossary strings: $missing", missing.isEmpty())
    }

    @Test
    fun termIdsAreUniqueAndCoverTheBrief() {
        val ids = Glossary.terms.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue("expected at least 25 terms", ids.size >= 25)
        val required = setOf(
            "market_cap", "pe_ratio", "eps", "dividend_yield", "ex_dividend", "cost_basis",
            "weighted_average", "realized_gain", "unrealized_gain", "time_weighted_return",
            "money_weighted_return", "volatility", "beta", "week52_range", "volume",
            "value_traded", "expense_ratio", "aum", "index", "split", "fx_rate",
            "net_contributions", "allocation", "diversification", "herfindahl", "estimate",
        )
        assertTrue("missing ids: ${required - ids.toSet()}", ids.toSet().containsAll(required))
    }

    @Test
    fun termLookupIsByStableId() {
        assertNotNull(Glossary.term("herfindahl"))
        assertEquals("herfindahl", Glossary.term("herfindahl")!!.id)
        assertNull(Glossary.term("not_a_term"))
    }
}
