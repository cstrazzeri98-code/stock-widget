package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.tools.Glossary
import io.github.sebytzr16.stockwidget.ui.components.SectionCard

/** Every glossary entry as a plain list; `InfoTerm(id)` shows the same text in a dialog. */
@Composable
fun GlossaryScreen(onBack: () -> Unit) {
    ToolsScaffold(stringResource(R.string.tools_glossary), onBack) { padding ->
        ToolsPage(padding) {
            ToolsMessage(stringResource(R.string.glossary_intro))
            Glossary.terms.forEach { term ->
                SectionCard(Modifier.padding(top = 8.dp)) {
                    Text(stringResource(term.title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(term.definition),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
