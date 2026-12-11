package com.baimiao.reader.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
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
            modelClass.isAssignableFrom(ExploreViewModel::class.java) -> ExploreViewModel(
                catalogRepository = container.catalogRepository,
                settingsRepository = container.settingsRepository,
                searchHistoryRepository = container.searchHistoryRepository,
            )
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
