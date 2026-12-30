package net.enne2.dafig.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.enne2.dafig.ui.theme.LcdSoftKey

val TAB_LABELS = listOf("watch", "cuore", "sonno", "facce", "setup")

@Composable
fun ScreenTabs(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    labels: List<String> = TAB_LABELS
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEachIndexed { index, label ->
            LcdSoftKey(
                label = label,
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f),
                filled = index == selected
            )
        }
    }
}
