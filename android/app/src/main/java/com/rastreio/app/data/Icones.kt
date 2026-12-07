package com.rastreio.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.rastreio.app.modelo.Lojas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Os ícones de verdade das lojas, baixados uma vez pelo celular e guardados no app. Enquanto um ícone não
 * chega (sem internet, site fora), o selo com a sigla fica no lugar.
 */
object Icones {
    private val _imagens = MutableStateFlow<Map<String, Bitmap>>(emptyMap())

    /** Ícone por nome da loja (como em Lojas.sites). */
    val imagens: StateFlow<Map<String, Bitmap>> = _imagens

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    private fun pasta(context: Context) = File(context.filesDir, "icones").apply { mkdirs() }

    private fun arquivo(context: Context, loja: String) =
        File(pasta(context), loja.lowercase().replace(Regex("[^a-z0-9]"), "_") + ".png")

    fun icone(loja: String): Bitmap? = Lojas.chave(loja)?.let { _imagens.value[it] }

    /** Lê os que já estão guardados e baixa os que faltam. */
    suspend fun preparar(context: Context) = withContext(Dispatchers.IO) {
        val lidos = Lojas.sites.keys.mapNotNull { loja ->
            arquivo(context, loja).takeIf { it.exists() }?.let { f -> BitmapFactory.decodeFile(f.path)?.let { loja to it } }
        }.toMap()
        _imagens.value = lidos
        for ((loja, site) in Lojas.sites) {
            if (loja in lidos) continue
            val img = baixar(site) ?: continue
            arquivo(context, loja).outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
            _imagens.value = _imagens.value + (loja to img)
        }
    }

    /** O ícone em alta do site (o mesmo que o Chrome mostra), ou null se só houver um pequeno demais. */
    private fun baixar(site: String): Bitmap? {
        val enderecos = listOf("https://$site", "https://www.$site").flatMap { base ->
            listOf(
                "https://t1.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=$base&size=128",
                "$base/apple-touch-icon.png",
                "https://www.google.com/s2/favicons?domain_url=$base&sz=128",
                "$base/favicon.ico", // o do próprio site (Azul: app.azullogistica.com.br/favicon.ico)
            )
        }
        var melhor: Bitmap? = null
        for (u in enderecos) {
            val img = runCatching {
                http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/131 Mobile").build())
                    .execute().use { r ->
                        if (!r.isSuccessful) null else r.body.bytes().let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    }
            }.getOrNull() ?: continue
            if (img.width >= 96) return img
            if (img.width > (melhor?.width ?: 31)) melhor = img
        }
        return melhor
    }
}
