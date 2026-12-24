import com.android.build.api.artifact.SingleArtifact
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.floatingisland"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.floatingisland"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    androidResources {
        // Only the locales the app supports are packaged.
        localeFilters += listOf("en")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // No keystore is configured, so sign with the debug key for test installs.
            // A real keystore is needed before publishing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "/META-INF/versions/**",
                "/kotlin/**",
                "/DebugProbesKt.bin",
                "/kotlin-tooling-metadata.json",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xno-param-assertions",
            "-Xno-call-assertions",
            "-Xno-receiver-assertions",
        )
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotlinx.coroutines.test)
}

// ---------------------------------------------------------------------------
// Verification tasks (requirements 26.1, 26.2, 26.4, 27.2, 27.3, 27.6, 27.7).
// All of them are configuration-cache friendly: inputs are declared as
// properties and nothing touches the Project at execution time.
// ---------------------------------------------------------------------------

/** Fails when the merged release manifest requests INTERNET or ACCESS_NETWORK_STATE. */
abstract class CheckNoInternetTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val text = mergedManifest.get().asFile.readText()
        val forbidden = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
        ).filter { text.contains(it) }
        if (forbidden.isNotEmpty()) {
            throw GradleException(
                "Merged release manifest requests forbidden permissions: $forbidden",
            )
        }
    }
}

/** Fails when the release APK is larger than [maxBytes] or contains font files. */
abstract class CheckApkTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:Input
    abstract val maxBytes: Property<Long>

    /** When true, enforce the size limit; otherwise enforce the no-fonts rule. */
    @get:Input
    abstract val checkSize: Property<Boolean>

    @TaskAction
    fun check() {
        val apks = apkDirectory.get().asFile.walkTopDown()
            .filter { it.isFile && it.extension == "apk" }
            .toList()
        if (apks.isEmpty()) {
            throw GradleException("No APK found in ${apkDirectory.get().asFile}")
        }
        val fontExtensions = setOf("ttf", "otf", "ttc", "woff", "woff2")
        for (apk in apks) {
            if (checkSize.get()) {
                if (apk.length() > maxBytes.get()) {
                    throw GradleException(
                        "${apk.name} is ${apk.length()} bytes, over the limit of ${maxBytes.get()} bytes",
                    )
                }
            } else {
                val fonts = ZipFile(apk).use { zip ->
                    zip.entries().asSequence().map { it.name }.filter { name ->
                        name.substringAfterLast('.', "").lowercase() in fontExtensions ||
                            name.startsWith("res/font/") ||
                            name.startsWith("assets/fonts/")
                    }.toList()
                }
                if (fonts.isNotEmpty()) {
                    throw GradleException("${apk.name} contains font files: $fonts")
                }
            }
        }
    }
}

/** Fails when the release runtime classpath contains a denied module. */
abstract class CheckDependenciesTask : DefaultTask() {
    /** Resolved "group:name" coordinates. */
    @get:Input
    abstract val resolvedModules: ListProperty<String>

    /** Regular expressions matched against "group:name". */
    @get:Input
    abstract val denyPatterns: ListProperty<String>

    @TaskAction
    fun check() {
        val patterns = denyPatterns.get().map { Regex(it) }
        val violations = resolvedModules.get().filter { module ->
            patterns.any { it.containsMatchIn(module) }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Denied dependencies on the release classpath: $violations")
        }
    }
}

/** Fails when a source file references the Compose icons package (requirement 27.2). */
abstract class CheckNoIconsImportTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val needle = "androidx.compose.material.icons"
        val offenders = sources.files
            .filter { it.isFile && it.extension in setOf("kt", "java", "kts") }
            .filter { it.readText().contains(needle) }
            .map { it.name }
        if (offenders.isNotEmpty()) {
            throw GradleException("Files reference $needle: $offenders")
        }
    }
}

val checkNoIconsImport = tasks.register<CheckNoIconsImportTask>("checkNoIconsImport") {
    group = "verification"
    description = "Fails if any file under app/src references androidx.compose.material.icons."
    sources.from(fileTree("src"))
}

tasks.named("check") { dependsOn(checkNoIconsImport) }

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }

        tasks.register<CheckNoInternetTask>("checkNoInternet") {
            group = "verification"
            description = "Fails if the merged release manifest has INTERNET or ACCESS_NETWORK_STATE."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }

        tasks.register<CheckApkTask>("checkApkSize") {
            group = "verification"
            description = "Fails if the release APK is larger than 6 MB."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            maxBytes.set(6L * 1024 * 1024)
            checkSize.set(true)
        }

        tasks.register<CheckApkTask>("checkNoFonts") {
            group = "verification"
            description = "Fails if the release APK contains font files."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            maxBytes.set(Long.MAX_VALUE)
            checkSize.set(false)
        }

        val runtimeClasspath = configurations.named("${variant.name}RuntimeClasspath")
        tasks.register<CheckDependenciesTask>("checkDependencies") {
            group = "verification"
            description = "Fails if the release classpath has icon packs, Lottie, analytics or crash reporting."
            resolvedModules.set(
                runtimeClasspath.flatMap { conf ->
                    conf.incoming.resolutionResult.rootComponent.map { root ->
                        val seen = mutableSetOf<String>()
                        val queue = ArrayDeque(listOf(root))
                        val visited = mutableSetOf<Any>()
                        while (queue.isNotEmpty()) {
                            val component = queue.removeFirst()
                            if (!visited.add(component.id)) continue
                            (component.id as? ModuleComponentIdentifier)?.let {
                                seen += "${it.group}:${it.module}"
                            }
                            component.dependencies
                                .filterIsInstance<ResolvedDependencyResult>()
                                .forEach { queue.addLast(it.selected) }
                        }
                        seen.toList()
                    }
                },
            )
            denyPatterns.set(
                listOf(
                    // Icon packs and animation libraries. material-icons-core is allowed because
                    // material3 depends on it and R8 strips the unused icons; the large
                    // material-icons-extended pack stays banned.
                    "^androidx\\.compose\\.material:material-icons-extended",
                    "^com\\.airbnb\\.android:lottie",
                    "^io\\.github\\.alexzhirkevich:compottie",
                    // Analytics.
                    "^com\\.google\\.firebase:",
                    "^com\\.google\\.android\\.gms:play-services-analytics",
                    "^com\\.google\\.android\\.gms:play-services-measurement",
                    "^com\\.flurry",
                    "^com\\.mixpanel",
                    "^com\\.amplitude",
                    "^com\\.segment",
                    "^com\\.appsflyer",
                    "^com\\.adjust",
                    "^com\\.microsoft\\.appcenter",
                    // Crash reporting.
                    "^com\\.crashlytics",
                    "^io\\.fabric",
                    "^io\\.sentry",
                    "^com\\.bugsnag",
                    "^ch\\.acra",
                    "^com\\.datadoghq",
                ),
            )
        }
    }
}
