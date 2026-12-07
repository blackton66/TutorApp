package com.example.tutorapp.bank

import android.content.Context

/** Тонкая настройка ловли банковских пушей и SMS. */
object BankPushSettings {

    private const val PREFS = "itutor_bank_settings"

    val DEFAULT_PACKAGES = listOf(
        "sberbank", "sber_bank", "sbank", "vtb", "bankvtb", "tinkoff", "tbank", "t-bank",
        "alfa", "alfabank", "gazprombank", "gpb", "raiffeisen", "otp", "sovcom", "halva",
        "mtsbank", "mts_bank", "yoomoney", "yandex.money", "postbank", "uralsib",
        "openbank", "rocketbank", "monobank", "privatbank", "psb", "domrf", "credit_europe"
    )

    val DEFAULT_KEYWORDS = listOf(
        "поступлени", "зачислени", "пополнени", "перевод вам", "получен перевод",
        "входящий перевод", "зачислено на счёт", "cash in", "money in"
    )

    val DEFAULT_IGNORE = listOf(
        "возврат", "отклонён", "отклонена", "списание", "подписка", "автоплатёж",
        "комиссия", "блокировк", "арест", "refund", "charge", "subscription", "payment failed"
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readSet(ctx: Context, key: String, defaults: List<String>): Set<String> {
        val raw = prefs(ctx).getString(key, null) ?: return defaults.toSet()
        return raw.split("|").filter { it.isNotBlank() }.map { it.trim() }.toSet()
    }

    private fun writeSet(ctx: Context, key: String, values: Set<String>) {
        prefs(ctx).edit().putString(key, values.joinToString("|")).apply()
    }

    fun packages(ctx: Context): Set<String> = readSet(ctx, "packages", DEFAULT_PACKAGES)
    fun setPackages(ctx: Context, v: Set<String>) = writeSet(ctx, "packages", v)

    fun keywords(ctx: Context): Set<String> = readSet(ctx, "keywords", DEFAULT_KEYWORDS)
    fun setKeywords(ctx: Context, v: Set<String>) = writeSet(ctx, "keywords", v)

    fun ignoreWords(ctx: Context): Set<String> = readSet(ctx, "ignore", DEFAULT_IGNORE)
    fun setIgnoreWords(ctx: Context, v: Set<String>) = writeSet(ctx, "ignore", v)

    fun resetDefaults(ctx: Context) {
        prefs(ctx).edit().remove("packages").remove("keywords").remove("ignore").apply()
    }

    fun minAmount(ctx: Context): Double = prefs(ctx).getFloat("min_amount", 0f).toDouble()
    fun setMinAmount(ctx: Context, v: Double) =
        prefs(ctx).edit().putFloat("min_amount", v.toFloat()).apply()

    /** true = ловим ТОЛЬКО приложения из списка; ключевики не спасают чужие пакеты. */
    fun strictPackages(ctx: Context): Boolean = prefs(ctx).getBoolean("strict_packages", false)
    fun setStrictPackages(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("strict_packages", v).apply()

    fun smsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("sms_enabled", true)
    fun setSmsEnabled(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("sms_enabled", v).apply()

    fun autoCreate(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_create", false)
    fun setAutoCreate(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("auto_create", v).apply()

    fun isBankPackage(ctx: Context, pkg: String): Boolean {
        val p = pkg.lowercase()
        return packages(ctx).any { p.contains(it) }
    }

    fun matchesKeyword(ctx: Context, text: String): Boolean =
        keywords(ctx).any { text.contains(it, ignoreCase = true) }

    fun isIgnored(ctx: Context, text: String): Boolean =
        ignoreWords(ctx).any { text.contains(it, ignoreCase = true) }
}