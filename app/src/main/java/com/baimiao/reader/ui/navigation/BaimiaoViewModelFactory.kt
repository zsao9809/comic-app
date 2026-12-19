package com.baimiao.reader.ui.navigation

import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.navigation.NavBackStackEntry
import com.baimiao.reader.AppContainer
import com.baimiao.reader.ui.screens.details.DetailsViewModel
import com.baimiao.reader.ui.screens.downloads.DownloadsViewModel
import com.baimiao.reader.ui.screens.explore.ExploreViewModel
import com.baimiao.reader.ui.screens.history.HistoryViewModel
import com.baimiao.reader.ui.screens.home.HomeViewModel
import com.baimiao.reader.ui.screens.library.LibraryViewModel
import com.baimiao.reader.ui.screens.profile.ProfileViewModel
import com.baimiao.reader.ui.screens.reader.ReaderViewModel
import com.baimiao.reader.ui.screens.search.SearchResultsViewModel
import com.baimiao.reader.ui.screens.settings.SettingsViewModel
import com.baimiao.reader.ui.screens.settings.SourceSpeedTestViewModel
import com.baimiao.reader.ui.screens.settings.SourceViewModel
import com.baimiao.reader.ui.screens.settings.SyncConfigViewModel
import com.baimiao.reader.ui.screens.settings.SyncViewModel

class BaimiaoViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val savedStateHandle = extras.createSavedStateHandle()
        val viewModel: ViewModel = when {
            modelClass.isAssignableFrom(HomeViewModel::class.java) -> HomeViewModel(
                catalogRepository = container.catalogRepository,
                libraryRepository = container.libraryRepository,
                readingRepository = container.readingRepository,
                settingsRepository = container.settingsRepository,
            )
            modelClass.isAssignableFrom(ExploreViewModel::class.java) -> {
                // Navigation hand-offs are written to the destination entry's savedStateHandle,
                // which is a different instance from the one provided to the ViewModel via Extras.
                // Move every one-shot key across before ExploreViewModel consumes them in init.
                (extras[SAVED_STATE_REGISTRY_OWNER_KEY] as? NavBackStackEntry)
                    ?.savedStateHandle
                    ?.let { entryHandle ->
                        listOf(
                            Destinations.ARG_AUTHOR_QUERY,
                            Destinations.ARG_SEARCH_QUERY,
                            Destinations.ARG_SEARCH_SOURCE_ID,
                            Destinations.ARG_AUTHOR_SOURCE_ID,
                            Destinations.ARG_FOCUS_SEARCH,
                        ).forEach { key ->
                            val value = entryHandle.remove<Any?>(key)
                            if (value != null) savedStateHandle[key] = value
                        }
                    }
                ExploreViewModel(
                    catalogRepository = container.catalogRepository,
                    settingsRepository = container.settingsRepository,
                    searchHistoryRepository = container.searchHistoryRepository,
                    savedStateHandle = savedStateHandle,
                )
            }
            modelClass.isAssignableFrom(LibraryViewModel::class.java) -> LibraryViewModel(
                libraryRepository = container.libraryRepository,
                catalogRepository = container.catalogRepository,
            )
            modelClass.isAssignableFrom(ProfileViewModel::class.java) -> ProfileViewModel(
                readingRepository = container.readingRepository,
                downloadRepository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
                sources = container.sourceRegistry,
            )
            modelClass.isAssignableFrom(DetailsViewModel::class.java) -> DetailsViewModel(
                savedStateHandle = savedStateHandle,
                catalogRepository = container.catalogRepository,
                libraryRepository = container.libraryRepository,
                readingRepository = container.readingRepository,
                downloadRepository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
                sources = container.sourceRegistry,
            )
            modelClass.isAssignableFrom(SearchResultsViewModel::class.java) -> SearchResultsViewModel(
                savedStateHandle = savedStateHandle,
                catalogRepository = container.catalogRepository,
                searchHistoryRepository = container.searchHistoryRepository,
                sources = container.sourceRegistry,
            )
            modelClass.isAssignableFrom(ReaderViewModel::class.java) -> ReaderViewModel(
                savedStateHandle = savedStateHandle,
                catalogRepository = container.catalogRepository,
                readingRepository = container.readingRepository,
                downloadRepository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
                imagePrefetcher = container.readerImagePrefetcher,
                progressWriter = container.readerProgressWriter,
            )
            modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                settingsRepository = container.settingsRepository,
                imageLoader = container.imageLoader,
                searchHistoryRepository = container.searchHistoryRepository,
                readingRepository = container.readingRepository,
                sources = container.sourceRegistry,
            )
            modelClass.isAssignableFrom(SourceViewModel::class.java) -> SourceViewModel(
                registry = container.sourceRegistry,
                settingsRepository = container.settingsRepository,
            )
            modelClass.isAssignableFrom(SourceSpeedTestViewModel::class.java) -> SourceSpeedTestViewModel(
                savedStateHandle = savedStateHandle,
                registry = container.sourceRegistry,
                settingsRepository = container.settingsRepository,
                prober = container.sourceSpeedTester,
            )
            modelClass.isAssignableFrom(HistoryViewModel::class.java) -> HistoryViewModel(
                readingRepository = container.readingRepository,
                time = container.time,
            )
            modelClass.isAssignableFrom(DownloadsViewModel::class.java) -> DownloadsViewModel(
                repository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
            )
            modelClass.isAssignableFrom(SyncViewModel::class.java) -> SyncViewModel(
                syncCoordinator = container.syncManager,
            )
            modelClass.isAssignableFrom(SyncConfigViewModel::class.java) -> SyncConfigViewModel(
                syncCoordinator = container.syncManager,
            )
            else -> error("Unknown ViewModel class: ${modelClass.name}")
        }
        return viewModel as T
    }
}
