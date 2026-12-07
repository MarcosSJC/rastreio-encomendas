package com.rastreio.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Protege segredos (a senha de app do e-mail) com uma chave do Android Keystore, que não sai do celular — o
 * equivalente à proteção do Windows (DPAPI) no PC. Num backup restaurado em outro aparelho não abre: aí é só
 * conectar o e-mail de novo.
 */
object Cofre {
    private const val CHAVE = "rastreio-cofre"
    private const val ALGORITMO = "AES/GCM/NoPadding"

    private fun chave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(CHAVE, null) as? SecretKey)?.let { return it }
        val gerador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gerador.init(
            KeyGenParameterSpec.Builder(CHAVE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gerador.generateKey()
    }

    fun proteger(texto: String): String {
        val c = Cipher.getInstance(ALGORITMO).apply { init(Cipher.ENCRYPT_MODE, chave()) }
        return Base64.getEncoder().encodeToString(c.iv + c.doFinal(texto.toByteArray()))
    }

    /** O texto guardado, ou "" se não abrir. */
    fun abrir(protegido: String): String = runCatching {
        val bytes = Base64.getDecoder().decode(protegido)
        val c = Cipher.getInstance(ALGORITMO).apply { init(Cipher.DECRYPT_MODE, chave(), GCMParameterSpec(128, bytes, 0, 12)) }
        String(c.doFinal(bytes, 12, bytes.size - 12))
    }.getOrDefault("")
}
