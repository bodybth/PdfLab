package com.pdflab.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pdflab.app.core.PreferencesStore
import com.pdflab.app.core.ThemeMode
import com.pdflab.app.feature.catalog.ToolCatalog
import com.pdflab.app.feature.catalog.ToolDefinition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RecentFileItem(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val filePath: String
)

data class HomeUiState(
    val searchQuery: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val favoriteIds: Set<String> = emptySet(),
    val favoriteTools: List<ToolDefinition> = emptyList(),
    val recentFiles: List<RecentFileItem> = emptyList()
)

class HomeViewModel(
    private val preferences: PreferencesStore
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<HomeUiState> = combine(
        searchQuery,
        preferences.themeMode,
        preferences.favoriteToolIds
    ) { query, theme, favIds ->
        HomeUiState(
            searchQuery = query,
            themeMode = theme,
            favoriteIds = favIds,
            favoriteTools = ToolCatalog.tools.filter { it.id in favIds }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun onCycleTheme() {
        val current = uiState.value.themeMode
        viewModelScope.launch {
            preferences.cycleThemeMode(current)
        }
    }

    fun onToggleFavorite(toolId: String) {
        viewModelScope.launch {
            preferences.toggleFavorite(toolId)
        }
    }

    companion object {
        fun factory(preferences: PreferencesStore): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(preferences) as T
                }
            }
    }
}
