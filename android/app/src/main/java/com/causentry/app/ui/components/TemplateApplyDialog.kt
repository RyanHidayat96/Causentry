package com.causentry.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.causentry.app.R
import com.causentry.app.data.IconLoader
import com.causentry.app.model.AppInfo
import com.causentry.app.ui.theme.LocalCausentryColors

enum class ApplyAppFilter {
    ALL,
    ACTIVE,
    SELECTED,
    USER,
    SYSTEM
}

@Composable
fun TemplateApplyDialog(
    templateName: String,
    templatePackages: List<String>,
    allApps: List<AppInfo>,
    iconLoader: IconLoader,
    initialSelected: List<String> = emptyList(),
    onApply: (toAdd: List<String>, toRemove: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ext = LocalCausentryColors.current

    val initialExtraSet = remember(initialSelected) { initialSelected.toSet() }
    val originallyActive = remember(allApps, templateName, initialExtraSet) {
        allApps
            .filter { it.hideTemplate == templateName || it.packageName in initialExtraSet }
            .mapTo(HashSet()) { it.packageName }
    }

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ApplyAppFilter.ALL) }
    var selectedPackages by remember(originallyActive) { mutableStateOf<Set<String>>(originallyActive) }

    val sortedApps = remember(allApps, originallyActive) {
        allApps.sortedWith(
            compareByDescending<AppInfo> { it.packageName in originallyActive }
                .thenByDescending { it.isProtected }
                .thenBy { it.label.lowercase() }
                .thenBy { it.packageName }
        )
    }

    val userAppsCount = remember(sortedApps) { sortedApps.count { !it.isSystem } }
    val systemAppsCount = remember(sortedApps) { sortedApps.count { it.isSystem } }

    val filteredApps = remember(sortedApps, searchQuery, activeFilter, originallyActive, selectedPackages) {
        val query = searchQuery.trim().lowercase()
        sortedApps.filter { app ->
            val matchesFilter = when (activeFilter) {
                ApplyAppFilter.ALL -> true
                ApplyAppFilter.ACTIVE -> app.packageName in originallyActive
                ApplyAppFilter.SELECTED -> app.packageName in selectedPackages
                ApplyAppFilter.USER -> !app.isSystem
                ApplyAppFilter.SYSTEM -> app.isSystem
            }
            val matchesQuery = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            matchesFilter && matchesQuery
        }
    }

    val toAdd = remember(selectedPackages, originallyActive) {
        (selectedPackages - originallyActive).sorted()
    }
    val toRemove = remember(selectedPackages, originallyActive) {
        (originallyActive - selectedPackages).sorted()
    }
    val hasChanges = toAdd.isNotEmpty() || toRemove.isNotEmpty()

    val selectedSystemCount = remember(sortedApps, selectedPackages) {
        sortedApps.count { it.isSystem && it.packageName in selectedPackages }
    }

    val visibleAllSelected = filteredApps.isNotEmpty() &&
        filteredApps.all { it.packageName in selectedPackages }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            color = cs.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Compact 56dp Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(start = 4.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.action_close),
                            tint = cs.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.template_apply_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 1
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(cs.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = templateName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.template_apply_summary,
                                    originallyActive.size
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                            if (hasChanges) {
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                                if (toAdd.isNotEmpty()) {
                                    Text(
                                        text = "+${toAdd.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.success
                                    )
                                }
                                if (toRemove.isNotEmpty()) {
                                    Text(
                                        text = "-${toRemove.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.danger
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { onApply(toAdd, toRemove) },
                        enabled = hasChanges,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.primary,
                            contentColor = cs.onPrimary
                        ),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.template_apply_btn),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ext.border.copy(alpha = 0.7f))

                // Compact Search + Filter Chips + Utility Strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    // 42dp Search Pill
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ext.surfaceHigh)
                            .border(1.dp, ext.border.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.template_apply_search_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                cursorBrush = SolidColor(cs.primary),
                                textStyle = TextStyle(
                                    color = cs.onSurface,
                                    fontSize = 13.sp
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.action_close),
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { searchQuery = "" }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Filter Chips Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ApplyFilterChipItem(
                            label = stringResource(R.string.template_apply_filter_all, sortedApps.size),
                            selected = activeFilter == ApplyAppFilter.ALL,
                            onClick = { activeFilter = ApplyAppFilter.ALL }
                        )
                        ApplyFilterChipItem(
                            label = stringResource(R.string.template_apply_filter_active, originallyActive.size),
                            selected = activeFilter == ApplyAppFilter.ACTIVE,
                            onClick = { activeFilter = ApplyAppFilter.ACTIVE }
                        )
                        ApplyFilterChipItem(
                            label = stringResource(R.string.template_apply_filter_selected, selectedPackages.size),
                            selected = activeFilter == ApplyAppFilter.SELECTED,
                            onClick = { activeFilter = ApplyAppFilter.SELECTED }
                        )
                        ApplyFilterChipItem(
                            label = stringResource(R.string.template_apply_filter_user, userAppsCount),
                            selected = activeFilter == ApplyAppFilter.USER,
                            onClick = { activeFilter = ApplyAppFilter.USER }
                        )
                        ApplyFilterChipItem(
                            label = stringResource(R.string.template_apply_filter_system, systemAppsCount),
                            selected = activeFilter == ApplyAppFilter.SYSTEM,
                            onClick = { activeFilter = ApplyAppFilter.SYSTEM }
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // 1-Line Utility Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.template_apply_showing_count, filteredApps.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (filteredApps.isNotEmpty()) {
                                Text(
                                    text = stringResource(
                                        if (visibleAllSelected) {
                                            R.string.template_apply_deselect_visible
                                        } else {
                                            R.string.template_apply_select_all
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    modifier = Modifier.clickable {
                                        val visiblePkgs = filteredApps.map { it.packageName }.toSet()
                                        selectedPackages = if (visibleAllSelected) {
                                            selectedPackages - visiblePkgs
                                        } else {
                                            selectedPackages + visiblePkgs
                                        }
                                    }
                                )
                            }

                            if (hasChanges) {
                                Text(
                                    text = stringResource(R.string.action_reset),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.clickable { selectedPackages = originallyActive }
                                )
                            }
                        }
                    }

                    if (selectedSystemCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ext.warning.copy(alpha = 0.12f))
                                .border(0.5.dp, ext.warning.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_warning),
                                contentDescription = null,
                                tint = ext.warning,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.template_apply_system_warning,
                                    selectedSystemCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.warning
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ext.border.copy(alpha = 0.7f))

                // Full-Bleed App List
                if (filteredApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.template_apply_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        items(
                            items = filteredApps,
                            key = { it.packageName }
                        ) { app ->
                            val isSelected = app.packageName in selectedPackages
                            val isOrigActive = app.packageName in originallyActive
                            val toggle = {
                                selectedPackages = if (isSelected) {
                                    selectedPackages - app.packageName
                                } else {
                                    selectedPackages + app.packageName
                                }
                            }
                            TemplateApplyAppRow(
                                app = app,
                                isSelected = isSelected,
                                isOriginallyActive = isOrigActive,
                                iconLoader = iconLoader,
                                onToggle = toggle
                            )
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = ext.border.copy(alpha = 0.35f),
                                modifier = Modifier.padding(start = 62.dp, end = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateApplyAppRow(
    app: AppInfo,
    isSelected: Boolean,
    isOriginallyActive: Boolean,
    iconLoader: IconLoader,
    onToggle: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ext = LocalCausentryColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) cs.primary.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIconItem(
            packageName = app.packageName,
            label = app.label,
            iconLoader = iconLoader,
            size = 34.dp
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isOriginallyActive && isSelected) {
                    ApplyStatusBadge(
                        text = stringResource(R.string.template_apply_badge_active),
                        color = ext.success
                    )
                } else if (!isOriginallyActive && isSelected) {
                    ApplyStatusBadge(
                        text = stringResource(R.string.template_apply_badge_new),
                        color = cs.primary
                    )
                }
                if (app.isProtected && !isOriginallyActive) {
                    ApplyStatusBadge(
                        text = stringResource(R.string.template_apply_badge_protected),
                        color = ext.accentPurple
                    )
                }
                if (app.isSystem) {
                    ApplyStatusBadge(
                        text = stringResource(R.string.template_apply_badge_system),
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Text(
                text = app.packageName,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(10.dp))

        Checkbox(
            checked = isSelected,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = cs.primary,
                uncheckedColor = cs.onSurfaceVariant.copy(alpha = 0.6f)
            )
        )
    }
}

@Composable
private fun ApplyStatusBadge(
    text: String,
    color: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                lineHeight = 12.sp
            ),
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun ApplyFilterChipItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ext = LocalCausentryColors.current

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) cs.primary.copy(alpha = 0.16f) else ext.surfaceHigh,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) cs.primary.copy(alpha = 0.85f) else ext.border.copy(alpha = 0.7f)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) cs.primary else cs.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
