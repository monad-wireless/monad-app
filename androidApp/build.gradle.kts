// The Android application. It holds what only an app can hold: the entry points (MainActivity,
// MonadApplication), the manifest, the launcher resources, signing and the Firebase plugins. All
// shared code, every `actual`, and the database live in the `composeApp` KMP library.
//
// AGP 9 has Kotlin built in, so no Kotlin Android plugin is applied here.
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.googleServices) apply false
    alias(libs.plugins.firebaseCrashlytics) apply false
}

// Firebase carries per-deployment secrets in google-services.json, which is not in the repository.
// Applying its plugins unconditionally made a fresh clone unbuildable — the build failed at
// :processDebugGoogleServices before a single line of Kotlin was compiled. Crash reporting and push
// are not needed to build or to run a lab session, so they are opt-in on the file's presence.
if (file("google-services.json").exists()) {
    apply(plugin = libs.plugins.googleServices.get().pluginId)
    apply(plugin = libs.plugins.firebaseCrashlytics.get().pluginId)
} else {
    logger.lifecycle("androidApp: google-services.json absent — Firebase and Crashlytics disabled")
}

// The hand-written version lives in gradle.properties (see the comment there); composeApp derives
// BuildIdentity.kt from the same two properties, so the APK and the sidecar cannot disagree.
val monadVersion: String = providers.gradleProperty("monad.version").get()
val monadVersionCode: Int = providers.gradleProperty("monad.versionCode").get().toInt()

