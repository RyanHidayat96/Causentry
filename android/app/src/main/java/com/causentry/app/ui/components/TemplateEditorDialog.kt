package com.causentry.app.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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

enum class TemplateAppFilter {
    ALL,
    SELECTED,
    USER,
    SYSTEM
}

private val TEMPLATE_NAME_INVALID_CHARS = Regex("[^a-zA-Z0-9_.\\- ]")

@Composable
fun TemplateEditorDialog(
    initialName: String = "",
    initialPackages: List<String> = emptyList(),
    allApps: List<AppInfo>,
    iconLoader: IconLoader,
    onSave: (name: String, packages: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ext = LocalCausentryColors.current

    val isEditMode = initialName.isNotEmpty()
    val initialPkgSet = remember(initialPackages) { initialPackages.toSet() }

    var templateName by remember(initialName) { mutableStateOf(initialName) }
    var showNameInput by remember(initialName) { mutableStateOf(initialName.isEmpty()) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(TemplateAppFilter.ALL) }
    var selectedPackages by remember(initialPackages) { mutableStateOf(initialPkgSet) }

    val sortedApps = remember(allApps) {
        allApps.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
    }
    val installedPkgSet = remember(sortedApps) {
        sortedApps.mapTo(HashSet(sortedApps.size)) { it.packageName }
    }
    // Keep uninstalled template entries visible so users can inspect or uncheck stale packages.
    val knownUninstalled = remember(initialPackages, installedPkgSet) {
        initialPackages
            .distinct()
            .filter { it !in installedPkgSet }
            .sorted()
    }

    val userAppsCount = remember(sortedApps) { sortedApps.count { !it.isSystem } }
    val systemAppsCount = remember(sortedApps) { sortedApps.count { it.isSystem } }
    val totalCount = sortedApps.size + knownUninstalled.size

    val filteredApps = remember(sortedApps, searchQuery, activeFilter, selectedPackages) {
        val query = searchQuery.trim().lowercase()
        sortedApps.filter { app ->
            val matchesFilter = when (activeFilter) {
                TemplateAppFilter.ALL -> true
                TemplateAppFilter.SELECTED -> selectedPackages.contains(app.packageName)
                TemplateAppFilter.USER -> !app.isSystem
                TemplateAppFilter.SYSTEM -> app.isSystem
            }
            val matchesQuery = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            matchesFilter && matchesQuery
        }
    }

    val filteredUninstalled = remember(knownUninstalled, searchQuery, activeFilter, selectedPackages) {
        if (activeFilter != TemplateAppFilter.ALL && activeFilter != TemplateAppFilter.SELECTED) {
            emptyList()
        } else {
            val query = searchQuery.trim().lowercase()
            knownUninstalled.filter { pkg ->
                val matchesFilter = activeFilter == TemplateAppFilter.ALL || selectedPackages.contains(pkg)
                val matchesQuery = query.isEmpty() || pkg.lowercase().contains(query)
                matchesFilter && matchesQuery
            }
        }
    }

    val trimmedName = templateName.trim()
    val isReservedName = trimmedName.equals("default", ignoreCase = true) ||
        trimmedName.equals("none", ignoreCase = true)
    val isNameValid = trimmedName.isNotEmpty() && !isReservedName

    val addedCount = remember(selectedPackages, initialPkgSet) {
        selectedPackages.count { it !in initialPkgSet }
    }
    val removedCount = remember(selectedPackages, initialPkgSet) {
        initialPkgSet.count { it !in selectedPackages }
    }

    val visibleAllSelected = (filteredApps.isNotEmpty() || filteredUninstalled.isNotEmpty()) &&
        filteredApps.all { selectedPackages.contains(it.packageName) } &&
        filteredUninstalled.all { selectedPackages.contains(it) }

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
                            .let { mod ->
                                if (isEditMode) mod.clickable { showNameInput = !showNameInput } else mod
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isEditMode && trimmedName.isNotEmpty()) {
                                    trimmedName
                                } else if (isEditMode) {
                                    stringResource(R.string.template_editor_edit_title)
                                } else {
                                    stringResource(R.string.template_editor_create_title)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isEditMode) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_edit),
                                    contentDescription = stringResource(R.string.template_editor_rename_cd),
                                    tint = if (showNameInput) cs.primary else cs.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.template_editor_selected_count,
                                    selectedPackages.size
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                            if (isEditMode && (addedCount > 0 || removedCount > 0)) {
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                                if (addedCount > 0) {
                                    Text(
                                        text = "+$addedCount",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.success
                                    )
                                }
                                if (removedCount > 0) {
                                    Text(
                                        text = "-$removedCount",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.danger
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (isNameValid) {
                                onSave(trimmedName, selectedPackages.sorted())
                            }
                        },
                        enabled = isNameValid,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.primary,
                            contentColor = cs.onPrimary
                        ),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.template_editor_save),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ext.border.copy(alpha = 0.7f))

                // Collapsible Template Name Input
                AnimatedVisibility(visible = showNameInput) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)
                    ) {
                        OutlinedTextField(
                            value = templateName,
                            onValueChange = { templateName = it.replace(TEMPLATE_NAME_INVALID_CHARS, "") },
                            label = { Text(stringResource(R.string.template_editor_name_label)) },
                            placeholder = {
                                Text(
                                    stringResource(R.string.template_editor_name_hint),
                                    color = cs.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            },
                            singleLine = true,
                            isError = isReservedName,
                            supportingText = if (isReservedName) {
                                {
                                    Text(
                                        text = stringResource(R.string.template_editor_name_error_reserved),
                                        color = cs.error
                                    )
                                }
                            } else {
                                null
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = cs.primary,
                                unfocusedBorderColor = ext.border,
                                focusedTextColor = cs.onSurface,
                                unfocusedTextColor = cs.onSurface
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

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
                                    text = stringResource(R.string.template_editor_search_hint),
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
                        TemplateFilterChipItem(
                            label = stringResource(R.string.template_editor_filter_all, totalCount),
                            selected = activeFilter == TemplateAppFilter.ALL,
                            onClick = { activeFilter = TemplateAppFilter.ALL }
                        )
                        TemplateFilterChipItem(
                            label = stringResource(R.string.template_editor_filter_selected, selectedPackages.size),
                            selected = activeFilter == TemplateAppFilter.SELECTED,
                            onClick = { activeFilter = TemplateAppFilter.SELECTED }
                        )
                        TemplateFilterChipItem(
                            label = stringResource(R.string.template_editor_filter_user, userAppsCount),
                            selected = activeFilter == TemplateAppFilter.USER,
                            onClick = { activeFilter = TemplateAppFilter.USER }
                        )
                        TemplateFilterChipItem(
                            label = stringResource(R.string.template_editor_filter_system, systemAppsCount),
                            selected = activeFilter == TemplateAppFilter.SYSTEM,
                            onClick = { activeFilter = TemplateAppFilter.SYSTEM }
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // 1-Line Utility Strip
                    val visibleCount = filteredApps.size + filteredUninstalled.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.template_editor_showing_count, visibleCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (visibleCount > 0) {
                                Text(
                                    text = stringResource(
                                        if (visibleAllSelected) {
                                            R.string.template_editor_deselect_visible
                                        } else {
                                            R.string.template_editor_select_all
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    modifier = Modifier.clickable {
                                        val visiblePkgs = buildList {
                                            filteredApps.forEach { add(it.packageName) }
                                            addAll(filteredUninstalled)
                                        }
                                        selectedPackages = if (visibleAllSelected) {
                                            selectedPackages - visiblePkgs.toSet()
                                        } else {
                                            selectedPackages + visiblePkgs
                                        }
                                    }
                                )
                            }

                            if (isEditMode && selectedPackages != initialPkgSet) {
                                Text(
                                    text = stringResource(R.string.action_reset),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.clickable { selectedPackages = initialPkgSet }
                                )
                            } else if (selectedPackages.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.template_editor_clear),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.danger,
                                    modifier = Modifier.clickable { selectedPackages = emptySet() }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ext.border.copy(alpha = 0.7f))

                // Full-Bleed App List
                if (filteredApps.isEmpty() && filteredUninstalled.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(
                                if (activeFilter == TemplateAppFilter.SELECTED && searchQuery.isBlank()) {
                                    R.string.template_editor_empty_selected
                                } else {
                                    R.string.template_editor_empty_search
                                }
                            ),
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
                            key = { "app:${it.packageName}" }
                        ) { app ->
                            val isSelected = selectedPackages.contains(app.packageName)
                            val toggle = {
                                selectedPackages = if (isSelected) {
                                    selectedPackages - app.packageName
                                } else {
                                    selectedPackages + app.packageName
                                }
                            }
                            TemplateEditorAppRow(
                                app = app,
                                isSelected = isSelected,
                                iconLoader = iconLoader,
                                onToggle = toggle
                            )
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = ext.border.copy(alpha = 0.35f),
                                modifier = Modifier.padding(start = 62.dp, end = 16.dp)
                            )
                        }

                        items(
                            items = filteredUninstalled,
                            key = { "uninstalled:$it" }
                        ) { pkg ->
                            val isSelected = selectedPackages.contains(pkg)
                            val toggle = {
                                selectedPackages = if (isSelected) {
                                    selectedPackages - pkg
                                } else {
                                    selectedPackages + pkg
                                }
                            }
                            TemplateEditorUninstalledRow(
                                packageName = pkg,
                                isSelected = isSelected,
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
private fun TemplateEditorAppRow(
    app: AppInfo,
    isSelected: Boolean,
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                if (app.isSystem) {
                    TemplateInlineBadge(
                        text = stringResource(R.string.template_editor_badge_system),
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
private fun TemplateEditorUninstalledRow(
    packageName: String,
    isSelected: Boolean,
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
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ext.surfaceHigh)
                .border(0.5.dp, ext.border, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_apps),
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = packageName,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            TemplateInlineBadge(
                text = stringResource(R.string.template_editor_badge_not_installed),
                color = ext.warning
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
private fun TemplateInlineBadge(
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
private fun TemplateFilterChipItem(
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
