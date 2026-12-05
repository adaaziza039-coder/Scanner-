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

    private fun upcItemDb(code: String): Product? {
