import ActivityKit
import SwiftUI
import WidgetKit

/// One stock's live price on the Lock Screen and in the Dynamic Island, started from Settings.
struct TickerLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: TickerAttributes.self) { context in
            Group {
                if context.attributes.display.onLockScreen {
                    LockScreenTicker(attributes: context.attributes, state: context.state, stale: context.isStale)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 12)
                } else {
                    // Dynamic Island only: iOS still gives the Lock Screen a slot, kept as small as it allows.
                    EmptyView()
                }
            }
                .activityBackgroundTint(Color.black.opacity(0.55))
                .activitySystemActionForegroundColor(.white)
                .widgetURL(DeepLink.url(for: context.attributes.symbol))
        } dynamicIsland: { context in
            let state = context.state
            let color = Color.trend(state.change)
            let island = context.attributes.display.inIsland
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(context.attributes.symbol).font(.headline).lineLimit(1).minimumScaleFactor(0.6)
                        Text(context.attributes.name).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                    }
                    .padding(.leading, 4)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    VStack(alignment: .trailing, spacing: 1) {
                        Text(Format.price(state.price))
                            .font(.headline.monospacedDigit())
                            .contentTransition(.numericText(value: state.price))
                        Text(changeText(state)).font(.caption2.monospacedDigit()).foregroundStyle(color)
                    }
                    .padding(.trailing, 4)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text(context.attributes.source)
                        Spacer()
                        Text(context.isStale ? "Not updating" : "Updated \(state.updatedDate.formatted(date: .omitted, time: .standard))")
                    }
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 4)
                }
            } compactLeading: {
                if island {
                // The compact island is tiny (an upright pill on the iPhone Duo), so it gets the
                // short symbol and a short price, shrunk to fit rather than cut off.
                Text(compactSymbol(context.attributes.symbol))
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .minimumScaleFactor(0.4)
                    .allowsTightening(true)
                }
            } compactTrailing: {
                if island {
                Text(compactPrice(state.price))
                    .font(.system(size: 13, weight: .bold).monospacedDigit())
                    .foregroundStyle(color)
                    .lineLimit(1)
                    .minimumScaleFactor(0.4)
                    .allowsTightening(true)
                    .contentTransition(.numericText(value: state.price))
                }
            } minimal: {
                if island {
                Image(systemName: (state.change ?? 0) >= 0 ? "arrow.up.right" : "arrow.down.right")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(color)
                }
            }
            .widgetURL(DeepLink.url(for: context.attributes.symbol))
            .keylineTint(color)
        }
    }
}

/// "BTC" for "BTC-USD", "GSPC" for "^GSPC", "GC" for "GC=F": the part people recognise.
func compactSymbol(_ symbol: String) -> String {
    let trimmed = symbol.hasPrefix("^") ? String(symbol.dropFirst()) : symbol
    return String(trimmed.split(whereSeparator: { $0 == "-" || $0 == "=" }).first ?? Substring(trimmed))
}

/// The price in as few characters as still says it: whole units from 1,000 up ("60,036"),
/// two decimals below that, more for prices under 1.
func compactPrice(_ price: Double) -> String {
    let digits = price >= 1000 ? 0 : price >= 1 ? 2 : 4
    return price.formatted(.number.precision(.fractionLength(digits)))
}

private func changeText(_ state: TickerAttributes.ContentState) -> String {
    guard let change = state.change else { return Format.percent(state.changePercent) }
    return "\(Format.signed(change))  \(Format.percent(state.changePercent))"
}

private struct LockScreenTicker: View {
    let attributes: TickerAttributes
    let state: TickerAttributes.ContentState
    let stale: Bool

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(attributes.symbol).font(.headline).foregroundStyle(.white)
                Text(attributes.name).font(.caption).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
                Text(attributes.source).font(.caption2).foregroundStyle(.white.opacity(0.5)).lineLimit(1)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 2) {
                Text(Format.price(state.price))
                    .font(.title2.weight(.semibold).monospacedDigit())
                    .foregroundStyle(.white)
                    .contentTransition(.numericText(value: state.price))
                Text(changeText(state))
                    .font(.subheadline.weight(.medium).monospacedDigit())
                    .foregroundStyle(Color.trend(state.change))
                Text(stale ? "Not updating" : state.updatedDate.formatted(date: .omitted, time: .standard))
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.white.opacity(0.5))
            }
        }
    }
}
