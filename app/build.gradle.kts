import java.util.Properties

plugins {
    // Kotlin is built into AGP 9: no kotlin-android plugin.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The xrn release key (xrn-release.jks beside the repos), chosen once for this app and never to
// change: a different signer means uninstalling, which wipes the phone's calendars and its sealed
// login. Read from ../xrn-signing.properties, which resolves only from the main checkout; elsewhere
// (a worktree, CI) the debug build takes the machine's debug key and the release build is unsigned.
val xrnSigning: Properties? = rootProject.file("../xrn-signing.properties").takeIf { it.isFile }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    namespace = "com.xern.xrncal"
    // Compose 1.13 and core 1.19 ask for 37.1 or later.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.xern.xrncal"
        // Android 12: exact alarms under the rules this app follows (USE_EXACT_ALARM from 13,
        // SCHEDULE_EXACT_ALARM on 12). The phone this is for runs 15.
        minSdk = 31
        targetSdk = 37
        versionCode = 30
        versionName = "1.13.0"
    }

    signingConfigs {
        if (xrnSigning != null) {
            create("xrn") {
                storeFile = rootProject.file("..").resolve(xrnSigning.getProperty("storeFile"))
                storePassword = xrnSigning.getProperty("storePassword")
                keyAlias = xrnSigning.getProperty("keyAlias")
                keyPassword = xrnSigning.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("xrn")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("xrn")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // Robolectric draws the widgets with the app's own layouts and drawables.
            isIncludeAndroidResources = true
            // AgendaWidgetTest's pictures: -Pshots=<dir>, or build/shots.
            val shots = (findProperty("shots") ?: layout.buildDirectory.dir("shots").get().asFile.path).toString()
            all { it.systemProperty("xrncal.shots", shots) }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Robolectric's Android jar, resolved by Gradle (so CI's Gradle cache keeps it) and handed to
// Robolectric offline: its own download from Maven Central failed CI runs now and then.
val robolectricJars: Configuration = configurations.create("robolectricJars")
val robolectricDir = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars = tasks.register<Copy>("copyRobolectricJars") {
    from(robolectricJars)
    into(robolectricDir)
}

// The sync tests start a real Radicale (XRNCAL_RADICALE, or `radicale` on the PATH); without one
// they are skipped.
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.path)
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work)
    implementation(libs.kotlinx.coroutines.android)
    // WebDAV needs PROPFIND and REPORT, which HttpURLConnection refuses to send (on Android and the JDK).
    implementation(libs.okhttp)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    // The widgets drawn off a phone (AgendaWidgetTest): RemoteViews applied by the real framework.
    testImplementation(libs.robolectric)
    // The views touched off a phone (DragGestureTest): taps, swipes, holds and drags on the real screens.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    robolectricJars(libs.robolectric.android.all) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.core)
}

// What something builds by reflection, which R8 removes unless a keep rule names its constructor.
// xrnimg's first release crashed at every start that way. Debug builds and Robolectric never shrink, so
// only a release shows it: this reads R8's seeds (what keep rules hold) and fails on any missing.
//     ./gradlew :app:checkReleaseKeeps
tasks.register("checkReleaseKeeps") {
    group = "verification"
    description = "Fails when R8 would drop a constructor that is only ever called by reflection."
    dependsOn("minifyReleaseWithR8", "processReleaseMainManifest")
    val seeds = layout.buildDirectory.file("outputs/mapping/release/seeds.txt").get().asFile
    val manifest = layout.buildDirectory.file(
        "intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml").get().asFile
    val sources = file("src/main/java")
    inputs.files(seeds, manifest)
    inputs.dir(sources)
    doLast {
        val kept = seeds.readLines().map { it.trim() }.toSet()
        val wanted = mutableListOf(
            // Room: Room.databaseBuilder makes the generated <Name>_Impl with Class.newInstance().
            "com.xern.xrncal.data.CalendarDatabase_Impl: CalendarDatabase_Impl()",
            "androidx.work.impl.WorkDatabase_Impl: WorkDatabase_Impl()",
            // WorkManager: the input merger is named in each stored WorkSpec, made by its name.
            "androidx.work.OverwritingInputMerger: OverwritingInputMerger()",
        )
        // WorkManager's default WorkerFactory: each of the app's workers, by (Context, WorkerParameters).
        val worker = Regex("""class\s+(\w+)\s*\([^)]*\)\s*:\s*(?:CoroutineWorker|Worker|ListenableWorker)\(""")
        sources.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            val pkg = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)
            worker.findAll(text).forEach {
                val name = it.groupValues[1]
                wanted += "$pkg.$name: $name(android.content.Context,androidx.work.WorkerParameters)"
            }
        }
        // androidx.startup: each initializer the merged manifest names, made with no arguments.
        Regex("""android:name="([\w.$]+)"\s+android:value="androidx.startup"""").findAll(manifest.readText()).forEach {
            val name = it.groupValues[1]
            wanted += "$name: ${name.substringAfterLast('.')}()"
        }
        val missing = wanted.filter { it !in kept }
        if (missing.isNotEmpty()) {
            throw GradleException("R8 drops constructors only reflection calls (the app would crash where they are " +
                "made). Keep them in app/proguard-rules.pro:\n" + missing.joinToString("\n") { "  $it" })
        }
        println("R8 keeps all ${wanted.size} constructors built by reflection")
    }
}
