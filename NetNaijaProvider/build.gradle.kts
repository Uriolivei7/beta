// use an integer for version numbers
version = 4

android {
    buildFeatures {
        buildConfig = true
    }
    // AppUtils.parseJson/toJson son inline JVM 11 (AppUtils.class major 55).
    // El root fuerza Java/Kotlin 1.8 en todos los módulos: hay que alinear AMBOS a 11
    // aquí para evitar "Cannot inline bytecode built with JVM target 11".
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("com.google.android.material:material:1.12.0")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
}

cloudstream {
    language = "en"
    description = "NetNaija - Películas, series, anime y bollywood en HD con múltiples idiomas"
    authors = listOf("raghav", "Ranita")
    status = 1
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie", "OVA")
    iconUrl = "https://cdn.aptoide.com/imgs/9/7/c/97c80794a7f0fc0b43ea49090343c49d_icon.png"
}
