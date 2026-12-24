package com.pdflab.app.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pdflab.app.core.AppContainer
import com.pdflab.app.feature.catalog.ToolCatalog
import com.pdflab.app.feature.catalog.ToolCategory
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.feature.category.CategoryScreen
import com.pdflab.app.feature.convert.ConvertToolScreen
import com.pdflab.app.feature.home.HomeScreen
import com.pdflab.app.feature.home.HomeViewModel
import com.pdflab.app.feature.image.ImageToolScreen
import com.pdflab.app.feature.pdf.PdfOrganizeScreen
import com.pdflab.app.feature.pdf.PdfScanScreen
import com.pdflab.app.feature.pdf.PdfSignScreen
import com.pdflab.app.feature.pdf.PdfStandardToolScreen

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
        factory = HomeViewModel.factory(container.preferences)
    )
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()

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
                onToggleFavorite = homeViewModel::onToggleFavorite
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
}
