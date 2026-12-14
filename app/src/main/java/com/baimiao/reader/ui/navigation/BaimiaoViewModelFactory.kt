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
import com.baimiao.reader.ui.screens.settings.SettingsViewModel
import com.baimiao.reader.ui.screens.settings.SourceViewModel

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
                // MainNavigation writes the one-shot author query to the destination entry's
                // savedStateHandle. That handle is a different instance from the one created for
                // this ViewModel via Extras, so move the value across before the ViewModel reads
                // (and removes) it in its constructor.
                (extras[SAVED_STATE_REGISTRY_OWNER_KEY] as? NavBackStackEntry)
                    ?.savedStateHandle
                    ?.remove<String>(Destinations.ARG_AUTHOR_QUERY)
                    ?.let { query -> savedStateHandle[Destinations.ARG_AUTHOR_QUERY] = query }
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
            modelClass.isAssignableFrom(ReaderViewModel::class.java) -> ReaderViewModel(
                savedStateHandle = savedStateHandle,
                catalogRepository = container.catalogRepository,
                readingRepository = container.readingRepository,
                downloadRepository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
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
            modelClass.isAssignableFrom(HistoryViewModel::class.java) -> HistoryViewModel(
                readingRepository = container.readingRepository,
                time = container.time,
            )
            modelClass.isAssignableFrom(DownloadsViewModel::class.java) -> DownloadsViewModel(
                repository = container.downloadRepository,
                settingsRepository = container.settingsRepository,
            )
            else -> error("Unknown ViewModel class: ${modelClass.name}")
        }
        return viewModel as T
    }
}
