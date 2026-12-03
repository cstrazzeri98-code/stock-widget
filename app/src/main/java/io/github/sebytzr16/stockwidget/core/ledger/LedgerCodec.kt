package io.github.sebytzr16.stockwidget.core.ledger

import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object LedgerCodec {
    internal val PLAN_YEARS = 1900..2200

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
        val source = text.removePrefix("\uFEFF")
        return decode(source, BoundedJson(source, limited = false).read().root)
    }

    internal fun decode(
        text: String, source: JsonObjectSource, strictRows: Boolean = false, preserveRaw: Boolean = true,
    ): Ledger {
        val json = source.json
        val version = json.get("version").toString().toIntOrNull()
            ?.takeIf { it > 0 } ?: throw JSONException("Invalid ledger version")
        return try {
            if (json.optJSONArray("transactions") == null) throw JSONException("Missing ledger transactions")
            for (name in ledgerCollections) {
                if (json.has(name) && json.optJSONArray(name) == null) {
                    throw JSONException("Invalid ledger collection")
                }
                if (strictRows) {
                    val ids = HashSet<List<String>>()
                    json.optJSONArray(name)?.let { rows ->
                        for (index in 0 until rows.length()) {
                            val id = ledgerRowId(rows.optJSONObject(index), name)
                            if (id != null && !ids.add(id)) throw JSONException("Duplicate ledger row ID")
                        }
                    }
                }
            }
            val (transactions, rawTransactions) = decodeLedgerRows(
                text, source.rows["transactions"].orEmpty(), json.optJSONArray("transactions"),
                Transaction::id, ::decodeTransaction,
                if (strictRows) ::knownTransaction else null, preserveRaw,
            )
            val (plans, rawPlans) = decodeLedgerRows(
                text, source.rows["plans"].orEmpty(), json.optJSONArray("plans"),
                RecurringPlan::id, ::decodePlan,
                if (strictRows) ::knownPlan else null, preserveRaw,
            )
            val (occurrences, rawOccurrences) = decodeLedgerRows(
                text, source.rows["occurrences"].orEmpty(), json.optJSONArray("occurrences"),
                OccurrenceState::key, ::decodeOccurrence,
                if (strictRows) ::knownOccurrence else null, preserveRaw,
            )
            Ledger(transactions, plans, occurrences, version, RawLedgerRows(rawTransactions, rawPlans, rawOccurrences))
        } catch (e: JSONException) {
            if (version == Ledger.CURRENT_VERSION || strictRows) throw e
            Ledger(version = version)
        }
    }

    private fun knownTransaction(row: JSONObject?): Boolean {
        val type = row?.opt("type")
        if (type is String && TransactionType.entries.none { it.name == type }) return false
        // A newer build may write a source or status this version does not know. Treat that row as
        // unknown so it is preserved raw instead of failing the whole restore.
        val source = row?.opt("source")
        if (source is String && TransactionSource.entries.none { it.name == source }) return false
        val status = row?.opt("status")
        if (status is String && TransactionStatus.entries.none { it.name == status }) return false
        return true
    }

    private fun knownPlan(row: JSONObject?): Boolean {
        val cadence = row?.opt("cadence")
        return cadence !is String || cadence in setOf("DAILY", "WEEKLY", "BIWEEKLY", "MONTHLY", "CUSTOM")
    }

    private fun knownOccurrence(row: JSONObject?): Boolean {
        val status = row?.opt("status")
        return status !is String || TransactionStatus.entries.any { it.name == status }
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
        .putOpt("linkedId", t.linkedId)
        .putOpt("hasInconsistency", true.takeIf { t.hasInconsistency })
        .putOpt("brokerRef", t.brokerRef)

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
            brokerRef = o.optionalString("brokerRef"),
            linkedId = o.optionalString("linkedId"),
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
        .put("mode", p.mode.name)
        .put("allowCloseFallback", p.allowCloseFallback)
        .put("estimatedFees", p.estimatedFees.toString())
        .putOpt("market", p.market?.let { market ->
            JSONObject()
                .put("exchange", market.exchange)
                .put("type", market.type)
                .put("currency", market.currency)
                .put("zone", market.zone.id)
                .putOpt("open", market.open?.toString())
                .putOpt("close", market.close?.toString())
        })
        .putOpt("resumeAt", p.resumeAt)
        .putOpt("cancelledAt", p.cancelledAt)
        .putOpt("superseded", true.takeIf { p.superseded })

    /** Plan dates outside these years are implausible and would stall schedule generation. */
    private fun planDate(text: String): LocalDate =
        LocalDate.parse(text).also { if (it.year !in PLAN_YEARS) throw JSONException("Plan date out of range") }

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
        startDate = planDate(o.getString("startDate")),
        endDate = o.optionalString("endDate")?.let(::planDate),
        zone = ZoneId.of(o.getString("zone")),
        expectedTime = LocalTime.parse(o.getString("expectedTime")),
        amountCash = o.decimal("amountCash"),
        shares = o.decimal("shares"),
        fundingCurrency = o.getString("fundingCurrency"),
        fractionalScale = o.getInt("fractionalScale"),
        holidayPolicy = enumValueOf(o.getString("holidayPolicy")),
        paused = o.optBoolean("paused"),
        mode = o.optionalString("mode")?.let { enumValueOf<RecordingMode>(it) } ?: RecordingMode.CONFIRM,
        allowCloseFallback = o.optBoolean("allowCloseFallback"),
        estimatedFees = o.decimal("estimatedFees") ?: BigDecimal.ZERO,
        market = o.optJSONObject("market")?.let { market ->
            RecurringMarket(
                exchange = market.getString("exchange"),
                type = market.getString("type"),
                currency = market.getString("currency"),
                zone = ZoneId.of(market.getString("zone")),
                open = market.optionalString("open")?.let(LocalTime::parse),
                close = market.optionalString("close")?.let(LocalTime::parse),
            )
        },
        resumeAt = if (o.isNull("resumeAt")) null else o.getLong("resumeAt"),
        cancelledAt = if (o.isNull("cancelledAt")) null else o.getLong("cancelledAt"),
        superseded = o.optBoolean("superseded"),
    )

    private fun encodeOccurrence(occurrence: OccurrenceState) = JSONObject()
        .put("planId", occurrence.key.planId)
        .put("scheduledLocalDateTime", occurrence.key.scheduledLocalDateTime.toString())
        .put("status", occurrence.status.name)
        .putOpt("transactionId", occurrence.transactionId)
        .putOpt("requiresConfirmation", occurrence.requiresConfirmation)

    private fun decodeOccurrence(o: JSONObject) = OccurrenceState(
        OccurrenceKey(o.identifier("planId"), LocalDateTime.parse(o.getString("scheduledLocalDateTime"))),
        enumValueOf(o.getString("status")),
        o.optionalString("transactionId"),
        if (o.isNull("requiresConfirmation")) null else o.getBoolean("requiresConfirmation"),
    )

    private fun JSONObject.identifier(key: String): String = (get(key) as? String)
        ?.takeIf { it.isNotBlank() } ?: throw JSONException("Invalid $key")

    private fun JSONObject.optionalString(key: String): String? =
        if (isNull(key)) null else (get(key) as? String ?: throw JSONException("Invalid $key"))

    private fun JSONObject.decimal(key: String): BigDecimal? = optionalString(key)?.toBigDecimal()

}
