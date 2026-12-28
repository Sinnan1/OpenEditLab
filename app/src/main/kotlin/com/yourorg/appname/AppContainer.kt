package com.yourorg.appname

import android.content.Context
import com.yourorg.appname.core.engine.AndroidMediaMetadataReader
import com.yourorg.appname.core.engine.FileProjectRepository
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.SharedPrefsWhisperPreferences
import com.yourorg.appname.core.lyrics.WhisperModelManager
import com.yourorg.appname.core.lyrics.WhisperPreferences
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache

/** Manual application-scoped dependency container (zero DI framework overhead). */
class AppContainer(applicationContext: Context) {
    val projectRepository: ProjectRepository =
        FileProjectRepository.create(applicationContext)

    val metadataReader: MediaMetadataReader =
        AndroidMediaMetadataReader(applicationContext)

    val overlayBitmapCache: OverlayBitmapCache =
        OverlayBitmapCache(applicationContext)

    val fontRegistry: FontRegistry =
        FontRegistry(applicationContext)

    val whisperPreferences: WhisperPreferences =
        SharedPrefsWhisperPreferences(applicationContext)

    val whisperModelManager: WhisperModelManager =
        WhisperModelManager(applicationContext, whisperPreferences)

    val offlineLyricsGenerator: OfflineLyricsGenerator =
        OfflineLyricsGenerator(
            context = applicationContext,
            preferences = whisperPreferences,
            modelManager = whisperModelManager,
        )
}
