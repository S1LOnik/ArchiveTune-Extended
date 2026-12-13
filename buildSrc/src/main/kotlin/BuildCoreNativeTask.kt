/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.util.PatternSet
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import javax.inject.Inject

/**
 * Cross-compiles `at-uniffi` for `arm64-v8a`, packages it as `libat_uniffi.so`, and
 * generates matching Kotlin UniFFI bindings into Gradle generated sources.
 */
@DisableCachingByDefault(because = "Cargo manages its own compiler cache")
abstract class BuildCoreNativeTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val contractManifest: RegularFileProperty

    @get:Internal
    abstract val workspaceDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val workspaceFiles: FileTree
        get() = workspaceDirectory.get().asFileTree.matching(
            PatternSet().exclude("target/**", ".git", ".git/**"),
        )

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val ndkVersionFile: RegularFile
        get() = ndkDirectory.file("source.properties").get()

    @get:Input
    abstract val rustVersion: Property<String>

    @get:Input
    abstract val minApi: Property<Int>

    @get:LocalState
    abstract val cargoTargetDirectory: DirectoryProperty

    @get:LocalState
    abstract val hostTargetDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val jniLibsDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val kotlinOutputDirectory: DirectoryProperty

    @get:Inject
    protected abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val bin = ndkDirectory.dir("toolchains/llvm/prebuilt").get().asFile
            .listFiles { file -> file.isDirectory && file.resolve("bin").isDirectory }
            ?.singleOrNull()?.resolve("bin")
            ?: throw GradleException("Expected an Android NDK with one LLVM host toolchain")

        val workspace = workspaceDirectory.get().asFile
        if (!workspace.resolve("Cargo.toml").isFile) {
            throw GradleException("archivetune-core workspace Cargo.toml missing in $workspace. Set ARCHIVETUNE_CORE_DIR.")
        }

        val manifest = JsonSlurper().parse(contractManifest.get().asFile) as Map<*, *>
        val revision = manifest["revision"].toString()
        require(manifest["contractVersion"] == 1 && revision.matches(Regex("[0-9a-f]{40}")))
        val head = java.io.ByteArrayOutputStream()
        exec.exec { spec ->
            spec.workingDir(workspace)
            spec.commandLine("git", "rev-parse", "HEAD")
            spec.standardOutput = head
        }
        if (head.toString().trim() != revision) {
            throw GradleException("Set ARCHIVETUNE_CORE_DIR to a checkout of $revision")
        }
        exec.exec { spec ->
            spec.workingDir(workspace)
            spec.commandLine("git", "diff", "--exit-code", revision, "--", "Cargo.toml", "Cargo.lock", "crates")
        }

        val targetDir = cargoTargetDirectory.get().asFile
        val hostTargetDir = hostTargetDirectory.get().asFile
        val jniLibs = jniLibsDirectory.get().asFile
        val kotlinOut = kotlinOutputDirectory.get().asFile
        val api = minApi.get()

        val target = "aarch64-linux-android"
        val abi = "arm64-v8a"
        val linkerName = "$target$api-clang"
        val linker = bin.resolve(linkerName).takeIf { it.isFile } ?: bin.resolve("$linkerName.cmd")
        if (!linker.isFile) throw GradleException("Android NDK linker missing: $linker")
        val ar = bin.resolve("llvm-ar").takeIf { it.isFile }
            ?: bin.resolve("llvm-ar.exe").takeIf { it.isFile }
            ?: throw GradleException("Android NDK llvm-ar missing in $bin")
        val strip = bin.resolve("llvm-strip").takeIf { it.isFile }
            ?: bin.resolve("llvm-strip.exe").takeIf { it.isFile }
            ?: throw GradleException("Android NDK llvm-strip missing in $bin")

        exec.exec { spec ->
            spec.workingDir(workspace)
            spec.environment("CARGO_TARGET_DIR", targetDir.absolutePath)
            spec.environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", linker.absolutePath)
            spec.environment("CC_aarch64_linux_android", linker.absolutePath)
            spec.environment("AR_aarch64_linux_android", ar.absolutePath)
            spec.environment(
                "CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS",
                "-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384",
            )
            spec.commandLine(
                "cargo",
                "build",
                "-p",
                "at-uniffi",
                "--lib",
                "--release",
                "--locked",
                "--target",
                target,
            )
        }

        val builtSo = targetDir.resolve("$target/release/libarchivetune_core.so")
        if (!builtSo.isFile) {
            throw GradleException("Expected built library missing: $builtSo")
        }
        val abiDirectory = jniLibs.resolve(abi)
        abiDirectory.deleteRecursively()
        // UniFFI uses the library filename to set the Kotlin loader name.
        val packagedSo = abiDirectory.resolve("libat_uniffi.so")
        builtSo.copyTo(packagedSo, overwrite = true)

        kotlinOut.deleteRecursively()
        kotlinOut.mkdirs()

        exec.exec { spec ->
            spec.workingDir(workspace)
            spec.environment("CARGO_TARGET_DIR", hostTargetDir.absolutePath)
            spec.commandLine(
                "cargo",
                "run",
                "--locked",
                "-p",
                "at-uniffi",
                "--features",
                "cli",
                "--bin",
                "uniffi-bindgen",
                "--",
                "generate",
                "--library",
                packagedSo.absolutePath,
                "--language",
                "kotlin",
                "--no-format",
                "--out-dir",
                kotlinOut.absolutePath,
            )
        }
        exec.exec { spec ->
            spec.commandLine(strip.absolutePath, "--strip-unneeded", packagedSo.absolutePath)
        }
        val bindings = kotlinOut.resolve("uniffi/archivetune_core/archivetune_core.kt")
        val normalized = bindings.readText().replace(Regex("[ \\t]+$", RegexOption.MULTILINE), "")
        bindings.writeText(normalized.trimEnd() + "\n")
    }
}
