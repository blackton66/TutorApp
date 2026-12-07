package com.example.tutorapp.bank

data class ParsedPush(
    val amount: Double,
    val sender: String,
    val cardTail: String,
    val raw: String
)

object BankPushParser {

    private val AMOUNT = Regex("""(\d[\d\s\u00a0]{0,12}(?:[.,]\d{1,2})?)\s*(?:₽|руб\.?|RUB|rub)""", RegexOption.IGNORE_CASE)
    private val SENDER = Regex("""(?:от|From|sender:|плательщик:)\s*([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё .\-]{2,60})""")
    private val CARD = Regex("""\*?\*?\s?(\d{4})\s*$""")

    fun parse(text: String): ParsedPush? {
        val clean = text.replace("\r", " ").replace("\n", " ").replace("\u00a0", " ").trim()
        if (clean.isBlank()) return null

        val m = AMOUNT.find(clean) ?: return null
        val amountRaw = m.groupValues[1].replace(" ", "").replace("\u00a0", "").replace(",", ".")
        val amount = amountRaw.toDoubleOrNull() ?: return null
        if (amount <= 0) return null

        var sender = SENDER.find(clean)?.groupValues?.get(1)?.trim().orEmpty()
        sender = sender
            .replace(Regex("""(?i)\s*(карта|card|счет|счёт|account).*$"""), "")
            .trim(' ', '.', ',', '-')

        val cardTail = CARD.find(clean)?.groupValues?.get(1).orEmpty()
        return ParsedPush(amount, sender, cardTail, clean)
    }
}