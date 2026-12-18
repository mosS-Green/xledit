package com.xledit.app.presentation.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.xledit.app.presentation.form.FormDetailScreen
import com.xledit.app.presentation.home.HomeScreen
import com.xledit.app.presentation.settings.CrashLogScreen
import com.xledit.app.presentation.settings.SettingsScreen
import com.xledit.app.presentation.workbook.WorkbookHost

@Composable
fun AppNavHost(
    navController: NavHostController,
    prefilledGoogleLink: String?,
    onClearPrefilledGoogleLink: () -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        enterTransition = { fadeIn() + slideInHorizontally { it / 12 } },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { fadeOut() + slideOutHorizontally { it / 12 } }
    ) {
        composable<HomeRoute> {
            HomeScreen(
                prefilledGoogleLink = prefilledGoogleLink,
                onClearPrefilledGoogleLink = onClearPrefilledGoogleLink,
                onOpenWorkbook = { projectId ->
                    navController.navigate(WorkbookRoute(projectId))
                },
                onOpenSettings = {
                    navController.navigate(SettingsRoute)
                },
                onOpenCrashLog = {
                    navController.navigate(CrashLogRoute)
                }
            )
        }

        composable<WorkbookRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<WorkbookRoute>()
            WorkbookHost(
                projectId = route.projectId,
                onBack = { navController.popBackStack() },
                onOpenFormDetail = { sheetIndex, rowId ->
                    navController.navigate(
                        FormDetailRoute(
                            projectId = route.projectId,
                            sheetIndex = sheetIndex,
                            rowId = rowId
                        )
                    )
                },
                onOpenSettings = { navController.navigate(SettingsRoute) }
            )
        }

        composable<FormDetailRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<FormDetailRoute>()
            FormDetailScreen(
                projectId = route.projectId,
                sheetIndex = route.sheetIndex,
                initialRowId = route.rowId,
                onBack = { navController.popBackStack() }
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenCrashLog = { navController.navigate(CrashLogRoute) }
            )
        }

        composable<CrashLogRoute> {
            CrashLogScreen(onBack = { navController.popBackStack() })
        }
    }
}
