package org.fossify.messages.scheduled.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.fossify.messages.scheduled.ui.theme.AppTheme

class ScheduledTextsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { AppRoot() } }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("schedules", "Schedules", Icons.Outlined.CalendarMonth),
    Tab("sources", "Sources", Icons.Outlined.ChatBubbleOutline),
    Tab("recipients", "Recipients", Icons.Outlined.Group),
    Tab("sent", "Sent", Icons.AutoMirrored.Outlined.Send),
    Tab("activity", "Activity", Icons.Outlined.History),
)

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    LaunchedEffect(Unit) { vm.rescheduleAll() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val idArg = listOf(navArgument("id") { type = NavType.LongType })
        NavHost(nav, startDestination = "schedules", modifier = Modifier.padding(padding)) {
            composable("schedules") {
                SchedulesScreen(vm, onOpen = { nav.navigate("schedule/$it") })
            }
            composable("schedule/{id}", arguments = idArg) { entry ->
                ScheduleEditScreen(vm, entry.arguments?.getLong("id") ?: 0L, onDone = { nav.popBackStack() })
            }
            composable("sources") {
                SourcesScreen(vm, onOpen = { nav.navigate("source/$it") })
            }
            composable("source/{id}", arguments = idArg) { entry ->
                SourceEditScreen(vm, entry.arguments?.getLong("id") ?: 0L, onDone = { nav.popBackStack() })
            }
            composable("recipients") {
                RecipientsScreen(vm, onOpen = { nav.navigate("group/$it") })
            }
            composable("activity") {
                ActivityScreen(vm)
            }
            composable("sent") {
                SentScreen(vm)
            }
            composable("group/{id}", arguments = idArg) { entry ->
                GroupEditScreen(vm, entry.arguments?.getLong("id") ?: 0L, onDone = { nav.popBackStack() })
            }
        }
    }
}
