/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import com.cleansweep.R
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.navigation.navigation
import com.cleansweep.ui.screens.duplicates.DuplicatesScreen
import com.cleansweep.ui.screens.duplicates.GroupDetailsScreen
import com.cleansweep.ui.screens.duplicates.DuplicatesViewModel
import com.cleansweep.ui.screens.onboarding.OnboardingScreen
import com.cleansweep.ui.screens.osslicenses.OpenSourceLicensesScreen
import com.cleansweep.ui.screens.session.SessionSetupScreen
import com.cleansweep.ui.screens.session.SessionSetupViewModel
import com.cleansweep.ui.screens.settings.SettingsScreen
import com.cleansweep.ui.screens.storage.StorageScreen
import com.cleansweep.ui.screens.swiper.SwiperScreen
import com.cleansweep.ui.screens.trash.TrashScreen
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException

// A constant for the new nested graph route.
const val DUPLICATES_GRAPH_ROUTE = "duplicates_graph"
// The ONLY deep link in the app: exact path, no arguments, used by the duplicate-scan
// result notification with an explicit package. The manifest intent-filter for it must
// stay non-BROWSABLE; never add deep links to swiper/group-details or with arguments,
// as those routes lead straight to destructive actions.
private const val DEEP_LINK_URI_BASE = "app://com.cleansweep"
const val RESET_SEARCH_RESULT_KEY = "reset_search_result"

private const val MAX_BUCKET_IDS = 256
private const val MAX_ENCODED_ARG_LENGTH = 65_536
private const val MAX_BUCKET_ID_LENGTH = 4_096
private const val MAX_GROUP_ID_LENGTH = 512

/** Decodes bucket ids from a nav argument, failing closed (empty list) on any malformed input. */
private fun decodeBucketIds(encodedBucketIds: String?): List<String> {
    if (encodedBucketIds.isNullOrEmpty() || encodedBucketIds.length > MAX_ENCODED_ARG_LENGTH) {
        return emptyList()
    }
    return try {
        URLDecoder.decode(encodedBucketIds, StandardCharsets.UTF_8.toString())
            .split("|")
            .take(MAX_BUCKET_IDS)
            .map { encodedPath ->
                String(
                    android.util.Base64.decode(encodedPath, android.util.Base64.URL_SAFE),
                    StandardCharsets.UTF_8
                )
            }
            .filter { it.isNotBlank() && it.length <= MAX_BUCKET_ID_LENGTH && it.none(Char::isISOControl) }
            .distinct()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }
}

/** Decodes a group id, returning empty string instead of crashing on malformed %-escapes. */
private fun decodeGroupId(encodedGroupId: String?): String {
    if (encodedGroupId.isNullOrEmpty() || encodedGroupId.length > MAX_GROUP_ID_LENGTH) return ""
    return try {
        URLDecoder.decode(encodedGroupId, StandardCharsets.UTF_8.toString())
            .takeIf { it.none(Char::isISOControl) } ?: ""
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }
}

sealed class Screen(val route: String) {
    object Onboarding : Screen("onboarding")
    object SessionSetup : Screen("session_setup?forceRefresh={forceRefresh}") {
        fun createRoute(forceRefresh: Boolean = false): String {
            return "session_setup?forceRefresh=$forceRefresh"
        }
    }
    object Swiper : Screen("swiper/{bucketIds}") {
        fun createRoute(bucketIds: List<String>): String {
            val distinctIds = bucketIds.filter { it.isNotBlank() }.distinct()
            require(distinctIds.size <= MAX_BUCKET_IDS) {
                "Too many folders selected (max $MAX_BUCKET_IDS)"
            }
            val encodedPaths = distinctIds.joinToString("|") { path ->
                // Using standard Base64 encoding for paths
                android.util.Base64.encodeToString(
                    path.toByteArray(StandardCharsets.UTF_8),
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
                )
            }
            return "swiper/${URLEncoder.encode(encodedPaths, StandardCharsets.UTF_8.toString())}"
        }
    }
    object Settings : Screen("settings")
    object Libraries: Screen("libraries") // New screen for licenses
    // Bonifica screens. No deep links on purpose: trash can purge
    // permanently, so it must only be reachable by in-app navigation.
    object Trash : Screen("trash")
    object Storage : Screen("storage")

