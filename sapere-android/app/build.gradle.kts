import java.util.Properties
import java.util.UUID

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** For an emulator on a PC, build with `-Pabi=x86_64`. */
val selectedAbi = providers.gradleProperty("abi").getOrElse("arm64-v8a")

/** Adds the pen libraries of Onyx with `-Ponyx`. They come from its own server, which isn't always reachable. */
val hasOnyx = providers.gradleProperty("onyx").isPresent

val licenses = layout.buildDirectory.dir("generated/licenses")

/** With `-Ptrial` it's another app, to try something without touching the notes of the real one. */
val isTrial = providers.gradleProperty("trial").isPresent

/** With `-Pplay` it's the version for Google Play, which is paid there: without tips, and with a link to rate it. */
val isPlay = providers.gradleProperty("play").isPresent

android {
    namespace = "com.cpsauldev.sapere"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    // The one that the organization's runner has
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // The one of the Flutter app, because this one replaces it
        applicationId = "com.cpsauldev.sapere"
        manifestPlaceholders["label"] = "@string/app_name"
        if (isTrial) {
            applicationIdSuffix = ".kotlin"
            manifestPlaceholders["label"] = "Sapere (prueba)"
        }
        minSdk = 26
        targetSdk = 37
        versionCode = 212000
        versionName = "2.12.0"
        ndk { abiFilters += selectedAbi }

        // Where the crashes are sent, if the person turns it on. Without it, the app doesn't have that setting.
        buildConfigField("String", "SENTRY_DSN", "\"${providers.environmentVariable("SENTRY_DSN").getOrElse("").trim()}\"")
        // Which app this is for Drime. It isn't a secret. Without it, the app doesn't offer Drime.
        buildConfigField("String", "DRIME_CLIENT_ID", "\"${providers.gradleProperty("drimeClientId").getOrElse("sape_67b4d9369685456b")}\"")
        // Which mapping.txt of R8 goes with this version. It's sent to Sentry with this identifier.
        val mapping = UUID.nameUUIDFromBytes("sapere-$versionName-$versionCode${if (isPlay) "-play" else ""}".toByteArray())
        buildConfigField("String", "SENTRY_MAPPING", "\"$mapping\"")
        buildConfigField("boolean", "PLAY", "$isPlay")
    }

    signingConfigs {
        // The key of the test builds, so that a new APK replaces the previous
        // one. Releases are signed again with the real one.
        val key = Properties().apply {
            rootDir.resolve("test-key.properties").inputStream().use(::load)
        }
        create("test") {
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
            storeFile = rootDir.resolve(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("test")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (hasOnyx) proguardFile("onyx-rules.pro")
        }
    }

    // A list of the libraries that only Google Play can read
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Readium needs it
    compileOptions { isCoreLibraryDesugaringEnabled = true }
    // So that the settings of Android can change the language of only this app
    androidResources { generateLocaleConfig = true }

    // The fonts for typed text
    sourceSets["main"].assets.directories += "../../assets/google_fonts"
    sourceSets["main"].assets.directories += licenses.get().asFile.path

    sourceSets["main"].kotlin.directories += if (hasOnyx) "src/onyx/kotlin" else "src/noOnyx/kotlin"
    if (hasOnyx) packaging.jniLibs.pickFirsts += "lib/*/libc++_shared.so"

    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation("androidx.work:work-runtime:2.12.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.caverock:androidsvg-aar:1.4")

    // Tells the developer about crashes, only if the person wants. Without its parts for screens and native code.
    implementation("io.sentry:sentry-android-core:8.69.1")

    // Books
    val readium = "3.4.0"
    implementation("androidx.fragment:fragment-ktx:1.9.0")
    implementation("org.readium.kotlin-toolkit:readium-shared:$readium")
    implementation("org.readium.kotlin-toolkit:readium-streamer:$readium")
    implementation("org.readium.kotlin-toolkit:readium-navigator:$readium")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // To find the text of a PDF. Android only can since version 15.
    implementation("io.legere:pdfiumandroid:2.0.3")
    // To open the dictionaries of FreeDict
    implementation("org.tukaani:xz:1.13")

    if (hasOnyx) {
        // The old names of the AndroidX libraries, which don't fit with the new ones
        configurations.configureEach { exclude(group = "com.android.support") }
        implementation("com.onyx.android.sdk:onyxsdk-device:1.3.4")
        implementation("com.onyx.android.sdk:onyxsdk-pen:1.5.4") {
            exclude(group = "com.tencent", module = "mmkv")
        }
        implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    }

    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}

