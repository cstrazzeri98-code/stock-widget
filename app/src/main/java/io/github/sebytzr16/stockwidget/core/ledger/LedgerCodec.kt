package io.github.sebytzr16.stockwidget.core.ledger

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object LedgerCodec {
    fun encode(ledger: Ledger): String {
        require(!ledger.isReadOnly)
        return buildString {
            append("{\"version\":").append(ledger.version)
            append(",\"transactions\":").append(encodeLedgerRows(ledger.transactions.map(::encodeTransaction), ledger.rawRows.transactions))
            append(",\"plans\":").append(encodeLedgerRows(ledger.plans.map(::encodePlan), ledger.rawRows.plans))
            append(",\"occurrences\":").append(encodeLedgerRows(ledger.occurrences.map(::encodeOccurrence), ledger.rawRows.occurrences))
            append('}')
        }
    }

    fun decode(text: String): Ledger {
        val tokener = JSONTokener(text)
        val json = tokener.nextValue() as? JSONObject ?: throw JSONException("Invalid ledger")
        if (tokener.nextClean() != '\u0000') throw JSONException("Unexpected data after ledger")
        val version = json.get("version").toString().toIntOrNull()
            ?.takeIf { it > 0 } ?: throw JSONException("Invalid ledger version")
        return try {
            if (json.optJSONArray("transactions") == null) throw JSONException("Missing ledger transactions")
            val raw = rawLedgerArrays(text)
            val (transactions, rawTransactions) = decodeLedgerRows(
                raw["transactions"].orEmpty(), json.optJSONArray("transactions"), Transaction::id, ::decodeTransaction,
            )
            val (plans, rawPlans) = decodeLedgerRows(
                raw["plans"].orEmpty(), json.optJSONArray("plans"), RecurringPlan::id, ::decodePlan,
            )
            val (occurrences, rawOccurrences) = decodeLedgerRows(
                raw["occurrences"].orEmpty(), json.optJSONArray("occurrences"), OccurrenceState::key, ::decodeOccurrence,
            )
            Ledger(transactions, plans, occurrences, version, RawLedgerRows(rawTransactions, rawPlans, rawOccurrences))
        } catch (e: JSONException) {
            if (version == Ledger.CURRENT_VERSION) throw e
            Ledger(version = version)
        }
    }

    private fun encodeTransaction(t: Transaction) = JSONObject()
        .put("id", t.id)
        .put("symbol", t.symbol)
        .put("type", t.type.name)
        .put("tradeTime", t.tradeTime)
        .putOpt("quantity", t.quantity?.toString())
        .putOpt("unitPrice", t.unitPrice?.toString())
        .put("currency", t.currency)
        .put("fees", t.fees.toString())
        .putOpt("fxRate", t.fxRate?.toString())
        .put("source", t.source.name)
        .put("status", t.status.name)
        .putOpt("occurrenceId", t.occurrenceId)
        .putOpt("note", t.note)
        .putOpt("reversedId", t.reversedId)
        .putOpt("hasInconsistency", true.takeIf { t.hasInconsistency })

    private fun decodeTransaction(o: JSONObject): Transaction {
        val transaction = Transaction(
            id = o.identifier("id"),
            symbol = o.identifier("symbol"),
            type = enumValueOf(o.getString("type")),
            tradeTime = o.get("tradeTime").toString().toLong(),
            quantity = o.decimal("quantity"),
            unitPrice = o.decimal("unitPrice"),
            currency = o.getString("currency"),
            fees = o.decimal("fees") ?: throw JSONException("Missing fees"),
            fxRate = o.decimal("fxRate"),
            source = enumValueOf(o.getString("source")),
            status = enumValueOf(o.getString("status")),
            occurrenceId = o.optionalString("occurrenceId"),
            note = o.optionalString("note"),
            reversedId = o.optionalString("reversedId"),
            hasInconsistency = o.optBoolean("hasInconsistency"),
        )
        require(transaction.fees.signum() >= 0)
        require(transaction.fxRate == null || transaction.fxRate.signum() > 0)
        if (transaction.status == TransactionStatus.CONFIRMED || transaction.status == TransactionStatus.ESTIMATED) {
            require(transaction.hasRequiredValues())
        }
        return transaction
    }

    private fun encodePlan(p: RecurringPlan) = JSONObject()
        .put("id", p.id)
        .put("symbol", p.symbol)
        .put("cadence", when (p.cadence) {
            Cadence.Daily -> "DAILY"
            Cadence.Weekly -> "WEEKLY"
            Cadence.Biweekly -> "BIWEEKLY"
            Cadence.Monthly -> "MONTHLY"
            is Cadence.Custom -> "CUSTOM"
        })
        .putOpt("cadenceDays", (p.cadence as? Cadence.Custom)?.days)
        .put("startDate", p.startDate.toString())
        .putOpt("endDate", p.endDate?.toString())
        .put("zone", p.zone.id)
        .put("expectedTime", p.expectedTime.toString())
        .putOpt("amountCash", p.amountCash?.toString())
        .putOpt("shares", p.shares?.toString())
        .put("fundingCurrency", p.fundingCurrency)
        .put("fractionalScale", p.fractionalScale)
        .put("holidayPolicy", p.holidayPolicy.name)
        .put("paused", p.paused)

    private fun decodePlan(o: JSONObject) = RecurringPlan(
        id = o.identifier("id"),
        symbol = o.identifier("symbol"),
        cadence = when (o.getString("cadence")) {
            "DAILY" -> Cadence.Daily
            "WEEKLY" -> Cadence.Weekly
            "BIWEEKLY" -> Cadence.Biweekly
            "MONTHLY" -> Cadence.Monthly
            "CUSTOM" -> Cadence.Custom(o.getInt("cadenceDays"))
            else -> throw JSONException("Invalid cadence")
        },
        startDate = LocalDate.parse(o.getString("startDate")),
        endDate = o.optionalString("endDate")?.let(LocalDate::parse),
        zone = ZoneId.of(o.getString("zone")),
        expectedTime = LocalTime.parse(o.getString("expectedTime")),
        amountCash = o.decimal("amountCash"),
        shares = o.decimal("shares"),
        fundingCurrency = o.getString("fundingCurrency"),
        fractionalScale = o.getInt("fractionalScale"),
        holidayPolicy = enumValueOf(o.getString("holidayPolicy")),
        paused = o.optBoolean("paused"),
    )

    private fun encodeOccurrence(occurrence: OccurrenceState) = JSONObject()
        .put("planId", occurrence.key.planId)
        .put("scheduledLocalDateTime", occurrence.key.scheduledLocalDateTime.toString())
        .put("status", occurrence.status.name)
        .putOpt("transactionId", occurrence.transactionId)

    private fun decodeOccurrence(o: JSONObject) = OccurrenceState(
        OccurrenceKey(o.identifier("planId"), LocalDateTime.parse(o.getString("scheduledLocalDateTime"))),
        enumValueOf(o.getString("status")),
        o.optionalString("transactionId"),
    )

    private fun JSONObject.identifier(key: String): String = (get(key) as? String)
        ?.takeIf { it.isNotBlank() } ?: throw JSONException("Invalid $key")

    private fun JSONObject.optionalString(key: String): String? =
        if (isNull(key)) null else (get(key) as? String ?: throw JSONException("Invalid $key"))

    private fun JSONObject.decimal(key: String): BigDecimal? = optionalString(key)?.toBigDecimal()

}
