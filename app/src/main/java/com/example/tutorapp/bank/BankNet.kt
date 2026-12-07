package com.example.tutorapp.bank

/** Доступ к облаку для экрана «Оплата из пуша» и даты рождения на телефоне. */
object BankNet {
    const val URL = "https://slsrantwlvtfdgbbfuxd.supabase.co"
    const val KEY = "sb_publishable_lBSbKX22QiEI6hQp6oscNA_gSuRk9jA"

    fun ready(): Boolean = KEY.startsWith("sb_") || KEY.startsWith("eyJ")
}