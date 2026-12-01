package org.deepmatcha.mad.backend

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.deepmatcha.mad.backend.ai.AnalysisSecrets
import org.deepmatcha.mad.backend.ai.AndroidKeystoreSecrets

/** Stores only authenticated ciphertext; school passwords and profile fields never enter the cache. */
internal class CanvasSessionStorage(
    val directory: File,
    private val secrets: AnalysisSecrets = AndroidKeystoreSecrets("org.deepmatcha.mad.canvas.session.v1"),
) {
    private val sessionFile = File(directory, "session.v1")

    class Credential(val account: String, val token: String)

    fun load(): Credential? {
        if (!sessionFile.exists()) return null
        check(sessionFile.length() in 1..65536)
        val clear = secrets.unseal(sessionFile.readText())
        val separator = clear.indexOf('\n')
        check(separator == 64)
        val account = clear.substring(0, separator)
        val token = clear.substring(separator + 1)
        check(account.matches(Regex("[0-9a-f]{64}")) && token.isNotBlank())
        return Credential(account, token)
    }

    fun save(credential: Credential) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create school storage")
        val ciphertext = secrets.seal(credential.account + "\n" + credential.token)
        val temporary = File.createTempFile("session-", ".tmp", directory)
        try {
            FileOutputStream(temporary).use {
                it.write(ciphertext.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            Files.move(temporary.toPath(), sessionFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    fun forget() {
        Files.deleteIfExists(sessionFile.toPath())
    }

    companion object {
        fun accountKey(id: String): String = MessageDigest.getInstance("SHA-256")
            .digest("eclass3.cau.ac.kr/$id".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
