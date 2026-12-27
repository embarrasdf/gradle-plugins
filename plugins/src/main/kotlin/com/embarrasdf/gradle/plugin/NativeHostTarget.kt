package com.embarrasdf.gradle.plugin

enum class NativeHostTarget(
    val pascalName: String,
    val dirName: String,
) {
    LINUX_X64(pascalName = "LinuxX64", dirName = "linuxX64"),
    LINUX_ARM64(pascalName = "LinuxArm64", dirName = "linuxArm64"),
    MACOS_ARM64(pascalName = "MacosArm64", dirName = "macosArm64"),
    ;

    val testTaskName: String get() = "${dirName}Test"
    val linkReleaseTaskName: String get() = "linkReleaseExecutable$pascalName"
    val isLinux: Boolean get() = this == LINUX_X64 || this == LINUX_ARM64
    val isMacos: Boolean get() = this == MACOS_ARM64

    companion object {
        fun current(
            osName: String = System.getProperty("os.name").orEmpty(),
            osArch: String = System.getProperty("os.arch").orEmpty(),
        ): NativeHostTarget {
            val os = osName.lowercase()
            val arch = osArch.lowercase()
            val isArm64 = arch.contains("aarch64") || arch.contains("arm64")
            return when {
                os.contains("linux") && isArm64 -> LINUX_ARM64
                os.contains("linux") -> LINUX_X64
                os.contains("mac") -> MACOS_ARM64
                else -> LINUX_X64
            }
        }
    }
}
