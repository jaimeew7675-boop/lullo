plugins { alias(libs.plugins.kotlin.multiplatform) }

kotlin {
    explicitApi = null
    jvmToolchain(21)
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework { baseName = "LulloCore"; isStatic = true }
    }
    sourceSets {
        commonMain.dependencies { api(libs.serialization.json) }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation(libs.webrtc.java); runtimeOnly("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtcJava.get()}:linux-x86_64") }
    }
}

/** Writes the class path of the test phone (app.lullo.core.ProbeKt); tests/native.py runs it against the real web nursery. */
tasks.register("probeClasspath") {
    val t = kotlin.jvm().compilations.getByName("test")
    val cp = files(t.output.allOutputs, t.runtimeDependencyFiles)
    val out = layout.buildDirectory.file("probe.cp")
    dependsOn(t.compileTaskProvider); inputs.files(cp); outputs.file(out)
    doLast { out.get().asFile.writeText(cp.asPath) }
}
