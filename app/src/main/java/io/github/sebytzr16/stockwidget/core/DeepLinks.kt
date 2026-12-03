package io.github.sebytzr16.stockwidget.core

/**
 * The public stockwidget://symbol/<ticker> link an external app or browser can open. Only a
 * plain ticker is accepted, so a crafted link cannot reach anything but an existing stock.
 */
object DeepLinks {
    const val SCHEME = "stockwidget"
    const val HOST = "symbol"
    const val MAX_SYMBOL_LENGTH = 20

    private val allowed = Regex("[A-Za-z0-9.\\-^=]+")

    /** Letters, digits, . - ^ = only, at most [MAX_SYMBOL_LENGTH] characters, never empty. */
    fun isValidSymbol(symbol: String): Boolean =
        symbol.length in 1..MAX_SYMBOL_LENGTH && allowed.matches(symbol)

    /** True when a parsed link's scheme and host identify a stock detail link. */
    fun isSymbolLink(scheme: String?, host: String?): Boolean =
        scheme.equals(SCHEME, ignoreCase = true) && host.equals(HOST, ignoreCase = true)
}
