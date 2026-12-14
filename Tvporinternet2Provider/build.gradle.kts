// Alinear Java y Kotlin a JVM 11: el root fuerza 1.8 y el plugin cloudstream
// compila tasks Java a 11; ese desajuste hizo fallar compileDebugKotlin en
// otros módulos (YoutubeProvider).
android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
}

// use an integer for version numbers
version = 2


cloudstream {
    language = "mx"
    authors = listOf("Ranita")

    status = 1
    tvTypes = listOf(
        "Live",
    )

    iconUrl = "https://www.tvporinternet2.com/imge/tvenvivo.webp"
}