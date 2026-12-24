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
import com.pdflab.app.feature.catalog.ToolCategory
import com.pdflab.app.feature.category.CategoryScreen
import com.pdflab.app.feature.home.HomeScreen
import com.pdflab.app.feature.home.HomeViewModel

object Routes {
    const val HOME = "home"
    const val CATEGORY = "category/{category}"
    fun category(cat: ToolCategory) = "category/${cat.name}"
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
                    navController.navigate("tool/${tool.id}")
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
                    navController.navigate("tool/${tool.id}")
                },
                onToggleFavorite = homeViewModel::onToggleFavorite
            )
        }
    }
}
