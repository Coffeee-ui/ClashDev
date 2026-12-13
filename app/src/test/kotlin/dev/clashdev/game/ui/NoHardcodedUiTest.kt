package dev.clashdev.game.ui

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class NoHardcodedUiTest {
    private fun locateRepoRoot(): File {
        var dir = File(".").canonicalFile
        repeat(6) {
            if (File(dir, "app/src/main/kotlin/dev/clashdev/game/ui").isDirectory) {
                return dir
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not locate ClashDev repo root")
    }

    @Test
    fun `no hardcoded hex colors dp or sp literals outside ui theme package`() {
        val root = locateRepoRoot()
        val uiRoot = File(root, "app/src/main/kotlin/dev/clashdev/game/ui")
        val themeDir = File(uiRoot, "theme").canonicalPath

        val hexColorRegex = Regex("""Color\s*\(\s*0x[0-9A-Fa-f]+\s*\)""")
        val dpRegex = Regex("""\b\d+(\.\d+)?\.dp\b""")
        val spRegex = Regex("""\b\d+(\.\d+)?\.sp\b""")

        val violations = mutableListOf<String>()
        uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.canonicalPath.startsWith(themeDir) }
            .sortedBy { it.path }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                    if (hexColorRegex.containsMatchIn(line) || dpRegex.containsMatchIn(line) || spRegex.containsMatchIn(line)) {
                        violations.add("${file.name}:${idx + 1}: $trimmed")
                    }
                }
            }

        assertTrue(violations.isEmpty(), "Hardcoded UI literals found outside ui/theme:\n${violations.joinToString("\n")}")
    }
}
