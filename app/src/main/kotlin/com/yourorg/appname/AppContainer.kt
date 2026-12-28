package com.yourorg.appname

import android.content.Context
import com.yourorg.appname.core.engine.AndroidMediaMetadataReader
import com.yourorg.appname.core.engine.FileProjectRepository
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.WhisperModelManager

/** Manual application-scoped dependency container (zero DI framework overhead). */
class AppContainer(applicationContext: Context) {
    val projectRepository: ProjectRepository =
        FileProjectRepository.create(applicationContext)

    val metadataReader: MediaMetadataReader =
        AndroidMediaMetadataReader(applicationContext)

    val whisperModelManager: WhisperModelManager =
        WhisperModelManager(applicationContext)

    val offlineLyricsGenerator: OfflineLyricsGenerator =
        OfflineLyricsGenerator(applicationContext, whisperModelManager)
}
