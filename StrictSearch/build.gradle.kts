version = 1

dependencies {
    // Provided by the CloudStream app at runtime
    val compileOnly by configurations
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
}

cloudstream {
    description = "Whole-word title search across your installed providers"
    authors = listOf("Nahsor1234")
    status = 3 // beta
    tvTypes = listOf("Movie", "TvSeries", "Anime")
    language = "en"
}
