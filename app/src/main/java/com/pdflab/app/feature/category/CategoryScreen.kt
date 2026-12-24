package com.pdflab.app.feature.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pdflab.app.R
import com.pdflab.app.feature.catalog.ToolCatalog
import com.pdflab.app.feature.catalog.ToolCategory
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.home.ToolRowCard
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.theme.PdfLabSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    category: ToolCategory,
    favoriteIds: Set<String>,
    onBack: () -> Unit,
    onOpenTool: (ToolDefinition) -> Unit,
    onToggleFavorite: (String) -> Unit
) {
    val tools = ToolCatalog.toolsIn(category)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Text(
                        text = stringResource(category.titleRes),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back_cd)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = PdfLabSpacing.ScreenHorizontal,
                vertical = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(PdfLabSpacing.ItemGap)
        ) {
            if (tools.isEmpty()) {
                item {
                    CalmCard {
                        Text(
                            text = stringResource(category.descriptionRes),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.category_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            } else {
                items(tools, key = { it.id }) { tool ->
                    ToolRowCard(
                        tool = tool,
                        isFavorite = tool.id in favoriteIds,
                        onOpen = { onOpenTool(tool) },
                        onToggleFavorite = { onToggleFavorite(tool.id) }
                    )
                }
            }
        }
    }
}
