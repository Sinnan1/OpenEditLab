package com.yourorg.appname

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yourorg.appname.feature.editor.EditorShellScreen
import com.yourorg.appname.feature.projects.ProjectsScreen
import com.yourorg.appname.feature.projects.ProjectsViewModel
import com.yourorg.appname.feature.projects.SettingsScreen
import com.yourorg.appname.ui.theme.AppNameTheme

sealed interface AppRoute {
    data object Projects : AppRoute
    data object Settings : AppRoute
    data class Editor(val projectId: String) : AppRoute

    companion object {
        private const val PROJECTS_KEY = "projects"
        private const val SETTINGS_KEY = "settings"
        private const val EDITOR_PREFIX = "editor:"

        val Saver: Saver<AppRoute, String> = Saver(
            save = { route ->
                when (route) {
                    Projects -> PROJECTS_KEY
                    Settings -> SETTINGS_KEY
                    is Editor -> "$EDITOR_PREFIX${route.projectId}"
                }
            },
            restore = { saved ->
                when {
                    saved == SETTINGS_KEY -> Settings
                    saved.startsWith(EDITOR_PREFIX) -> Editor(saved.removePrefix(EDITOR_PREFIX))
                    else -> Projects
                }
            },
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as AppNameApplication).container
        val repository = container.projectRepository
        val metadataReader = container.metadataReader
        val lyricsGenerator = container.offlineLyricsGenerator

        setContent {
            AppNameTheme {
                val projectsViewModel: ProjectsViewModel = viewModel(
                    factory = ProjectsViewModel.factory(repository),
                )
                var currentRoute by rememberSaveable(stateSaver = AppRoute.Saver) {
                    mutableStateOf<AppRoute>(AppRoute.Projects)
                }

                when (val route = currentRoute) {
                    AppRoute.Projects -> {
                        ProjectsScreen(
                            viewModel = projectsViewModel,
                            onOpenProject = { projectId ->
                                currentRoute = AppRoute.Editor(projectId)
                            },
                            onOpenSettings = {
                                currentRoute = AppRoute.Settings
                            },
                        )
                    }

                    AppRoute.Settings -> {
                        val navigateBack = {
                            currentRoute = AppRoute.Projects
                        }
                        BackHandler(onBack = navigateBack)
                        SettingsScreen(
                            modelManager = container.whisperModelManager,
                            preferences = container.whisperPreferences,
                            onNavigateBack = navigateBack,
                        )
                    }

                    is AppRoute.Editor -> {
                        val navigateBack = {
                            projectsViewModel.refresh()
                            currentRoute = AppRoute.Projects
                        }
                        BackHandler(onBack = navigateBack)
                        EditorShellScreen(
                            projectId = route.projectId,
                            repository = repository,
                            metadataReader = metadataReader,
                            lyricsGenerator = lyricsGenerator,
                            overlayBitmapCache = container.overlayBitmapCache,
                            fontRegistry = container.fontRegistry,
                            onNavigateBack = navigateBack,
                        )
                    }
                }
            }
        }
    }
}
