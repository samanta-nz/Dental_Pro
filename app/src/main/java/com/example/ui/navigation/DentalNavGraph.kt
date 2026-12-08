package com.example.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.navigation.navigation
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import android.net.Uri
import com.example.ui.screens.PatientDetailRoute
import com.example.ui.DentalViewModel
import com.example.feature.auth.UserRole
import com.example.ui.screens.AccessDeniedScreen
import com.example.ui.screens.AppointmentsScreen
import com.example.ui.screens.BankAccountsManagerScreen
import com.example.ui.screens.ChequesManagerScreen
import com.example.ui.screens.ClinicSettingsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ExpensesScreen
import com.example.ui.screens.LabsScreen
import com.example.ui.screens.MaintenanceScreen
import com.example.ui.screens.MoreModulesGridScreen
import com.example.ui.screens.PatientsScreen
import com.example.ui.screens.PersonalScreen
import com.example.ui.screens.ReportsCenterScreen
import com.example.ui.screens.StaffManagementScreen
import com.example.ui.screens.TemplatesManagerScreen
import com.example.ui.screens.VendorsScreen

sealed class DentalRoute(val route: String) {
    object Dashboard : DentalRoute("dashboard")
    object Patients : DentalRoute("patients")
    object PatientDetail : DentalRoute("patient/{patientSyncId}?section={section}") {
        fun createRoute(patientSyncId: String, section: String = "overview") =
            "patient/${Uri.encode(patientSyncId)}?section=${Uri.encode(section)}"
    }
    object Appointments : DentalRoute("appointments")
    object More : DentalRoute("more")
    object Vendors : DentalRoute("vendors")
    object Labs : DentalRoute("labs")
    object Maintenance : DentalRoute("maintenance")
    object Expenses : DentalRoute("expenses")
    object Personal : DentalRoute("personal")
    object DrugTemplates : DentalRoute("drug_templates")
    object Templates : DentalRoute("templates")
    object Bank : DentalRoute("bank")
    object Cheques : DentalRoute("cheques")
    object Reports : DentalRoute("reports")
    object Settings : DentalRoute("settings")
    object ExclusiveSettings : DentalRoute("exclusive_settings")
    object StaffManagement : DentalRoute("staff_management")
    object Account : DentalRoute("account")
    object Onboarding : DentalRoute("onboarding")
}

private const val URI_SCHEME = "dental://app"
internal val moduleRoutes = setOf("vendors", "labs", "maintenance", "expenses", "personal", "drug_templates",
    "templates", "bank", "cheques", "reports", "staff_management", "settings", "exclusive_settings", "account")


private fun NavHostController.backToMore() {
    if (!popBackStack()) navigateToTab(DentalRoute.Dashboard.route)
}

private const val PATIENTS_GRAPH = "patient_workspace"
private const val APPOINTMENTS_GRAPH = "appointment_workspace"
private const val MORE_GRAPH = "modules_workspace"

fun NavDestination?.primaryRoute(): String? = this?.hierarchy?.firstNotNullOfOrNull {
    when (it.route) {
        PATIENTS_GRAPH -> DentalRoute.Patients.route
        APPOINTMENTS_GRAPH -> DentalRoute.Appointments.route
        MORE_GRAPH -> DentalRoute.More.route
        DentalRoute.Dashboard.route -> DentalRoute.Dashboard.route
        else -> null
    }
}

private fun graphRoute(root: String) = when (root) {
    DentalRoute.Patients.route -> PATIENTS_GRAPH
    DentalRoute.Appointments.route -> APPOINTMENTS_GRAPH
    DentalRoute.More.route -> MORE_GRAPH
    else -> root
}

