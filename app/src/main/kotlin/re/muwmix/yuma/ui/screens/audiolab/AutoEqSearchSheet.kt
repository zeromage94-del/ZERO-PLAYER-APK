package re.muwmix.yuma.ui.screens.audiolab

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.viewmodels.AudioLabViewModel
import re.muwmix.yuma.ui.theme.zeroGroupShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutoEqSearchSheet(
    viewModel: AudioLabViewModel,
    /** Nome do fone conectado, para já abrir com a busca feita. */
    initialQuery: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val search by viewModel.autoEqSearch.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.searchAutoEq(search.query.ifBlank { initialQuery })
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = zeroGroupShape(ZeroRadius.Sheet, 0.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Text(
                text = stringResource(R.string.autoeq_search_title),
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = search.query,
                onValueChange = viewModel::searchAutoEq,
                label = { Text(stringResource(R.string.autoeq_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
            Box(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                val message = when {
                    search.failed -> stringResource(R.string.autoeq_search_failed)
                    search.results.isNotEmpty() || search.loading -> null
                    search.query.isBlank() -> stringResource(R.string.autoeq_search_empty_query, search.total)
                    else -> stringResource(R.string.autoeq_search_none)
                }
                if (message != null) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                } else if (search.total == 0) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else {
                    LazyColumn {
                        items(search.results, key = { it.path }) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        viewModel.applyAutoEqEntry(entry) { profile ->
                                            val text = if (profile == null) {
                                                resources.getString(R.string.autoeq_search_failed)
                                            } else {
                                                resources.getString(R.string.autoeq_search_applied, profile.name)
                                            }
                                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                                            if (profile != null) onDismiss()
                                        }
                                    }.padding(vertical = 12.dp),
                            ) {
                                Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = stringResource(R.string.autoeq_search_measured_by, entry.source),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
