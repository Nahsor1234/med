version = 26

dependencies {
    // Provided by the CloudStream app at runtime
    val compileOnly by configurations
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    compileOnly("androidx.recyclerview:recyclerview:1.4.0")

    val testImplementation by configurations
    testImplementation("junit:junit:4.13.2")
}

cloudstream {
    description = "Title search with one card per title. Audio in English, Hindi, Japanese and more, depending on your sources"
    authors = listOf("Nahsor1234")
    status = 3 // beta
    tvTypes = listOf("Movie", "TvSeries", "Anime")
    language = "en"
}
