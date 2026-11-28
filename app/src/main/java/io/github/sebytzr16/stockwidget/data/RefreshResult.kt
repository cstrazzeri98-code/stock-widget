package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult

data class RefreshResult(
    val ok: Int,
    val failed: Int,
    val skipped: Boolean = false,
    val error: ProviderError? = null,
) {
    internal fun failureMessage(): String? = error?.takeIf { ok == 0 }?.message()

    internal fun marketError(previous: String?, targeted: Boolean): String? = when {
        error is ProviderError.RateLimited -> error.message()
        targeted -> previous
        else -> failureMessage()
    }

    internal companion object {
        fun from(results: Collection<ProviderResult<*>>): RefreshResult {
            val failures = results.mapNotNull { (it as? ProviderResult.Failure)?.error }
            return RefreshResult(
                ok = results.size - failures.size,
                failed = failures.size,
                error = failures.maxByOrNull { it.priority() },
            )
        }
    }
}

private fun ProviderError.priority(): Int = when (this) {
    is ProviderError.RateLimited -> 4
    ProviderError.Network -> 3
    ProviderError.Parse -> 2
    ProviderError.NotFound -> 1
    ProviderError.Unavailable -> 0
}

internal fun ProviderError.message(): String = when (this) {
    is ProviderError.RateLimited -> "The market data provider is limiting requests. Try again later."
    ProviderError.Network -> "Network error."
    ProviderError.NotFound -> "Symbol not found."
    ProviderError.Parse -> "The market data could not be read."
    ProviderError.Unavailable -> "Market data unavailable."
}
