import javax.inject.Inject
import javax.tools.ToolProvider

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.solumcrabro.dongfengadbtool"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.solumcrabro.dongfengadbtool"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
}

dependencies {
    implementation(libs.dadb)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}

/** Builds the on-device icon helper (plain Java, no app dependencies) into a dex jar shipped as an asset. */
abstract class BuildIconHelper : DefaultTask() {
    @get:InputDirectory abstract val sources: DirectoryProperty
    @get:InputFile abstract val androidJar: RegularFileProperty
    @get:InputFile abstract val d8: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val classes = temporaryDir.resolve("classes").apply { deleteRecursively(); mkdirs() }
        val javaFiles = sources.get().asFileTree.matching { include("**/*.java") }.files.map { it.path }
        val rc = ToolProvider.getSystemJavaCompiler().run(
            null, null, null,
            "-source", "8", "-target", "8", "-nowarn", "-Xlint:-options",
            "-bootclasspath", androidJar.get().asFile.path, "-d", classes.path, *javaFiles.toTypedArray(),
        )
        check(rc == 0) { "javac failed for the icon helper" }
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        exec.exec {
            commandLine(
                listOf(d8.get().asFile.path, "--min-api", "26", "--output", out.resolve("icon-helper.jar").path) +
                    classes.walkTopDown().filter { it.extension == "class" }.map { it.path }.toList(),
            )
        }
    }
}

val buildIconHelper = tasks.register<BuildIconHelper>("buildIconHelper") {
    val sdk = androidComponents.sdkComponents.sdkDirectory
    sources.set(layout.projectDirectory.dir("helper"))
    androidJar.set(sdk.map { it.file("platforms/android-36/android.jar") })
    val d8Name = if (System.getProperty("os.name").startsWith("Windows")) "d8.bat" else "d8"
    d8.set(sdk.map { it.file("build-tools/${android.buildToolsVersion}/$d8Name") })
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(buildIconHelper, BuildIconHelper::outputDir)
    }
}
