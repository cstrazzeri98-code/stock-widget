package io.github.sebytzr16.stockwidget.core.tools

import androidx.annotation.StringRes
import io.github.sebytzr16.stockwidget.R

/** A glossary entry; [title] and [definition] are string resources in res/values/strings.xml. */
data class GlossaryTerm(
    val id: String,
    @param:StringRes val title: Int,
    @param:StringRes val definition: Int,
) {
    /** Naming convention the tests check against strings.xml. */
    val titleKey: String get() = titleKeyFor(id)
    val definitionKey: String get() = definitionKeyFor(id)

    companion object {
        fun titleKeyFor(id: String) = "glossary_${id}_title"
        fun definitionKeyFor(id: String) = "glossary_${id}_definition"
    }
}

/**
 * Plain-language definitions of the metrics and terms shown in the portfolio tools. The
 * list is static and ordered for display; ids are stable keys used by `InfoTerm(id)`.
 */
object Glossary {

    val terms: List<GlossaryTerm> = listOf(
        term("market_cap", R.string.glossary_market_cap_title, R.string.glossary_market_cap_definition),
        term("pe_ratio", R.string.glossary_pe_ratio_title, R.string.glossary_pe_ratio_definition),
        term("eps", R.string.glossary_eps_title, R.string.glossary_eps_definition),
        term("dividend_yield", R.string.glossary_dividend_yield_title, R.string.glossary_dividend_yield_definition),
        term("ex_dividend", R.string.glossary_ex_dividend_title, R.string.glossary_ex_dividend_definition),
        term("cost_basis", R.string.glossary_cost_basis_title, R.string.glossary_cost_basis_definition),
        term("weighted_average", R.string.glossary_weighted_average_title, R.string.glossary_weighted_average_definition),
        term("realized_gain", R.string.glossary_realized_gain_title, R.string.glossary_realized_gain_definition),
        term("unrealized_gain", R.string.glossary_unrealized_gain_title, R.string.glossary_unrealized_gain_definition),
        term("time_weighted_return", R.string.glossary_time_weighted_return_title, R.string.glossary_time_weighted_return_definition),
        term("money_weighted_return", R.string.glossary_money_weighted_return_title, R.string.glossary_money_weighted_return_definition),
        term("volatility", R.string.glossary_volatility_title, R.string.glossary_volatility_definition),
        term("beta", R.string.glossary_beta_title, R.string.glossary_beta_definition),
        term("week52_range", R.string.glossary_week52_range_title, R.string.glossary_week52_range_definition),
        term("volume", R.string.glossary_volume_title, R.string.glossary_volume_definition),
        term("value_traded", R.string.glossary_value_traded_title, R.string.glossary_value_traded_definition),
        term("expense_ratio", R.string.glossary_expense_ratio_title, R.string.glossary_expense_ratio_definition),
        term("aum", R.string.glossary_aum_title, R.string.glossary_aum_definition),
        term("index", R.string.glossary_index_title, R.string.glossary_index_definition),
        term("split", R.string.glossary_split_title, R.string.glossary_split_definition),
        term("fx_rate", R.string.glossary_fx_rate_title, R.string.glossary_fx_rate_definition),
        term("net_contributions", R.string.glossary_net_contributions_title, R.string.glossary_net_contributions_definition),
        term("allocation", R.string.glossary_allocation_title, R.string.glossary_allocation_definition),
        term("diversification", R.string.glossary_diversification_title, R.string.glossary_diversification_definition),
        term("herfindahl", R.string.glossary_herfindahl_title, R.string.glossary_herfindahl_definition),
        term("estimate", R.string.glossary_estimate_title, R.string.glossary_estimate_definition),
    )

    private val byId = terms.associateBy { it.id }

    fun term(id: String): GlossaryTerm? = byId[id]

    private fun term(id: String, @StringRes title: Int, @StringRes definition: Int) =
        GlossaryTerm(id, title, definition)
}
