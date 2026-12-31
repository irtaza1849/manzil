package com.irtaza.manzil.data

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Somewhere content files can be read from: the app's bundled assets or a downloaded folder. */
interface ContentSource {
    val name: String
    fun read(path: String): ByteArray?
}

class DirSource(val dir: File) : ContentSource {
    override val name = dir.name
    override fun read(path: String): ByteArray? {
        val f = File(dir, path)
        // Never read outside the folder, whatever a manifest says.
        if (!f.canonicalPath.startsWith(dir.canonicalPath + File.separator)) return null
        return if (f.isFile) f.readBytes() else null
    }
}

class SyncResult(val version: Int, val downloaded: Int, val reused: Int, val message: String)

/**
 * Downloaded content lives in root/v<N>/, one complete copy per version, with
 * root/current naming the version in use. A sync:
 *  1. reads the remote manifest (stop if not newer, or if it needs a newer app);
 *  2. builds root/stage-<N>/: unchanged files are copied from what the phone has,
 *     changed files are downloaded; each file's size and SHA-256 must match;
 *  3. checks the new catalog parses;
 *  4. renames the stage to v<N> and switches `current` in one atomic move.
 * Any failure deletes the stage and leaves the current content untouched.
 * On start, [active] falls back to the previous version, then to the bundled
 * content, if the current folder is damaged.
 */
class ContentStore(
    private val root: File,
    private val bundled: ContentSource,
    private val appVersion: Int,
    private val fetch: (String) -> ByteArray,
    private val baseUrl: String = "https://raw.githubusercontent.com/irtaza1849/manzil/main/content/v3/",
    private val validate: (ContentSource) -> Unit = { s -> Parse.catalog(JSONObject(String(s.read("catalog.json") ?: throw IOException("no catalog")))) },
) {
    init { root.mkdirs() }

    private val pointer get() = File(root, "current")

    private fun manifestOf(s: ContentSource): Manifest? =
        runCatching { Parse.manifest(JSONObject(String(s.read("manifest.json")!!))) }.getOrNull()

    private fun usable(s: ContentSource) = manifestOf(s) != null && runCatching { validate(s) }.isSuccess

    fun bundledVersion(): Int = manifestOf(bundled)?.version ?: 0

    private fun downloadedVersions(): List<Int> =
        root.listFiles()?.mapNotNull { f -> f.name.takeIf { f.isDirectory && it.startsWith("v") }?.drop(1)?.toIntOrNull() }?.sortedDescending() ?: emptyList()

    /** The content to use now: newest good downloaded copy, unless the app's own copy is newer. */
    fun active(): ContentSource {
        val wanted = runCatching { pointer.readText().trim().toInt() }.getOrNull()
        val candidates = (listOfNotNull(wanted) + downloadedVersions()).distinct()
        for (v in candidates) {
            val src = DirSource(File(root, "v$v"))
            if (v > bundledVersion() && usable(src)) {
                if (v != wanted) setPointer(v)          // rolled back: remember it
                return src
            }
        }
        return bundled
    }

    fun activeVersion(): Int = manifestOf(active())?.version ?: 0

    private fun setPointer(v: Int) {
        val tmp = File(root, "current.tmp")
        tmp.writeText(v.toString())
        Files.move(tmp.toPath(), pointer.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun sync(): SyncResult {
        val remote = Parse.manifest(JSONObject(String(fetch(baseUrl + "manifest.json"))))
        if (remote.minAppVersion > appVersion) {
            return SyncResult(activeVersion(), 0, 0, "New lessons need a newer Manzil app. Ask for the latest APK.")
        }
        val current = active()
        val currentManifest = manifestOf(current)
        if (remote.version <= (currentManifest?.version ?: 0)) return SyncResult(remote.version, 0, 0, "Up to date")
        val have = currentManifest?.files?.associateBy { it.path } ?: emptyMap()
        val stage = File(root, "stage-${remote.version}")
        stage.deleteRecursively()
        stage.mkdirs()
        var downloaded = 0
        var reused = 0
        try {
            for (f in remote.files) {
                val dest = File(stage, f.path)
                require(dest.canonicalPath.startsWith(stage.canonicalPath + File.separator)) { "Unsafe path ${f.path}" }
                val old = have[f.path]
                var bytes: ByteArray? = if (old != null && old.sha256 == f.sha256) current.read(f.path) else null
                if (bytes == null || !matches(bytes, f)) {
                    bytes = fetch(baseUrl + f.path)
                    downloaded++
                } else reused++
                if (!matches(bytes, f)) throw IOException("Download of ${f.path} was damaged; will try again later.")
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
            }
            validate(DirSource(stage))
            File(stage, "manifest.json").writeText(manifestJson(remote))
            val final = File(root, "v${remote.version}")
            final.deleteRecursively()
            Files.move(stage.toPath(), final.toPath(), StandardCopyOption.ATOMIC_MOVE)
            setPointer(remote.version)
        } catch (e: Exception) {
            stage.deleteRecursively()
            throw e
        }
        // Keep the new copy and one older copy (for rollback); remove the rest.
        downloadedVersions().drop(2).forEach { File(root, "v$it").deleteRecursively() }
        return SyncResult(remote.version, downloaded, reused, "Updated to content version ${remote.version}")
    }

    private fun manifestJson(m: Manifest): String = JSONObject()
        .put("schema", 3).put("version", m.version).put("minAppVersion", m.minAppVersion).put("created", m.created)
        .put("files", org.json.JSONArray().apply {
            m.files.forEach { put(JSONObject().put("path", it.path).put("sha256", it.sha256).put("size", it.size)) }
        }).toString()

    companion object {
        fun sha256(b: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        fun matches(b: ByteArray, f: ManifestFile) = b.size.toLong() == f.size && sha256(b) == f.sha256
    }
}
