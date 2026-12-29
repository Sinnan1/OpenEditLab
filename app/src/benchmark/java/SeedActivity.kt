package com.yourorg.appname

import android.app.Activity
import android.os.Bundle
import java.io.File

/** Shell-only fixture in the isolated measurement variants. Never included in release. */
class SeedActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = File(filesDir, "projects/performance").apply { mkdirs() }
        val video = File(dir, "grid.mp4")
        assets.open("grid.mp4").use { source -> video.outputStream().use { source.copyTo(it) } }
        val clips = (0..4).joinToString(",") {
            """{"id":"clip-$it","sourceUri":"${video.toURI()}","sourceDurationUs":6000000,
                "width":540,"height":960,"hasAudio":false}"""
        }
        File(dir, "project.json").writeText(
            """{"id":"performance","name":"Scrub fixture","createdAtEpochMs":1,
                "updatedAtEpochMs":1,"videoClips":[$clips]}"""
        )
        finish()
    }
}