@Composable
fun DentalNavGraph(
    navController: NavHostController,
    viewModel: DentalViewModel,
    modifier: Modifier = Modifier
) {
    val isPersian by viewModel.isPersian.collectAsStateWithLifecycle()
    val userRole by viewModel.currentUserRole.collectAsStateWithLifecycle()
    val access by viewModel.effectivePermissions.collectAsStateWithLifecycle()

    LaunchedEffect(navController) {
        viewModel.navigationRequests.collect { route ->
            if (route == "reset") {
                navController.navigate(DentalRoute.Dashboard.route) {
                    popUpTo(navController.graph.id) { inclusive = false }
                    launchSingleTop = true
                }
            } else if (route in setOf("dashboard", "patients", "appointments", "more")) {
                if (navController.currentDestination?.primaryRoute() != route) navController.navigateToTab(route)
            } else if (route in moduleRoutes || route.startsWith("patient/") || route.startsWith("appointment/")) {
                navController.navigate(route) { launchSingleTop = true }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = DentalRoute.Dashboard.route,
        modifier = modifier.fillMaxSize(),
        enterTransition = { fadeIn(animationSpec = tween(220)) },
        exitTransition = { fadeOut(animationSpec = tween(220)) },
        popEnterTransition = { fadeIn(animationSpec = tween(220)) },
        popExitTransition = { fadeOut(animationSpec = tween(220)) }
    ) {
        composable(
            route = DentalRoute.Dashboard.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/dashboard" },
            )
        ) {
            
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            if (!settings.onboardingCompleted) {
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    navController.navigate(DentalRoute.Onboarding.route) {
                        popUpTo(DentalRoute.Dashboard.route) { inclusive = true }
                    }
                }
            } else {
                DashboardScreen(viewModel)
            }
        }

        navigation(startDestination = DentalRoute.Patients.route, route = PATIENTS_GRAPH) {
        composable(
            route = DentalRoute.Patients.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/patients" },
            )
        ) {
            if (access.canAccessPatients) {
                PatientsScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.PatientDetail.route,
            arguments = listOf(
                navArgument("patientSyncId") { type = NavType.StringType },
                navArgument("section") { type = NavType.StringType; defaultValue = "overview" },
            )
        ) { entry ->
            if (access.canAccessPatients) {
                PatientDetailRoute(
                    viewModel,
                    entry.arguments?.getString("patientSyncId").orEmpty(),
                    entry.arguments?.getString("section").orEmpty(),
                    onBack = { navController.backToMore() }
                )
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }
        }

        navigation(startDestination = DentalRoute.Appointments.route, route = APPOINTMENTS_GRAPH) {
        composable(
            route = DentalRoute.Appointments.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/appointments" },
            )
        ) {
            if (access.canAccessAppointments) {
                AppointmentsScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = "appointment/{appointmentSyncId}",
            arguments = listOf(navArgument("appointmentSyncId") { type = NavType.StringType })
        ) { entry ->
            if (access.canAccessAppointments) {
                AppointmentsScreen(viewModel, openAppointmentSyncId = entry.arguments?.getString("appointmentSyncId"))
            } else AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
        }
        }

        navigation(startDestination = DentalRoute.More.route, route = MORE_GRAPH) {
        composable(
            route = DentalRoute.More.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/more" },
            )
        ) {
            MoreModulesGridScreen(viewModel)
        }

        composable(
            route = DentalRoute.Vendors.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/vendors" },
            )
        ) {
            if (viewModel.hasModuleAccess("vendors")) {
                VendorsScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Labs.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/labs" },
            )
        ) {
            if (viewModel.hasModuleAccess("labs")) {
                LabsScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Maintenance.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/maintenance" },
            )
        ) {
            if (viewModel.hasModuleAccess("maintenance")) {
                MaintenanceScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Expenses.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/expenses" },
            )
        ) {
            if (viewModel.hasModuleAccess("expenses")) {
                ExpensesScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Personal.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/personal" },
            )
        ) {
            if (viewModel.hasModuleAccess("personal")) {
                PersonalScreen(viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        
        composable(
            route = DentalRoute.DrugTemplates.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/drug_templates" },
            )
        ) {
            if (viewModel.hasModuleAccess("templates")) {
                androidx.activity.compose.BackHandler { navController.backToMore() }
                com.example.ui.screens.DrugTemplatesEditorScreen(viewModel = viewModel)
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Templates.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/templates" },
            )
        ) {
            if (access.canAccessSettings) {
                TemplatesManagerScreen(viewModel, isPersian) {
                    navController.backToMore()
                }
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Bank.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/bank" },
            )
        ) {
            if (viewModel.hasModuleAccess("bank")) {
                BankAccountsManagerScreen(viewModel, isPersian) {
                    navController.backToMore()
                }
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Cheques.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/cheques" },
            )
        ) {
            if (viewModel.hasModuleAccess("cheques")) {
                ChequesManagerScreen(viewModel, isPersian) {
                    navController.backToMore()
                }
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Reports.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/reports" },
            )
        ) {
            if (viewModel.hasModuleAccess("reports")) {
                ReportsCenterScreen(viewModel, isPersian) {
                    navController.backToMore()
                }
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.Settings.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/settings" },
            )
        ) {
            if (access.canAccessSettings) {
                ClinicSettingsScreen(
                    viewModel = viewModel,
                    isPersian = isPersian,
                    onNavigateToAccount = { navController.navigate(DentalRoute.Account.route) },
                    onBack = { navController.popBackStack() }
                )
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.ExclusiveSettings.route,
            enterTransition = { fadeIn(animationSpec = tween(300)) },
            exitTransition = { fadeOut(animationSpec = tween(300)) }
        ) {
            if (access.canAccessSettings) {
                com.example.ui.screens.ExclusiveSettingsScreen(
                    viewModel = viewModel,
                    isPersian = isPersian,
                    onBack = { navController.popBackStack() }
                )
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(
            route = DentalRoute.StaffManagement.route,
            deepLinks = listOf(
                navDeepLink { uriPattern = "$URI_SCHEME/staff_management" },
            )
        ) {
            if (viewModel.canManageStaff) {
                StaffManagementScreen(viewModel, isPersian) { navController.backToMore() }
            } else {
                AccessDeniedScreen(userRole, isPersian = isPersian, onBack = { navController.backToMore() })
            }
        }

        composable(route = DentalRoute.Account.route) {
            com.example.ui.screens.AccountScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onLogout = { navController.navigate(DentalRoute.Dashboard.route) { popUpTo(navController.graph.id) { inclusive = false } } }
            )
        }

        }

        composable(route = DentalRoute.Onboarding.route) {
            com.example.ui.screens.OnboardingScreen(
                viewModel = viewModel,
                onComplete = { navController.navigate(DentalRoute.Dashboard.route) { popUpTo(navController.graph.id) { inclusive = false } } }
            )
        }
    }
}

/** Bottom-nav / sibling-module switch: one instance per route, state saved and restored. */
fun NavHostController.navigateToTab(route: String) {
    navigate(graphRoute(route)) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}
