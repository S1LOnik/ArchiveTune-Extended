/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFile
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
import java.io.File
import javax.inject.Inject

/**
 * Cross-compiles `at-uniffi` for `arm64-v8a`, packages it as `libat_uniffi.so`, and
 * generates matching Kotlin UniFFI bindings into Gradle generated sources.
 */
@DisableCachingByDefault(because = "Cargo manages its own compiler cache")
abstract class BuildCoreNativeTask : DefaultTask() {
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

    @get:LocalState
    abstract val patchedWorkspaceDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val jniLibsDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val kotlinOutputDirectory: DirectoryProperty

    @get:Inject
    protected abstract val exec: ExecOperations

    @get:Inject
    protected abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun build() {
        val bin = ndkDirectory.dir("toolchains/llvm/prebuilt").get().asFile
            .listFiles { file -> file.isDirectory && file.resolve("bin").isDirectory }
            ?.singleOrNull()?.resolve("bin")
            ?: throw GradleException("Expected an Android NDK with one LLVM host toolchain")

        val checkout = workspaceDirectory.get().asFile
        if (!checkout.resolve("Cargo.toml").isFile) {
            throw GradleException("archivetune-core workspace Cargo.toml missing in $checkout")
        }
        val workspace = prepareRemuxWorkspace(checkout)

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
                "--out-dir",
                kotlinOut.absolutePath,
            )
        }
    }

    private fun prepareRemuxWorkspace(checkout: File): File {
        val remuxPath = "crates/at-core/src/flac_remux.rs"
        val remuxFile = checkout.resolve(remuxPath)
        if (!remuxFile.isFile) {
            throw GradleException(
                "archivetune-core at $checkout lacks FLAC remux support. " +
                    "Set ARCHIVETUNE_CORE_DIR or -ParchiveTuneCoreDir to the Wave 1 core checkout.",
            )
        }

        // The Wave 1 core recognizes the provider's lowercase box. Also accept the ISO BMFF dfLa spelling.
        val original = remuxFile.readText()
        val patched = original.replace("&child.box_type == b\"dfla\"", "matches!(&child.box_type, b\"dfLa\" | b\"dfla\")")
        if (original == patched) return checkout

        val workspace = patchedWorkspaceDirectory.get().asFile
        fileSystem.sync { spec ->
            spec.from(workspaceFiles)
            spec.into(workspace)
        }
        workspace.resolve(remuxPath).writeText(patched)
        return workspace
    }
}
