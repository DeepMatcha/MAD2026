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

    class Credential(val account: String, val token: String, val oauth: OAuth? = null)

    class OAuth(
        val brokerId: String,
        val refreshToken: String,
        val expiresAt: Long,
        val needsProfileCheck: Boolean = false,
    )

    fun load(): Credential? {
        if (!sessionFile.exists()) return null
        check(sessionFile.length() in 1..65536)
        val clear = secrets.unseal(sessionFile.readText())
        val fields = clear.split('\n')
        if (fields.size == 2 && accountPattern.matches(fields[0]) && fields[1].isNotBlank()) {
            return Credential(fields[0], fields[1])
        }
        check(fields.size == 7 && fields[0] == "oauth-v1" && accountPattern.matches(fields[1]))
        check(fields[2].isNotBlank() && fields[3].isNotBlank() && fields[4].isNotBlank())
        return Credential(fields[1], fields[2], OAuth(fields[3], fields[4],
            fields[5].toLong(), fields[6].toBooleanStrict()))
    }

    fun save(credential: Credential) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create school storage")
        val oauth = credential.oauth
        val plaintext = if (oauth == null) credential.account + "\n" + credential.token else
            listOf("oauth-v1", credential.account, credential.token, oauth.brokerId, oauth.refreshToken,
                oauth.expiresAt.toString(), oauth.needsProfileCheck.toString()).joinToString("\n")
        val ciphertext = secrets.seal(plaintext)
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
        private val accountPattern = Regex("[0-9a-f]{64}")
        fun accountKey(id: String): String = MessageDigest.getInstance("SHA-256")
            .digest("eclass3.cau.ac.kr/$id".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
