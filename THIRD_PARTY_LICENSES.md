# Third-party notices

The repository's [Apache 2.0 license](LICENSE) covers the application code. Upstream components retain their own copyrights and terms. This is a source-level inventory of the main components. Audit resolved transitive dependencies and packaged notices for each binary release.

| Component | Role | License or notice |
| --- | --- | --- |
| AndroidX, Jetpack Compose, Material 3, Media3 and ProfileInstaller | Android UI, media and runtime support | [AndroidX source](https://android.googlesource.com/platform/frameworks/support/) · [Apache 2.0](LICENSE) |
| Kotlin, kotlinx.coroutines and kotlinx.serialization | Language runtime, concurrency and project JSON | [Kotlin](https://github.com/JetBrains/kotlin) · [Apache 2.0](LICENSE) |
| [whisper.cpp](https://github.com/ggml-org/whisper.cpp) and ggml | Built from the separate v1.9.6 source checkout | [MIT notice from this checkout](docs/licenses/whisper-MIT.txt) |
| Whisper GGML models | Optional user download or import. Weights are separate from the source checkout. | [Model repository](https://huggingface.co/ggerganov/whisper.cpp) · [Upstream Whisper license](https://github.com/openai/whisper/blob/main/LICENSE) |
| Twelve bundled typefaces | Local titles and captions | [File-by-file credits](core/overlays/src/main/assets/fonts/OFL_LICENSES.txt) · [SIL OFL 1.1](https://openfontlicense.org/open-font-license-official-text/) and [Apache 2.0](LICENSE) |
| Gradle wrapper | Build tooling | [Gradle](https://github.com/gradle/gradle) · [Apache 2.0](LICENSE) |
| JUnit 4 | Unit tests | [Eclipse Public License 1.0](https://github.com/junit-team/junit4/blob/main/LICENSE-junit.txt) |

See [the version catalog](gradle/libs.versions.toml) and module build scripts for exact declarations. Before distributing a release, review the runtime classpath with `sh gradlew :app:dependencies --configuration releaseRuntimeClasspath`, check native runtime notices and include the applicable full font licenses and copyright notices. User-imported fonts, models and media are separate from this project.
