package com.example.barcheck

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Product(val name: String, val brand: String?, val image: String?, val source: String)
enum class Verdict { INVALID, UNKNOWN, REGISTERED }
data class ScanResult(val code: String, val verdict: Verdict, val product: Product?, val notes: List<String>)

object Verifier {

    fun gtinValid(code: String): Boolean {
        if (!code.all { it.isDigit() } || code.length !in listOf(8, 12, 13, 14)) return false
        val d = code.map { it - '0' }
        var sum = 0
        d.dropLast(1).reversed().forEachIndexed { i, v -> sum += if (i % 2 == 0) v * 3 else v }
        return (10 - sum % 10) % 10 == d.last()
    }

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "BarCheck/1.0 (Android)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
    } catch (e: Exception) { null }

    private fun openFacts(host: String, code: String): Product? {
        val body = get("https://$host/api/v2/product/$code.json?fields=product_name,brands,image_front_url") ?: return null
        val j = JSONObject(body)
        if (j.optInt("status") != 1) return null
        val p = j.getJSONObject("product")
        val name = p.optString("product_name")
        if (name.isBlank()) return null
        return Product(name, p.optString("brands").ifBlank { null }, p.optString("image_front_url").ifBlank { null }, host)
    }

    private fun upcItemDb(code: String): Product? { val body = get("https://api.upcitemdb.com/prod/trial/lookup?upc=$code") ?: return null
        val items = JSONObject(body).optJSONArray("items") ?: return null
        if (items.length() == 0) return null
        val i = items.getJSONObject(0)
        val img = i.optJSONArray("images")?.optString(0)
        return Product(i.optString("title"), i.optString("brand").ifBlank { null }, img?.ifBlank { null }, "UPCitemdb")
    }

    suspend fun check(code: String): ScanResult = withContext(Dispatchers.IO) {
        val notes = mutableListOf<String>()
        val numeric = code.all { it.isDigit() }

        if (numeric && !gtinValid(code)) {
            return@withContext ScanResult(code, Verdict.INVALID, null,
                listOf("The check digit is wrong or the length is unusual. Genuine printed barcodes are almost always valid. Be cautious."))
        }
        if (!numeric) notes += if (code.startsWith("http")) "QR code with a web link. It may be a brand verification page, or a scam. Check the domain before trusting it." else "QR code with text/data, not a standard product barcode."

        val product = if (numeric) {
            openFacts("world.openfoodfacts.org", code)
                ?: openFacts("world.openbeautyfacts.org", code)
                ?: openFacts("world.openproductsfacts.org", code)
                ?: upcItemDb(code)
        } else null

        if (product == null) {
            notes += "No match in public databases. This is common for local or new products and does not mean it is fake."
            ScanResult(code, Verdict.UNKNOWN, null, notes)
        } else {
            notes += "The barcode is registered to this product. Compare name, brand and packaging with what you hold."
            notes += "A barcode cannot prove authenticity: counterfeits can copy it. Check seals, batch/expiry, and the brand's official verification method."
            ScanResult(code, Verdict.REGISTERED, product, notes)
        }
    }
}
