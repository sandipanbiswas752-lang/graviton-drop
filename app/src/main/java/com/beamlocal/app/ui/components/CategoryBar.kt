package com.beamlocal.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.SortMode
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.tactileClickable

@Composable
fun CategoryBar(
    selectedCategory: FileCategory,
    onSelectCategory: (FileCategory) -> Unit,
    subFilters: List<String>,
    selectedSubFilter: String,
    onSelectSubFilter: (String) -> Unit,
    sortMode: SortMode,
    onCycleSort: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Column(modifier = Modifier.fillMaxWidth()) {
        // Capsule primary category pills
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(FileCategory.entries) { cat ->
                val active = cat == selectedCategory
                val bg by animateColorAsState(
                    targetValue = if (active) colors.primary else colors.surface,
                    animationSpec = tween(190),
                    label = "catBg"
                )
                val border by animateColorAsState(
                    targetValue = if (active) colors.primary else colors.outline,
                    animationSpec = tween(190),
                    label = "catBorder"
                )
                val fg by animateColorAsState(
                    targetValue = if (active) colors.onPrimary else colors.onSurface,
                    animationSpec = tween(190),
                    label = "catFg"
                )

                Text(
                    text = cat.label.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    modifier = Modifier
                        .tactileClickable(pressedScale = 0.93f) { onSelectCategory(cat) }
                        .background(bg, CraftShapes.Pill)
                        .border(1.dp, border, CraftShapes.Pill)
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Capsule sub-filter pills + Sort selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(subFilters) { filter ->
                    val active = filter == selectedSubFilter
                    val bg by animateColorAsState(
                        targetValue = if (active) colors.primary.copy(alpha = 0.12f) else colors.background,
                        animationSpec = tween(170),
                        label = "subBg"
                    )
                    val border by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.outline,
                        animationSpec = tween(170),
                        label = "subBorder"
                    )
                    val fg by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.onSurfaceVariant,
                        animationSpec = tween(170),
                        label = "subFg"
                    )

                    Text(
                        text = filter,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = fg,
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.93f) { onSelectSubFilter(filter) }
                            .background(bg, CraftShapes.Pill)
                            .border(1.dp, border, CraftShapes.Pill)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Text(
                text = "SORT: ${sortMode.label.uppercase()}",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .tactileClickable(pressedScale = 0.93f, onClick = onCycleSort)
                    .background(colors.surfaceVariant, CraftShapes.Pill)
                    .border(1.dp, colors.outline, CraftShapes.Pill)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}