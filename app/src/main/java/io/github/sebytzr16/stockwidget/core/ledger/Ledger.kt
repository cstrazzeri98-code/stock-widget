package io.github.sebytzr16.stockwidget.core.ledger

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

enum class TransactionType { BUY, SELL, DIVIDEND, FEE, SPLIT, OPENING_BALANCE, CORRECTION, POSITION_ADJUSTMENT }
enum class TransactionSource { MANUAL, ESTIMATED, IMPORTED, MIGRATED, DRIP }
enum class TransactionStatus { CONFIRMED, ESTIMATED, PENDING, SKIPPED }

data class Transaction(
    val id: String,
    val symbol: String,
    val type: TransactionType,
    val tradeTime: Long,
    /** A split ratio for SPLIT, or the new net share count for POSITION_ADJUSTMENT. */
    val quantity: BigDecimal? = null,
    /** Total cash for a dividend with no quantity, or the new average cost for an adjustment. */
    val unitPrice: BigDecimal? = null,
    val currency: String = "",
    val fees: BigDecimal = BigDecimal.ZERO,
    /** Rate from [currency] to home currency, when known. */
    val fxRate: BigDecimal? = null,
    val source: TransactionSource = TransactionSource.MANUAL,
    val status: TransactionStatus = TransactionStatus.CONFIRMED,
    val occurrenceId: String? = null,
    val note: String? = null,
    val reversedId: String? = null,
    val hasInconsistency: Boolean = false,
    /** The broker's execution/transaction id, so a reimport keeps identical fills apart. */
    val brokerRef: String? = null,
    /**
     * The dividend row a DRIP buy was created from, so reversing the dividend reverses the buy
     * too. Null for every ordinary row and for older files.
     */
    val linkedId: String? = null,
)

sealed interface Cadence {
    data object Daily : Cadence
    data object Weekly : Cadence
    data object Biweekly : Cadence
    data object Monthly : Cadence
    data class Custom(val days: Int) : Cadence {
        init { require(days > 0) }
    }
}

enum class HolidayPolicy { NEXT, PREVIOUS, SKIP }

enum class RecordingMode { CONFIRM, AUTO_ESTIMATE }

data class RecurringMarket(
    val exchange: String,
    val type: String,
    val currency: String,
    val zone: ZoneId,
    val open: LocalTime? = null,
    val close: LocalTime? = null,
)

data class RecurringPlan(
    val id: String,
    val symbol: String,
    val cadence: Cadence,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val zone: ZoneId,
    val expectedTime: LocalTime,
    val amountCash: BigDecimal? = null,
    val shares: BigDecimal? = null,
    val fundingCurrency: String,
    val fractionalScale: Int,
    val holidayPolicy: HolidayPolicy,
    val paused: Boolean = false,
    val mode: RecordingMode = RecordingMode.CONFIRM,
    val allowCloseFallback: Boolean = false,
    val estimatedFees: BigDecimal = BigDecimal.ZERO,
    val market: RecurringMarket? = null,
    val resumeAt: Long? = null,
    val cancelledAt: Long? = null,
    val superseded: Boolean = false,
) {
    init {
        require((amountCash == null) != (shares == null))
        require((amountCash ?: shares!!).signum() > 0)
        require(endDate == null || endDate >= startDate)
        require(fractionalScale >= 0)
        require(estimatedFees.signum() >= 0 && (amountCash == null || estimatedFees < amountCash))
    }
}

data class OccurrenceKey(val planId: String, val scheduledLocalDateTime: LocalDateTime)

data class OccurrenceState(
    val key: OccurrenceKey,
    val status: TransactionStatus,
    val transactionId: String? = null,
    val requiresConfirmation: Boolean? = null,
)

data class Ledger(
    val transactions: List<Transaction> = emptyList(),
    val plans: List<RecurringPlan> = emptyList(),
    val occurrences: List<OccurrenceState> = emptyList(),
    val version: Int = CURRENT_VERSION,
    val rawRows: RawLedgerRows = RawLedgerRows(),
) {
    val isReadOnly: Boolean get() = version != CURRENT_VERSION

    companion object {
        const val CURRENT_VERSION = 1
    }
}

data class RawLedgerRow(val index: Int, val json: String)

data class RawLedgerRows(
    val transactions: List<RawLedgerRow> = emptyList(),
    val plans: List<RawLedgerRow> = emptyList(),
    val occurrences: List<RawLedgerRow> = emptyList(),
)
