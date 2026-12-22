package com.recall.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.recall.app.data.Repository
import com.recall.app.data.ThemeMode
import com.recall.app.scheduler.Kind
import com.recall.app.ui.library.AddEditScreen
import com.recall.app.ui.library.LibraryScreen
import com.recall.app.ui.library.LibraryView
import com.recall.app.ui.library.LibraryViewModel
import com.recall.app.ui.library.TopicDetailScreen
import com.recall.app.ui.library.TopicDetailViewModel
import com.recall.app.ui.today.TodayScreen
import com.recall.app.ui.today.TodayViewModel
import kotlinx.coroutines.launch

object Args {
    const val VIEW = "view"
    const val ID = "id"
    const val TOPIC_ID = "topicId"
    const val KIND = "kind"
    const val SYSTEM_ID = "systemId"
    const val PARENT_ID = "parentId"
    const val OPEN_EXPORT = "openExport"
}

object Routes {
    const val TODAY = "today"
    const val STATS = "stats"
    const val LIBRARY = "library?view={view}&id={id}"
    const val DETAIL = "detail/{topicId}"
    const val ADD_EDIT =
        "addedit?topicId={topicId}&kind={kind}&systemId={systemId}&parentId={parentId}"
    const val SETTINGS = "settings?openExport={openExport}"

    fun library(view: LibraryView = LibraryView.ROOT, id: String? = null): String {
        val base = "library?${Args.VIEW}=${view.name}"
        return if (id == null) base else "$base&${Args.ID}=${Uri.encode(id)}"
    }

    fun detail(topicId: String): String = "detail/${Uri.encode(topicId)}"

    fun addEdit(
        topicId: String? = null,
        kind: Kind? = null,
        systemId: String? = null,
        parentId: String? = null
    ): String {
        val query = listOfNotNull(
            topicId?.let { "${Args.TOPIC_ID}=${Uri.encode(it)}" },
            kind?.let { "${Args.KIND}=${it.name}" },
            systemId?.let { "${Args.SYSTEM_ID}=${Uri.encode(it)}" },
            parentId?.let { "${Args.PARENT_ID}=${Uri.encode(it)}" }
        )
        return if (query.isEmpty()) "addedit" else "addedit?" + query.joinToString("&")
    }

    fun settings(openExport: Boolean = false): String =
        "settings?${Args.OPEN_EXPORT}=$openExport"
}

private data class Tab(
    val route: String,
    val target: String,
    val label: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecallNavHost(
    repository: Repository,
    openExportRequested: Boolean,
    onOpenExportConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.TODAY

    val tabs = listOf(
        Tab(Routes.TODAY, Routes.TODAY, "Today", Icons.Outlined.DateRange),
        Tab(Routes.LIBRARY, Routes.library(), "Library", Icons.Outlined.List),
        Tab(Routes.STATS, Routes.STATS, "Stats", Icons.Outlined.Info)
    )
    // Every Library view shares one route pattern, so only the view argument identifies the root.
    val libraryView = backStackEntry?.arguments?.getString(Args.VIEW) ?: LibraryView.ROOT.name
    val onTab = tabs.any { it.route == currentRoute } &&
        (currentRoute != Routes.LIBRARY || libraryView == LibraryView.ROOT.name)

    val title = when (currentRoute) {
        Routes.LIBRARY -> "Library"
        Routes.STATS -> "Stats"
        Routes.DETAIL -> "Topic"
        Routes.ADD_EDIT -> "Add / Edit"
        Routes.SETTINGS -> "Settings"
        else -> "Today"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (!onTab) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (onTab) {
                        IconButton(onClick = { navController.navigate(Routes.settings()) }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            if (onTab) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { navController.navigateToTab(tab.target) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.TODAY,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            composable(Routes.TODAY) {
                val todayViewModel: TodayViewModel =
                    viewModel(factory = TodayViewModel.factory(repository))
                TodayScreen(
                    viewModel = todayViewModel,
                    onOpenTopic = { navController.navigate(Routes.detail(it)) },
                    onAddTopic = { navController.navigate(Routes.addEdit()) }
                )
            }

            composable(
                route = Routes.LIBRARY,
                arguments = listOf(
                    navArgument(Args.VIEW) {
                        type = NavType.StringType
                        defaultValue = LibraryView.ROOT.name
                    },
                    optionalString(Args.ID)
                )
            ) {
                val libraryViewModel: LibraryViewModel =
                    viewModel(factory = LibraryViewModel.factory(repository))
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenView = { view, id -> navController.navigate(Routes.library(view, id)) },
                    onOpenDetail = { navController.navigate(Routes.detail(it)) },
                    onAdd = { kind, systemId, parentId ->
                        navController.navigate(
                            Routes.addEdit(kind = kind, systemId = systemId, parentId = parentId)
                        )
                    }
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument(Args.TOPIC_ID) { type = NavType.StringType })
            ) {
                val detailViewModel: TopicDetailViewModel =
                    viewModel(factory = TopicDetailViewModel.factory(repository))
                TopicDetailScreen(
                    viewModel = detailViewModel,
                    onOpenTopic = { navController.navigate(Routes.detail(it)) },
                    onAddSubtopic = {
                        navController.navigate(
                            Routes.addEdit(kind = Kind.SUBTOPIC, parentId = it)
                        )
                    },
                    onGone = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.ADD_EDIT,
                arguments = listOf(
                    optionalString(Args.TOPIC_ID),
                    optionalString(Args.KIND),
                    optionalString(Args.SYSTEM_ID),
                    optionalString(Args.PARENT_ID)
                )
            ) {
                val addEditViewModel: LibraryViewModel =
                    viewModel(factory = LibraryViewModel.factory(repository))
                AddEditScreen(
                    viewModel = addEditViewModel,
                    onFinished = { navController.popBackStack() }
                )
            }

            composable(Routes.STATS) {
                Placeholder("Stats: Phase 12")
            }

            composable(
                route = Routes.SETTINGS,
                arguments = listOf(
                    navArgument(Args.OPEN_EXPORT) {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { entry ->
                val openExport = entry.arguments?.getBoolean(Args.OPEN_EXPORT) ?: false
                SettingsPlaceholder(
                    repository = repository,
                    openExport = openExport,
                    onArchived = {
                        navController.navigate(Routes.library(LibraryView.ARCHIVED))
                    }
                )
            }
        }

        // Stays after NavHost so the graph is set before navigating.
        LaunchedEffect(openExportRequested) {
            if (openExportRequested) {
                navController.navigate(Routes.settings(openExport = true)) {
                    launchSingleTop = true
                }
                onOpenExportConsumed()
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun optionalString(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

@Composable
private fun Placeholder(text: String, actions: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text)
        actions()
    }
}

/** Theme picker here only so theme switching is testable. Phase 10 replaces it. */
@Composable
private fun SettingsPlaceholder(
    repository: Repository,
    openExport: Boolean,
    onArchived: () -> Unit
) {
    val themeFlow = remember(repository) { repository.observeTheme() }
    val current by themeFlow.collectAsState(initial = ThemeMode.DARK)
    val scope = rememberCoroutineScope()

    Placeholder("Settings: Phase 10") {
        if (openExport) Text("Export requested")
        ThemeMode.values().forEach { mode ->
            Row(
                modifier = Modifier.selectable(
                    selected = mode == current,
                    onClick = { scope.launch { repository.setTheme(mode) } }
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = mode == current, onClick = null)
                Text(
                    text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp)
                )
            }
        }
        Button(onClick = onArchived) { Text("Archived") }
    }
}