val rust = rootDir.resolve("../rust")

/** The app shows them, because whoever gets it has to get its license too. */
val copyLicenses = tasks.register<Copy>("copyLicenses") {
    from(rootDir.resolve("../LICENSE.md")) { rename { "gpl-3.0.txt" } }
    from(rootDir.resolve("licenses"))
    into(licenses.map { it.dir("licenses") })
}
tasks.named("preBuild") { dependsOn(copyLicenses) }

/** Builds the Rust core. Cargo itself knows what is up to date. */
abstract class CargoBuild : DefaultTask() {
    @get:Input abstract val abi: Property<String>
    @get:Input abstract val target: Property<String>
    @get:Input abstract val linker: MapProperty<String, String>
    @get:Internal abstract val workspace: DirectoryProperty
    @get:OutputDirectory abstract val libraries: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun build() {
        val workspace = workspace.get().asFile
        exec.exec {
            workingDir = workspace
            environment(linker.get())
            environment("CARGO_ENCODED_RUSTFLAGS", withoutPersonalPaths())
            commandLine(
                "cargo", "build", "--locked", "--release",
                "--package", "sapere_android", "--target", target.get(),
            )
        }
        workspace.resolve("target/${target.get()}/release/libsapere_android.so")
            .copyTo(libraries.get().asFile.resolve("${abi.get()}/libsapere_android.so"), overwrite = true)
    }

    /** The errors of Rust say in which file they were, with the folder of whoever built it and so their name. */
    private fun withoutPersonalPaths(): String {
        val home = System.getProperty("user.home")
        val cargo = System.getenv("CARGO_HOME") ?: "$home/.cargo"
        val own = System.getenv("RUSTFLAGS").orEmpty().split(" ").filter { it.isNotEmpty() }
        // The last one that fits is the one that counts
        return (own + "--remap-path-prefix=$home=/home" + "--remap-path-prefix=$cargo=/cargo").joinToString("\u001f")
    }
}

val cargoBuild = tasks.register<CargoBuild>("cargoBuild") {
    val host = if (System.getProperty("os.name").startsWith("Mac")) "darwin-x86_64" else "linux-x86_64"
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val rustTarget = if (selectedAbi == "x86_64") "x86_64-linux-android" else "aarch64-linux-android"
    abi = selectedAbi
    target = rustTarget
    linker = ndk.map {
        val clang = it.file("toolchains/llvm/prebuilt/$host/bin/${rustTarget}26-clang")
        mapOf("CARGO_TARGET_${rustTarget.uppercase().replace('-', '_')}_LINKER" to clang.asFile.path)
    }
    workspace = rust
    libraries = layout.buildDirectory.dir("rust")
}

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuild, CargoBuild::libraries)
}

/** The tests run on this computer, so they need the core built for it. */
val cargoBuildHost = tasks.register<Exec>("cargoBuildHost") {
    workingDir = rust
    commandLine("cargo", "build", "--locked", "--package", "sapere_android")
}

tasks.withType<Test>().configureEach {
    dependsOn(cargoBuildHost)
    // For files with accents in their name
    environment("LC_ALL", "C.UTF-8")
    systemProperty("java.library.path", rust.resolve("target/debug").path)
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("sapere.notes", rootDir.resolve("../test").path)
    systemProperty("sapere.screenshots", layout.buildDirectory.dir("screenshots").get().asFile.path)
}
