package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.tools.Glossary
import io.github.sebytzr16.stockwidget.ui.components.AppIcon

/**
 * A small ⓘ button that opens the glossary entry [termId] in a dialog. Unknown ids show
 * nothing, so a screen can pass an optional term safely.
 */
@Composable
fun InfoTerm(termId: String, modifier: Modifier = Modifier) {
    val term = Glossary.term(termId) ?: return
    var open by rememberSaveable(termId) { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier.size(36.dp)) {
        AppIcon(
            R.drawable.ic_info,
            stringResource(R.string.glossary_info, stringResource(term.title)),
            Modifier.size(18.dp),
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(term.title), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(term.definition), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) }
            },
        )
    }
}
