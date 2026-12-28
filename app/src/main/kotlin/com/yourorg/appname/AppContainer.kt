package com.yourorg.appname

import android.content.Context
import com.yourorg.appname.core.engine.AndroidMediaMetadataReader
import com.yourorg.appname.core.engine.FileProjectRepository
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository

/** Manual application-scoped dependency container (zero DI framework overhead). */
class AppContainer(applicationContext: Context) {
    val projectRepository: ProjectRepository =
        FileProjectRepository.create(applicationContext)

    val metadataReader: MediaMetadataReader =
        AndroidMediaMetadataReader(applicationContext)
}
