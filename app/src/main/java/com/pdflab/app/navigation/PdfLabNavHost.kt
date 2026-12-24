package com.pdflab.app.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.IncomingShare
import com.pdflab.app.core.ShareIntentRouter
import com.pdflab.app.feature.catalog.ToolCatalog
import com.pdflab.app.feature.catalog.ToolCategory
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.feature.category.CategoryScreen
import com.pdflab.app.feature.convert.ConvertToolScreen
import com.pdflab.app.feature.home.HomeScreen
import com.pdflab.app.feature.home.HomeViewModel
import com.pdflab.app.feature.home.ToolRowCard
import com.pdflab.app.feature.image.ImageToolScreen
import com.pdflab.app.feature.pdf.PdfOrganizeScreen
import com.pdflab.app.feature.pdf.PdfScanScreen
import com.pdflab.app.feature.pdf.PdfSignScreen
import com.pdflab.app.feature.pdf.PdfStandardToolScreen
import com.pdflab.app.feature.qr.QrToolScreen
import com.pdflab.app.ui.theme.PdfLabSpacing

object Routes {
    const val HOME = "home"
    const val CATEGORY = "category/{category}"
    const val TOOL = "tool/{toolId}"
    fun category(cat: ToolCategory) = "category/${cat.name}"
    fun tool(toolId: String) = "tool/$toolId"
}

@Composable
fun PdfLabNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(container.preferences, container.recents)
    )
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val incomingShare by container.incomingShare.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        enterTransition = { fadeIn(animationSpec = tween(180)) },
        exitTransition = { fadeOut(animationSpec = tween(140)) }
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                state = homeState,
                onSearchChange = homeViewModel::onSearchQueryChange,
                onCycleTheme = homeViewModel::onCycleTheme,
                onOpenCategory = { category ->
                    navController.navigate(Routes.category(category))
                },
                onOpenTool = { tool ->
                    navController.navigate(Routes.tool(tool.id))
                },
                onToggleFavorite = homeViewModel::onToggleFavorite,
                onRemoveRecent = homeViewModel::onRemoveRecent,
                onClearRecents = homeViewModel::onClearRecents
            )
        }

        composable(
            route = Routes.CATEGORY,
            arguments = listOf(navArgument("category") { type = NavType.StringType })
        ) { entry ->
            val name = entry.arguments?.getString("category")
            val category = ToolCategory.entries.firstOrNull { it.name == name } ?: ToolCategory.PDF
            CategoryScreen(
                category = category,
                favoriteIds = homeState.favoriteIds,
                onBack = { navController.popBackStack() },
                onOpenTool = { tool ->
                    navController.navigate(Routes.tool(tool.id))
                },
                onToggleFavorite = homeViewModel::onToggleFavorite
            )
        }

        composable(
            route = Routes.TOOL,
            arguments = listOf(navArgument("toolId") { type = NavType.StringType })
        ) { entry ->
            val toolId = entry.arguments?.getString("toolId").orEmpty()
            val tool = ToolCatalog.findById(toolId) ?: return@composable
            val isFav = tool.id in homeState.favoriteIds
            val toggleFav = { homeViewModel.onToggleFavorite(tool.id) }
            val onBack: () -> Unit = { navController.popBackStack() }

            when {
                tool.id == ToolIds.QR_GENERATE || tool.id == ToolIds.QR_SCAN -> QrToolScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                tool.category == ToolCategory.IMAGE -> ImageToolScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                tool.category == ToolCategory.CONVERT -> ConvertToolScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                tool.id == ToolIds.PDF_ORGANIZE -> PdfOrganizeScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                tool.id == ToolIds.PDF_SIGN -> PdfSignScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                tool.id == ToolIds.PDF_SCAN -> PdfScanScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )

                else -> PdfStandardToolScreen(
                    tool = tool,
                    container = container,
                    isFavorite = isFav,
                    onToggleFavorite = toggleFav,
                    onBack = onBack
                )
            }
        }
    }

    incomingShare?.let { share ->
        IncomingShareSheet(
            share = share,
            favoriteIds = homeState.favoriteIds,
            onDismiss = container::clearIncomingShare,
            onToggleFavorite = homeViewModel::onToggleFavorite,
            onSelectTool = { tool ->
                container.stagePendingToolInput(tool.id, share.uris)
                container.clearIncomingShare()
                navController.navigate(Routes.tool(tool.id))
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IncomingShareSheet(
    share: IncomingShare,
    favoriteIds: Set<String>,
    onDismiss: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectTool: (ToolDefinition) -> Unit
) {
    val matching = remember(share) { ShareIntentRouter.matchingTools(share) }
    val subtitle = if (share.uris.size == 1) {
        share.displayNames.firstOrNull().orEmpty()
    } else {
        stringResource(R.string.share_sheet_files_count, share.uris.size)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PdfLabSpacing.ScreenHorizontal)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.share_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            if (matching.isEmpty()) {
                Text(
                    text = stringResource(R.string.share_sheet_no_tools),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(matching, key = { it.id }) { tool ->
                        ToolRowCard(
                            tool = tool,
                            isFavorite = tool.id in favoriteIds,
                            onOpen = { onSelectTool(tool) },
                            onToggleFavorite = { onToggleFavorite(tool.id) }
                        )
                    }
                }
            }
        }
    }
}
