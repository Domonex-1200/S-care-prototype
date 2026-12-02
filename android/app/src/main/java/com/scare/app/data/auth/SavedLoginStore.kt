package com.scare.app.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Deliberately excludes the password and the access token. */
class SavedLogin(val email: String? = null, val refreshToken: String? = null)

interface SavedLoginStore {
    fun read(): SavedLogin
    fun save(value: SavedLogin): Boolean
}

/** Encrypted, atomic storage under noBackupFilesDir, partitioned by server origin. */
class AndroidSavedLoginStore(directory: File, originKey: String) : SavedLoginStore {
    private val file = AtomicFile(File(directory, "saved-login-${originKey}.bin"))
    private val alias = "scare-login-${originKey}"

    @Synchronized override fun read(): SavedLogin = try {
        val encrypted = file.openRead().use { stream ->
            val length = stream.available()
            require(length in 29..2_048)
            ByteArray(length).also { DataInputStream(stream).readFully(it) }
        }
        require(encrypted.size in 29..2_048 && encrypted[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, encrypted.copyOfRange(1, 13)))
        DataInputStream(ByteArrayInputStream(cipher.doFinal(encrypted, 13, encrypted.size - 13))).use {
            SavedLogin(it.readUTF().ifEmpty { null }, it.readUTF().ifEmpty { null }).also { _ -> require(it.read() == -1) }
        }
    } catch (_: FileNotFoundException) {
        SavedLogin()
    } catch (_: Exception) {
        file.delete()
        SavedLogin()
    }

    @Synchronized override fun save(value: SavedLogin): Boolean {
        if (value.email == null && value.refreshToken == null) {
            file.delete()
            return !file.baseFile.exists()
        }
        return try {
            require(value.email.orEmpty().length <= 255 && value.refreshToken.orEmpty().length <= 512)
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { it.writeUTF(value.email.orEmpty()); it.writeUTF(value.refreshToken.orEmpty()) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            require(cipher.iv.size == 12)
            val encrypted = byteArrayOf(1) + cipher.iv + cipher.doFinal(bytes.toByteArray())
            val output = file.startWrite()
            try {
                output.write(encrypted)
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
            true
        } catch (_: Exception) {
            file.delete()
            false
        }
    }

    private fun key(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
}