android {
    namespace = "dev.dubec.monad"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        // The store identity, and deliberately not `namespace` above. `namespace` names the
        // generated R and BuildConfig classes and tracks the Kotlin source package, which no
        // store ever sees. `applicationId` is what Google Play registers and what a logcat
        // package filter matches. It moved off `sk.martinvanco.monad` (Martin Vanco's original
        // namespace) on 2026-08-31, and the source package followed on 2026-10-22, so today
        // both read `dev.dubec.monad`. Changing `applicationId` again orphans every existing install.
        //
        // The iOS bundle id (`PRODUCT_BUNDLE_IDENTIFIER` in iosApp.xcodeproj) is also
        // `dev.dubec.monad`. The two stores are separate registries and neither constrains the
        // other. Firebase needs one app per platform anyway.
        applicationId = "dev.dubec.monad"
        // 29: WifiNetworkSpecifier + Network.bindSocket are the app-scoped association and
        // socket-pinning primitives the lab instrument is built on, and WifiConnectionServiceV2 is
        // already @RequiresApi(Q). Declaring 24 promised a compatibility the code never had.
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // Derived, never written here. See gradle.properties `monad.version` / `monad.versionCode`.
        versionCode = monadVersionCode
        versionName = monadVersion
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    // Release signing — the key the student APK is signed with (ANDROID-BETA.md).
    //
    // Android installs an update over an existing app only when both carry the same signature. A
    // debug build is signed with a key each machine generates for itself, so every CI runner would
    // sign with a different one and every update would force an uninstall that deletes the app's
    // unsent sessions. One keystore, held in the repository secrets, is what makes the shared link
    // an update channel. Like google-services.json it is opt-in on its presence: without
    // MONAD_KEYSTORE_PATH, `assembleRelease` still builds and leaves the APK unsigned.
    val releaseKeystore = providers.environmentVariable("MONAD_KEYSTORE_PATH").orNull
    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("MONAD_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("MONAD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("MONAD_KEY_PASSWORD").get()
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(libs.androidx.activity.compose)
    // MainActivity's setContent block uses these directly; composeApp keeps them `implementation`.
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// ---------------------------------------------------------------------------------------------
// pushDebugApk — get a debug build onto a handset that refuses an adb install.
//
// HyperOS/MIUI gates Developer options > "Install via USB" behind a Mi-account check that wants an
// inserted SIM, and with that toggle off every adb-initiated install is rejected — both of these,
// on the lab's Redmi Note 13 Pro (`duchamp`, EEA):
//
//     adb install <apk>                 -> Failure [INSTALL_FAILED_USER_RESTRICTED]
//     adb shell pm install <pushed apk> -> Failure [INSTALL_FAILED_USER_RESTRICTED]
//
// The restriction is on the installing uid, not on the transport, so `pm install` from the shell is
// blocked for the same reason `adb install` is. What is *not* restricted is a user-initiated
// install: the file is pushed to shared storage and installed by tapping it. On a lab handset with
// no SIM in it that is the only path that works, so it is a task rather than a note in a README.
//
// Deliberately push-only, with no install attempt first. A task that tries to install and falls
// back would behave differently on two handsets according to a device setting nothing in this
// repository can observe, and its failing half prints an adb error that reads like a build failure.
// One assemble, one push, one instruction.
//
//   ./gradlew :androidApp:pushDebugApk
//   ./gradlew :androidApp:pushDebugApk -Pmonad.deviceSerial=45DALB4X9PSKLNRG   # >1 device attached
//   ./gradlew :androidApp:pushDebugApk -Pmonad.pushPath=/sdcard/Download/x.apk
//
// In the IDE it is the shared `pushDebugApk` run configuration. That configuration is a *Gradle*
// one on purpose: an Android App configuration needs a module carrying an Android facet, and it is
// exactly that facet that a KMP project is missing whenever the IDE's Gradle import has dropped the
// AGP half of the model (the "Module not specified" state). A Gradle configuration runs either way.
// ---------------------------------------------------------------------------------------------

/**
 * Absolute path to `adb`, or the bare name so `PATH` can answer.
 *
 * `local.properties` first because it is what AGP itself reads and therefore the one location
 * guaranteed to agree with the SDK this build compiles against; the environment variables are for
 * a machine that never wrote one. Assembled from providers rather than by reading the file at
 * configuration time so the task stays configuration-cache-clean.
 */
val adbExecutable: Provider<String> = providers
    .fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText
    // Empty-then-filter rather than a null-returning map: `Provider.map` is a SAM whose Kotlin
    // signature demands a non-null return, so "no value here" has to be expressed by the filter.
    .map { text ->
        Regex("""^\s*sdk\.dir\s*=\s*(.+)$""", RegexOption.MULTILINE)
            .find(text)
            ?.groupValues
            ?.get(1)
            ?.trim()
            // java.util.Properties escapes ':' and '\' in a written value; a hand-edited file
            // usually carries neither, but a file written by the IDE can carry both.
            ?.replace("\\:", ":")
            ?.replace("\\\\", "\\")
            .orEmpty()
    }
    .filter(String::isNotEmpty)
    .orElse(providers.environmentVariable("ANDROID_HOME"))
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .map { sdkDir -> File(sdkDir, "platform-tools/adb").let { if (it.canExecute()) it.absolutePath else "" } }
    .filter(String::isNotEmpty)
    .orElse("adb")

/**
 * Pushes the assembled debug APK to the device and prints how to install it.
 *
 * The APK is located through AGP's artifacts API rather than by composing
 * `build/outputs/apk/debug/androidApp-debug.apk` by hand: that filename is AGP's to change, and a
 * path built from a guess fails as "file not found" long after the guess stopped being true.
 */
abstract class PushApkTask @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val adb: Property<String>

    @get:Input
    abstract val remotePath: Property<String>

    @get:Input
    @get:Optional
    abstract val deviceSerial: Property<String>

    @get:Input
    abstract val applicationId: Property<String>

    @TaskAction
    fun push() {
        val artifacts = builtArtifactsLoader.get().load(apkDirectory.get())
            ?: throw GradleException("No APK metadata under ${apkDirectory.get().asFile} — assembleDebug produced nothing.")
        val apk = File(artifacts.elements.single().outputFile)
        val remote = remotePath.get()

        val command = buildList {
            add(adb.get())
            deviceSerial.orNull?.let { add("-s"); add(it) }
            add("push")
            add(apk.absolutePath)
            add(remote)
        }

        // adb writes its progress to stdout and its errors to stderr; both are merged so a failure
        // message survives into the exception rather than being scrolled past in the build log.
        val output = ByteArrayOutputStream()
        val result = execOps.exec {
            commandLine(command)
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) {
            throw GradleException(
                "adb push failed (exit ${result.exitValue}):\n" +
                    output.toString().trim().prependIndent("  ") +
                    "\n\nCheck the handset is attached and authorised: `${adb.get()} devices -l`. " +
                    "With more than one device attached, name it: -Pmonad.deviceSerial=<serial>."
            )
        }

        val megabytes = apk.length() / (1024 * 1024)
        logger.lifecycle(
            """

            Pushed ${apk.name} ($megabytes MB) to $remote

            On the handset: Files > Downloads > ${remote.substringAfterLast('/')} > Install.
            An adb install cannot do this step — MIUI's "Install via USB" is off and needs a SIM.

            Then, to launch it from here:
              ${adb.get()} shell am start -n ${applicationId.get()}/dev.dubec.monad.MainActivity
            """.trimIndent()
        )
    }
}

androidComponents {
    onVariants(selector().withName("debug")) { variant ->
        tasks.register<PushApkTask>("pushDebugApk") {
            group = "install"
            description = "Assembles the debug APK and pushes it to the device for a tap-install."
            // Wiring the artifact provider is what makes this depend on assembleDebug; an explicit
            // dependsOn would be a second declaration of the same fact.
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            adb.set(adbExecutable)
            remotePath.set(
                providers.gradleProperty("monad.pushPath").orElse("/sdcard/Download/monad-debug.apk")
            )
            deviceSerial.set(providers.gradleProperty("monad.deviceSerial"))
            applicationId.set(variant.applicationId)
            // Pushing is the point of running it; there is no output on this machine to be
            // up-to-date against, and skipping it would silently leave an old APK on the handset.
            outputs.upToDateWhen { false }
        }
    }
}
