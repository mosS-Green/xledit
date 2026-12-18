package com.xledit.app.di

import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.dispatchers.DefaultAppDispatchers
import com.xledit.app.data.google.DriveApi
import com.xledit.app.data.google.GoogleAuthClient
import com.xledit.app.data.repository.ExportRepositoryImpl
import com.xledit.app.data.repository.GoogleSheetsRepositoryImpl
import com.xledit.app.data.repository.ProjectRepositoryImpl
import com.xledit.app.data.repository.WorkbookRepositoryImpl
import com.xledit.app.data.storage.ProjectStore
import com.xledit.app.data.storage.SafAccess
import com.xledit.app.data.storage.SettingsStore
import com.xledit.app.data.storage.WorkingCopyStore
import com.xledit.app.domain.engine.WorkbookSession
import com.xledit.app.domain.repository.ExportRepository
import com.xledit.app.domain.repository.GoogleSheetsRepository
import com.xledit.app.domain.repository.ProjectRepository
import com.xledit.app.domain.repository.SettingsRepository
import com.xledit.app.domain.repository.WorkbookRepository
import com.xledit.app.domain.usecase.AddRowUseCase
import com.xledit.app.domain.usecase.ApplyFilterSortUseCase
import com.xledit.app.domain.usecase.DeleteColumnsUseCase
import com.xledit.app.domain.usecase.DeleteHiddenRowsUseCase
import com.xledit.app.domain.usecase.DeleteRowsUseCase
import com.xledit.app.domain.usecase.DeleteVisibleRowsUseCase
import com.xledit.app.domain.usecase.EditCellUseCase
import com.xledit.app.domain.usecase.ExportWorkbookUseCase
import com.xledit.app.domain.usecase.ImportFromGoogleLinkUseCase
import com.xledit.app.domain.usecase.ImportFromUriUseCase
import com.xledit.app.domain.usecase.ManageProjectUseCase
import com.xledit.app.domain.usecase.ObserveProjectsUseCase
import com.xledit.app.domain.usecase.ObserveSettingsUseCase
import com.xledit.app.domain.usecase.OpenWorkbookUseCase
import com.xledit.app.domain.usecase.RefreshGoogleSheetUseCase
import com.xledit.app.domain.usecase.SaveToSourceUseCase
import com.xledit.app.domain.usecase.SetColumnFormatUseCase
import com.xledit.app.domain.usecase.SetFilterSortUseCase
import com.xledit.app.domain.usecase.SetHeaderConfigUseCase
import com.xledit.app.domain.usecase.UndoRedoUseCase
import com.xledit.app.domain.usecase.UploadToGoogleSheetsUseCase
import com.xledit.app.presentation.home.HomeViewModel
import com.xledit.app.presentation.settings.SettingsViewModel
import com.xledit.app.presentation.workbook.WorkbookViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val appModule = module {
    single<AppDispatchers> { DefaultAppDispatchers() }

    // Storage & platform services
    single { ProjectStore(androidContext()) }
    single { WorkingCopyStore(androidContext()) }
    single { SafAccess(androidContext()) }
    single<SettingsRepository> { SettingsStore(androidContext()) }
    single { DriveApi() }
    single { GoogleAuthClient(androidContext()) }

    // Repositories
    single<ProjectRepository> { ProjectRepositoryImpl(get(), get(), get(), get()) }
    single<WorkbookRepository> { WorkbookRepositoryImpl(androidContext(), get(), get(), get(), get()) }
    single<ExportRepository> { ExportRepositoryImpl(androidContext(), get(), get()) }
    single<GoogleSheetsRepository> { GoogleSheetsRepositoryImpl(androidContext(), get(), get(), get(), get(), get()) }

    // Session & use cases
    single { WorkbookSession(get(), get(), get()) }
    factory { ObserveProjectsUseCase(get()) }
    factory { ImportFromUriUseCase(get()) }
    factory { ImportFromGoogleLinkUseCase(get()) }
    factory { OpenWorkbookUseCase(get()) }
    factory { ApplyFilterSortUseCase(get()) }
    factory { EditCellUseCase(get()) }
    factory { SetColumnFormatUseCase(get()) }
    factory { SetHeaderConfigUseCase(get()) }
    factory { SetFilterSortUseCase(get()) }
    factory { AddRowUseCase(get()) }
    factory { DeleteRowsUseCase(get()) }
    factory { DeleteColumnsUseCase(get()) }
    factory { DeleteHiddenRowsUseCase(get(), get()) }
    factory { DeleteVisibleRowsUseCase(get(), get()) }
    factory { UndoRedoUseCase(get()) }
    factory { SaveToSourceUseCase(get(), get()) }
    factory { ExportWorkbookUseCase(get()) }
    factory { UploadToGoogleSheetsUseCase(get()) }
    factory { RefreshGoogleSheetUseCase(get(), get()) }
    factory { ManageProjectUseCase(get()) }
    factory { ObserveSettingsUseCase(get()) }

    // ViewModels
    viewModel { HomeViewModel(get(), get(), get(), get(), get()) }
    viewModel { (projectId: String) ->
        WorkbookViewModel(
            projectId = projectId,
            session = get(),
            openWorkbook = get(),
            applyFilterSort = get(),
            editCell = get(),
            setColumnFormat = get(),
            setHeaderConfig = get(),
            setFilterSort = get(),
            addRow = get(),
            deleteRows = get(),
            deleteColumns = get(),
            deleteHiddenRows = get(),
            deleteVisibleRows = get(),
            undoRedo = get(),
            saveToSource = get(),
            exportWorkbook = get(),
            uploadToGoogleSheets = get(),
            refreshGoogleSheet = get(),
            manageProject = get(),
            observeSettings = get(),
            dispatchers = get()
        )
    }
    viewModel { SettingsViewModel(get()) }
}
