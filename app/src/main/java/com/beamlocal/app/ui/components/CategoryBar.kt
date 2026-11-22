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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val sharp = RoundedCornerShape(4.dp)

    Column(modifier = Modifier.fillMaxWidth()) {
        // Primary category tabs with smooth color morph + crisp tactile press
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(FileCategory.entries) { cat ->
                val active = cat == selectedCategory
                val bg by animateColorAsState(
                    targetValue = if (active) colors.primary else colors.surface,
                    animationSpec = tween(180),
                    label = "catBg"
                )
                val border by animateColorAsState(
                    targetValue = if (active) colors.primary else colors.outline,
                    animationSpec = tween(180),
                    label = "catBorder"
                )
                val fg by animateColorAsState(
                    targetValue = if (active) colors.onPrimary else colors.onSurface,
                    animationSpec = tween(180),
                    label = "catFg"
                )

                Text(
                    text = cat.label.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    modifier = Modifier
                        .tactileClickable(pressedScale = 0.94f) { onSelectCategory(cat) }
                        .background(bg, sharp)
                        .border(1.dp, border, sharp)
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
        }

        Spacer(Modifier.height(7.dp))

        // Sub-filter pills + Sort selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                items(subFilters) { filter ->
                    val active = filter == selectedSubFilter
                    val bg by animateColorAsState(
                        targetValue = if (active) colors.primary.copy(alpha = 0.10f) else colors.background,
                        animationSpec = tween(160),
                        label = "subBg"
                    )
                    val border by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.outline,
                        animationSpec = tween(160),
                        label = "subBorder"
                    )
                    val fg by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.onSurfaceVariant,
                        animationSpec = tween(160),
                        label = "subFg"
                    )

                    Text(
                        text = filter,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = fg,
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.94f) { onSelectSubFilter(filter) }
                            .background(bg, sharp)
                            .border(1.dp, border, sharp)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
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
                    .tactileClickable(pressedScale = 0.94f, onClick = onCycleSort)
                    .background(colors.surfaceVariant, sharp)
                    .border(1.dp, colors.outline, sharp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}