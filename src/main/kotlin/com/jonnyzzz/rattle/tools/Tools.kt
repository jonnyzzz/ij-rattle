package com.jonnyzzz.rattle.tools

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.openapi.util.io.NioFiles
import com.intellij.util.io.Decompressor
import com.intellij.util.io.HttpRequests
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** A file of a release, for one kind of computer. */
class Package(
    val product: String, val version: String, val page: String, val url: String, val isZip: Boolean,
    val bytes: Long, val unpackedBytes: Long, val sha512: String, val folder: String, val needs: List<String>,
)

/**
 * The programs of Rattle and AnTT: those in the `PATH`, or else the ones that the user has let the plugin download.
 *
 * The downloads come from the Rattle Foundation, a project of volunteers. https://rattle-foundation.github.io/install/#for-tools describes the list.
 */
object Tools {
    /** What can be downloaded, and what it is called in the settings. */
    val PRODUCTS: Map<String, String> = mapOf("antt" to "AnTT", "rattle" to "Rattle")

    /** Tests replace these three. */
    internal var list = "https://rattle-foundation.github.io/releases.json"
    internal var downloads = "https://github.com/rattle-foundation/rattle/releases/download/"
    internal var home: () -> Path = { PathManager.getSystemDir().resolve("rattle-tools") }
    internal var find: (String) -> File? = ::search

    internal fun search(name: String): File? = PathEnvironmentVariableUtil.findInPath(name) ?: downloaded(name)

    internal fun downloaded(name: String): File? {
        val file = if (SystemInfoRt.isWindows) "$name.exe" else name
        return PRODUCTS.keys.firstNotNullOfOrNull { product -> folder(product)?.resolve(file)?.takeIf { Files.isRegularFile(it) && Files.isExecutable(it) }?.toFile() }
    }

    /** The version that was downloaded, or null. */
    fun version(product: String): String? = folder(product)?.let { folder ->
        try {
            Files.readAllLines(folder.resolve("VERSION")).firstOrNull()?.removePrefix("version ")?.trim()
        } catch (_: IOException) {
            null
        } ?: "of an unknown version"
    }

    /** Each package has one folder at the top. */
    private fun folder(product: String): Path? = NioFiles.list(home().resolve(product)).singleOrNull { Files.isDirectory(it) }

    /** Blocks. The newest package for this computer, or null if there is none. */
    fun newest(product: String, indicator: ProgressIndicator?): Package? =
        newest(product, HttpRequests.request(list).connectTimeout(10_000).readTimeout(20_000).readString(indicator), system(), processor())

    internal fun newest(product: String, text: String, system: String, processor: String): Package? {
        try {
            val root = JsonParser.parseString(text).asJsonObject
            if (root["schema"].asInt != 1) throw IOException("The list of releases has a new layout. A newer version of the plugin may know it.")
            for (release in root["releases"].asJsonArray.map { it.asJsonObject }) {
                val file = release["artifacts"].asJsonArray.map { it.asJsonObject }
                    .firstOrNull { it.text("product") == product && it.text("os") == system && it.text("arch") == processor } ?: continue
                val url = file.text("url")
                if (!url.startsWith(downloads)) throw IOException("The list of releases leads to another site: $url")
                return Package(
                    product, release.text("version"), release.text("page"), url, file.text("archive") == "zip", file["bytes"].asLong, file["unpacked_bytes"].asLong,
                    file.text("sha512"), file.text("folder"), file["needs"].asJsonArray.map { it.asString },
                )
            }
            return null
        } catch (problem: JsonParseException) {
            throw IOException("The list of releases can't be read", problem)
        } catch (problem: RuntimeException) {
            // A field that is missing, or of another type
            throw IOException("The list of releases can't be read", problem)
        }
    }

    private fun JsonObject.text(name: String): String = get(name).asString

    /** Blocks. Either all of the package is there in the end, or what was there before. */
    fun install(item: Package, indicator: ProgressIndicator) {
        val home = Files.createDirectories(home())
        if (Files.getFileStore(home).usableSpace < item.bytes + item.unpackedBytes) throw IOException("The disk has too little free space")
        val work = Files.createTempDirectory(home, "download")
        try {
            val archive = work.resolve("archive")
            indicator.text = "Downloading ${PRODUCTS[item.product]} ${item.version}"
            HttpRequests.request(item.url).connectTimeout(10_000).readTimeout(60_000).connect { it.saveToFile(archive, indicator) }
            indicator.isIndeterminate = true
            indicator.text = "Checking and unpacking ${PRODUCTS[item.product]} ${item.version}"
            if (Files.size(archive) != item.bytes || sha512(archive, indicator) != item.sha512.lowercase()) throw IOException("The download is damaged: its checksum is wrong")

            val unpacked = Files.createDirectory(work.resolve("new"))
            val reader = if (item.isZip) Decompressor.Zip(archive).withZipExtensions() else Decompressor.Tar(archive)
            // The default lets links lead out of the folder in some versions of the platform
            reader.escapingSymlinkPolicy(Decompressor.EscapingSymlinkPolicy.DISALLOW).entryFilter { indicator.checkCanceled(); true }.extract(unpacked)
            if (NioFiles.list(unpacked).singleOrNull()?.fileName?.toString() != item.folder) throw IOException("The package has an unexpected layout")

            indicator.checkCanceled()
            val target = home.resolve(item.product)
            val before = work.resolve("old")
            // Windows refuses this while a program in it runs
            if (Files.exists(target)) Files.move(target, before)
            try {
                Files.move(unpacked, target)
            } catch (problem: IOException) {
                if (Files.exists(before)) Files.move(before, target)
                throw problem
            }
        } finally {
            NioFiles.deleteRecursively(work)
        }
    }

    fun remove(product: String) = NioFiles.deleteRecursively(home().resolve(product))

    private fun sha512(file: Path, indicator: ProgressIndicator): String {
        val digest = MessageDigest.getInstance("SHA-512")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                indicator.checkCanceled()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun system() = when { SystemInfoRt.isMac -> "macos"; SystemInfoRt.isWindows -> "windows"; else -> "linux" }
    private fun processor() = when (val name = System.getProperty("os.arch")) { "amd64" -> "x86_64"; "arm64" -> "aarch64"; else -> name }
}
