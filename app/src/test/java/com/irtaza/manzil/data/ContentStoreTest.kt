package com.irtaza.manzil.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ContentStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A fake "GitHub": path -> bytes. */
    private val remote = HashMap<String, ByteArray>()
    private var fetches = 0
    private val base = "https://example.test/v3/"
    private fun fetch(url: String): ByteArray { fetches++; return remote[url.removePrefix(base)] ?: throw IOException("404 $url") }

    // The validator only needs catalog.json to be JSON with a "sections" array.
    private val validate: (ContentSource) -> Unit = { s -> JSONObject(String(s.read("catalog.json") ?: throw IOException("no catalog"))).getJSONArray("sections") }

    private fun manifest(version: Int, files: Map<String, ByteArray>, minApp: Int = 3) = JSONObject()
        .put("version", version).put("minAppVersion", minApp).put("created", "2026-12-31")
        .put("files", JSONArray().apply { files.forEach { (p, b) -> put(JSONObject().put("path", p).put("sha256", ContentStore.sha256(b)).put("size", b.size)) } })
        .toString().toByteArray()

    private fun publish(version: Int, files: Map<String, ByteArray>, minApp: Int = 3) {
        remote.clear(); remote.putAll(files); remote["manifest.json"] = manifest(version, files, minApp)
    }

    private fun bundledDir(version: Int): DirSource {
        val d = tmp.newFolder("bundled")
        val files = mapOf("catalog.json" to """{"sections":[]}""".toByteArray(), "lessons/a.json" to "A1".toByteArray())
        files.forEach { (p, b) -> File(d, p).apply { parentFile!!.mkdirs() }.writeBytes(b) }
        File(d, "manifest.json").writeBytes(manifest(version, files))
        return DirSource(d)
    }

    private fun store(root: File, bundled: ContentSource, app: Int = 3) = ContentStore(root, bundled, app, ::fetch, base, validate)

    private val cat = """{"sections":[1]}""".toByteArray()

    @Test fun updatesReusingUnchangedFilesAndSwitchesAtomically() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat, "lessons/a.json" to "A1".toByteArray(), "lessons/b.json" to "B".toByteArray()))
        val r = s.sync()
        assertEquals(2, r.version); assertEquals(2, r.downloaded); assertEquals(1, r.reused)
        assertEquals(2, s.activeVersion())
        assertEquals("B", String(s.active().read("lessons/b.json")!!))
        assertEquals("2", File(root, "current").readText())
        assertFalse(root.listFiles()!!.any { it.name.startsWith("stage") })
    }

    @Test fun aDamagedDownloadChangesNothing() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat, "lessons/b.json" to "B".toByteArray()))
        remote["lessons/b.json"] = "tampered".toByteArray()   // hash no longer matches the manifest
        try { s.sync(); fail("should refuse") } catch (e: IOException) { assertTrue(e.message!!.contains("damaged")) }
        assertEquals(1, s.activeVersion())
        assertFalse(File(root, "v2").exists())
        assertFalse(root.listFiles()!!.any { it.name.startsWith("stage") })
    }

    @Test fun aCatalogThatDoesNotParseIsRejected() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to "not json".toByteArray()))
        try { s.sync(); fail("should refuse") } catch (_: Exception) { }
        assertEquals(1, s.activeVersion())
    }

    @Test fun contentForANewerAppIsNotInstalled() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat), minApp = 4)
        val r = s.sync()
        assertTrue(r.message.contains("newer Manzil app"))
        assertEquals(1, s.activeVersion())
    }

    @Test fun aDamagedCurrentFolderRollsBackToThePreviousVersion() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat)); s.sync()
        publish(3, mapOf("catalog.json" to cat, "x.json" to "3".toByteArray())); s.sync()
        assertEquals(3, s.activeVersion())
        File(root, "v3/catalog.json").writeText("broken")         // e.g. storage corruption
        assertEquals(2, s.activeVersion())
        assertEquals("2", File(root, "current").readText())       // the rollback is remembered
    }

    @Test fun everythingBrokenFallsBackToTheBundledContent() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat)); s.sync()
        File(root, "v2/manifest.json").delete()
        assertEquals(1, s.activeVersion())
    }

    @Test fun keepsOnlyTwoDownloadedVersions() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        for (v in 2..5) { publish(v, mapOf("catalog.json" to cat, "v.json" to "$v".toByteArray())); s.sync() }
        assertEquals(setOf("v4", "v5"), root.listFiles()!!.filter { it.isDirectory }.map { it.name }.toSet())
    }

    @Test fun sameVersionIsUpToDateWithoutDownloads() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat)); s.sync()
        fetches = 0
        assertEquals("Up to date", s.sync().message)
        assertEquals(1, fetches)   // only the manifest
    }

    @Test fun manifestPathsCannotEscapeTheFolder() {
        val root = tmp.newFolder("root")
        val s = store(root, bundledDir(1))
        publish(2, mapOf("catalog.json" to cat, "../evil.json" to "x".toByteArray()))
        try { s.sync(); fail("should refuse") } catch (_: IllegalArgumentException) { }
        assertFalse(File(root.parentFile, "evil.json").exists())
        assertEquals(1, s.activeVersion())
    }

    @Test fun dirSourceRefusesTraversal() {
        val d = tmp.newFolder("d"); File(tmp.root, "secret.txt").writeText("s")
        assertEquals(null, DirSource(d).read("../secret.txt"))
    }
}
