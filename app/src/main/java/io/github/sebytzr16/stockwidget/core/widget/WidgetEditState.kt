package io.github.sebytzr16.stockwidget.core.widget

data class WidgetEditState(
    val original: WidgetConfig?,
    val draft: WidgetConfig,
    val closed: Boolean = false,
    val configToSave: WidgetConfig? = null,
) {
    val canSave: Boolean
        get() = !closed && ((draft.source as? WidgetSource.Symbols)?.symbols?.isNotEmpty() ?: true)
}

sealed interface WidgetEditAction {
    data class Edit(val config: WidgetConfig) : WidgetEditAction
    data object Save : WidgetEditAction
    data object Cancel : WidgetEditAction
}

fun WidgetEditState.reduce(action: WidgetEditAction): WidgetEditState {
    if (closed) return this
    return when (action) {
        is WidgetEditAction.Edit -> copy(draft = action.config)
        WidgetEditAction.Save -> if (canSave) copy(closed = true, configToSave = draft) else this
        WidgetEditAction.Cancel -> copy(draft = original ?: draft, closed = true)
    }
}