    // Routes for the duplicates feature, now part of a nested graph
    object Duplicates : Screen("duplicates_overview")
    object GroupDetails : Screen("duplicates_group_details/{groupId}") {
        fun createRoute(groupId: String): String {
            // Encode the group ID to be safe for navigation
            val encodedGroupId = URLEncoder.encode(groupId, StandardCharsets.UTF_8.toString())
            return "duplicates_group_details/$encodedGroupId"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    windowSizeClass: WindowSizeClass,
    startDestination: String = Screen.Onboarding.route
) {
    val context = LocalContext.current
    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                onComplete = {
                    navController.navigate(Screen.SessionSetup.createRoute(forceRefresh = true)) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = Screen.SessionSetup.route,
            arguments = listOf(navArgument("forceRefresh") {
                type = NavType.BoolType
                defaultValue = false
            })
        ) { backStackEntry ->
            val viewModel = hiltViewModel<SessionSetupViewModel>()

            val result by backStackEntry
                .savedStateHandle
                .getStateFlow(RESET_SEARCH_RESULT_KEY, false)
                .collectAsStateWithLifecycle()

            LaunchedEffect(result) {
                if (result) {
                    viewModel.handleResetResult()
                }
            }

            // Returning from the swiper (or settings) recomposes this
            // destination: refresh month counts/state so applied and
            // pending decisions show immediately, without a mode switch.
            // Cheap in the ViewModel (R7): regroup from cache, rescan
            // MediaStore only if the cache is absent, stale after an
            // apply, or older than its TTL; rotation is a no-op regroup.
            LaunchedEffect(Unit) {
                viewModel.refreshMonthSessions()
            }

            SessionSetupScreen(
                windowSizeClass = windowSizeClass,
                onStartSession = { bucketIds ->
                    if (bucketIds.filter { it.isNotBlank() }.distinct().size > MAX_BUCKET_IDS) {
                        // Declared, never silently truncated.
                        Toast.makeText(
                            context,
                            context.getString(R.string.too_many_folders_selected, MAX_BUCKET_IDS),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        viewModel.saveSelectedBucketsPreference()
                        navController.navigate(Screen.Swiper.createRoute(bucketIds)) { launchSingleTop = true }
                    }
                },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
                // Navigate to the start of the new duplicates graph
                onNavigateToDuplicates = { navController.navigate(DUPLICATES_GRAPH_ROUTE) { launchSingleTop = true } },
                onNavigateToTrash = { navController.navigate(Screen.Trash.route) { launchSingleTop = true } },
                onNavigateToStorage = { navController.navigate(Screen.Storage.route) { launchSingleTop = true } },
                viewModel = viewModel
            )
        }

        composable(
            route = Screen.Swiper.route,
            arguments = listOf(navArgument("bucketIds") { type = NavType.StringType })
        ) { backStackEntry ->
            val bucketIds = decodeBucketIds(backStackEntry.arguments?.getString("bucketIds"))

            SwiperScreen(
                windowSizeClass = windowSizeClass,
                bucketIds = bucketIds,
                onNavigateUp = { navController.navigateUp() },
                onNavigateUpAndReset = {
                    navController.previousBackStackEntry
                        ?.savedStateHandle
                        ?.set(RESET_SEARCH_RESULT_KEY, true)
                    navController.popBackStack()
                },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
                onNavigateToDuplicates = { navController.navigate(DUPLICATES_GRAPH_ROUTE) { launchSingleTop = true } }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onNavigateUp = { navController.navigateUp() },
                onNavigateToLibraries = { navController.navigate(Screen.Libraries.route) }
            )
        }

        composable(Screen.Libraries.route) {
            OpenSourceLicensesScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }

        composable(Screen.Trash.route) {
            TrashScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }

        composable(Screen.Storage.route) {
            StorageScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }

        // --- Duplicates Nested Navigation Graph ---
        navigation(
            startDestination = Screen.Duplicates.route,
            route = DUPLICATES_GRAPH_ROUTE
        ) {
            // Duplicates Overview Screen
            composable(
                route = Screen.Duplicates.route,
                deepLinks = listOf(
                    navDeepLink { uriPattern = "$DEEP_LINK_URI_BASE/$DUPLICATES_GRAPH_ROUTE" }
                )
            ) { navBackStackEntry ->
                val parentEntry = remember(navBackStackEntry) {
                    navController.getBackStackEntry(DUPLICATES_GRAPH_ROUTE)
                }
                val viewModel = hiltViewModel<DuplicatesViewModel>(parentEntry)

                DuplicatesScreen(
                    viewModel = viewModel,
                    onNavigateUp = { navController.navigateUp() },
                    onNavigateToGroup = { groupId ->
                        navController.navigate(Screen.GroupDetails.createRoute(groupId)) { launchSingleTop = true }
                    },
                    onNavigateToSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } }
                )
            }

            // Group Details Screen
            composable(
                route = Screen.GroupDetails.route,
                arguments = listOf(navArgument("groupId") { type = NavType.StringType })
            ) { navBackStackEntry ->
                val parentEntry = remember(navBackStackEntry) {
                    navController.getBackStackEntry(DUPLICATES_GRAPH_ROUTE)
                }
                val viewModel = hiltViewModel<DuplicatesViewModel>(parentEntry)
                val groupId = decodeGroupId(navBackStackEntry.arguments?.getString("groupId"))

                GroupDetailsScreen(
                    viewModel = viewModel,
                    groupId = groupId,
                    onNavigateUp = { navController.navigateUp() }
                )
            }
        }
    }
}
