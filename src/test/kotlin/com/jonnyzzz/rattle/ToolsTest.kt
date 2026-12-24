package com.jonnyzzz.rattle

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.process.CapturingProcessRunner
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import com.jonnyzzz.rattle.run.SourceRunConfiguration
import com.jonnyzzz.rattle.run.SourceRunConfigurationType
import com.jonnyzzz.rattle.tools.Package
import com.jonnyzzz.rattle.tools.Tools
import com.jonnyzzz.rattle.usage.UsageSettings
import com.sun.net.httpserver.HttpServer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.swing.JButton

/** With a server of its own in place of the Rattle Foundation's, and small packages with the same layout. */
class ToolsTest : BasePlatformTestCase() {
    private val realList = Tools.list
    private val realDownloads = Tools.downloads
    private val realHome = Tools.home
    private lateinit var home: Path
    private lateinit var server: HttpServer
    private val files = mutableMapOf<String, ByteArray>()
    private val address get() = "http://127.0.0.1:${server.address.port}"

    override fun setUp() {
        super.setUp()
        home = Files.createTempDirectory("rattle tools")
        Tools.home = { home }
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val body = files[exchange.requestURI.path.removePrefix("/")]
            exchange.sendResponseHeaders(if (body == null) 404 else 200, if (body == null) -1 else body.size.toLong())
            exchange.responseBody.use { if (body != null) it.write(body) }
        }
        server.start()
        Tools.list = "$address/releases.json"
        Tools.downloads = "$address/"
    }

    override fun tearDown() {
        try {
            server.stop(0)
            Tools.list = realList
            Tools.downloads = realDownloads
            Tools.home = realHome
            home.toFile().deleteRecursively()
        } catch (problem: Throwable) {
            addSuppressedException(problem)
        } finally {
            super.tearDown()
        }
    }

    private val program = if (SystemInfoRt.isWindows) "antt.exe" else "antt"

    private fun tar(version: String, folder: String = "antt-x", compress: (OutputStream) -> OutputStream = ::GzipCompressorOutputStream, extra: (TarArchiveOutputStream) -> Unit = {}): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(compress(bytes)).use { tar ->
            for ((name, text) in listOf(program to "#!/bin/sh\necho \"$version ${'$'}@\"\n", "VERSION" to "version $version\ncommit 0\n")) {
                val content = text.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry("$folder/$name").also { it.size = content.size.toLong(); it.mode = if (name == program) 0b111101101 else 0b110100100 })
                tar.write(content)
                tar.closeArchiveEntry()
            }
            extra(tar)
        }
        return bytes.toByteArray()
    }

    private fun item(content: ByteArray, version: String = "1", isZip: Boolean = false, sum: String = sum(content)): Package {
        files["archive"] = content
        return Package("antt", version, "$address/page", "$address/archive", isZip, content.size.toLong(), 1000, sum, "antt-x", emptyList())
    }

    private fun sum(content: ByteArray) = MessageDigest.getInstance("SHA-512").digest(content).joinToString("") { "%02x".format(it) }

    private fun install(item: Package) = Tools.install(item, EmptyProgressIndicator())

    /** Nothing but what is installed: no archive and no half of a package. */
    private fun assertHome(vararg names: String) = assertSameElements(home.toFile().list()!!.toList(), names.toList())

    fun testInstalledUpdatedAndRemoved() {
        assertNull(Tools.version("antt"))
        assertNull(Tools.downloaded("antt"))
        install(item(tar("1")))
        assertEquals("1", Tools.version("antt"))
        assertTrue(Tools.downloaded("antt")!!.canExecute())
        install(item(tar("2"), "2"))
        assertEquals("2", Tools.version("antt"))
        assertHome("antt")
        Tools.remove("antt")
        assertNull(Tools.version("antt"))
        assertNull(Tools.downloaded("antt"))
        assertHome()
    }

    /** The package for Linux. */
    fun testXz() {
        install(item(tar("3", compress = { XZCompressorOutputStream(it) })))
        assertEquals("3", Tools.version("antt"))
    }

    /** The packages for Windows. */
    fun testZip() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("antt-x/VERSION"))
            zip.write("version 4\n".toByteArray())
        }
        install(item(bytes.toByteArray(), isZip = true))
        assertEquals("4", Tools.version("antt"))
    }

    private fun assertRefused(item: Package) {
        install(item(tar("1")))
        files["archive"] = refused ?: files.getValue("archive")
        assertThrows(IOException::class.java) { install(item) }
        assertEquals("What was there before has to stay", "1", Tools.version("antt"))
        assertHome("antt")
    }

    private var refused: ByteArray? = null
    private fun refused(content: ByteArray, sum: String = sum(content)): Package = item(content, "2", sum = sum).also { refused = content }

    fun testWrongChecksum() = assertRefused(refused(tar("2"), sum(tar("5"))))
    fun testNoArchive() = assertRefused(refused("<html>Not found</html>".toByteArray()))
    fun testAnotherFolder() = assertRefused(refused(tar("2", "other")))

    fun testPathOutsideOfTheFolder() {
        assertRefused(refused(tar("2") { tar ->
            tar.putArchiveEntry(TarArchiveEntry("../../outside", true).also { it.size = 1 })
            tar.write(1)
            tar.closeArchiveEntry()
        }))
        assertFalse(Files.exists(home.resolveSibling("outside")))
    }

    fun testLinkOutOfTheFolder() = assertRefused(refused(tar("2") { tar ->
        tar.putArchiveEntry(TarArchiveEntry("antt-x/link", TarArchiveEntry.LF_SYMLINK).also { it.linkName = "../../../outside" })
        tar.closeArchiveEntry()
    }))

    fun testCanceled() {
        install(item(tar("1")))
        val next = item(tar("2"), "2")
        assertThrows(ProcessCanceledException::class.java) { Tools.install(next, EmptyProgressIndicator().also { it.cancel() }) }
        assertEquals("1", Tools.version("antt"))
        assertHome("antt")
    }

    private fun release(version: String, vararg artifacts: String) = """{"version": "$version", "page": "p", "artifacts": [${artifacts.joinToString()}]}"""
    private fun artifact(product: String, system: String, processor: String, url: String = "$address/$product-$system") =
        """{"product": "$product", "os": "$system", "arch": "$processor", "url": "$url", "archive": "tar.gz", "bytes": 5, "unpacked_bytes": 6, "sha512": "aa", "folder": "f", "needs": ["avx2"], "new": {}}"""

    fun testTheNewestForThisComputer() {
        val text = """{"schema": 1, "releases": [${release("3", artifact("antt", "linux", "x86_64"))}, ${release("2", artifact("rattle", "linux", "x86_64"), artifact("antt", "macos", "aarch64"))}, ${release("1", artifact("antt", "macos", "aarch64"))}]}"""
        assertEquals("2", Tools.newest("antt", text, "macos", "aarch64")?.version)
        assertEquals("3", Tools.newest("antt", text, "linux", "x86_64")?.version)
        assertEquals(listOf("avx2"), Tools.newest("rattle", text, "linux", "x86_64")?.needs)
        // There is no compiler for the Mac, although the release has something for it
        assertNull(Tools.newest("rattle", text, "macos", "aarch64"))
    }

    fun testListsThatAreRefused() {
        for (text in listOf(
            "", "<html>", "[]", """{"schema": 1}""", """{"schema": 2, "releases": []}""",
            """{"schema": 1, "releases": [${release("1", artifact("antt", "linux", "x86_64", "https://example.com/antt"))}]}""",
            """{"schema": 1, "releases": [{"version": "1", "page": "p", "artifacts": [{"product": "antt", "os": "linux", "arch": "x86_64"}]}]}""",
        )) assertThrows(IOException::class.java) { Tools.newest("antt", text, "linux", "x86_64") }
    }

    fun testListFromTheServer() {
        files["releases.json"] = """{"schema": 1, "releases": []}""".toByteArray()
        assertNull(Tools.newest("antt", null))
        files.clear()
        assertThrows(IOException::class.java, ::readList)
    }

    private fun readList() { Tools.newest("antt", null) }

    fun testSettings() {
        fun buttons() = UIUtil.findComponentsOfType(UsageSettings().createPanel(), JButton::class.java).filter { it.text.endsWith("...") || it.isVisible && it.text == "Remove" }.map { it.text }
        assertEquals(listOf("Download...", "Download..."), buttons())
        install(item(tar("1")))
        assertEquals(listOf("Update...", "Remove", "Download..."), buttons())
    }

    /** The real packages, unpacked but not run: -PrattlePackages is a folder with the archives and releases.json. */
    fun testRealPackages() {
        val folder = System.getProperty("rattle.packages")?.let(Path::of) ?: return
        val text = Files.readString(folder.resolve("releases.json"))
        Tools.downloads = realDownloads
        for ((product, system, processor) in listOf(Triple("antt", "macos", "aarch64"), Triple("rattle", "windows", "x86_64"), Triple("rattle", "linux", "x86_64"))) {
            val real = Tools.newest(product, text, system, processor)!!
            val archive = folder.resolve(real.url.substringAfterLast('/'))
            if (!Files.exists(archive)) continue
            files["archive"] = Files.readAllBytes(archive)
            install(Package(product, real.version, real.page, "$address/archive", real.isZip, real.bytes, real.unpackedBytes, real.sha512, real.folder, real.needs))
            assertEquals(real.version, Tools.version(product))
            println("$product for $system: " + Files.list(home.resolve(product).resolve(real.folder)).use { all -> all.map { it.fileName.toString() }.sorted().toList() })
        }
        if (!SystemInfoRt.isWindows) assertTrue(Tools.downloaded("antt")!!.canExecute())
    }

    private fun configuration() = ConfigurationTypeUtil.findConfigurationType(SourceRunConfigurationType::class.java).configurationFactories.single()
        .createTemplateConfiguration(project).let { it as SourceRunConfiguration }.also { it.command = "antt check src"; it.folder = home.toString() }

    fun testTheIconInTheGutterRunsTheDownload() {
        if (SystemInfoRt.isWindows) return
        install(item(tar("1")))
        Tools.find = Tools::downloaded
        try {
            val configuration = configuration()
            val output = CapturingProcessRunner(configuration.start()).runProcess(20_000)
            assertTrue(output.stdout, "1 check src" in output.stdout)
            assertEquals("antt check src", configuration.command)
        } finally {
            Tools.find = Tools::search
        }
    }

    fun testItSaysWhereToGetIt() {
        Tools.find = { null }
        try {
            assertThrows(ExecutionException::class.java, "Settings | Languages & Frameworks | Rattle and AnTT") { configuration().start() }
        } finally {
            Tools.find = Tools::search
        }
    }
}
