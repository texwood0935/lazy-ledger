package com.lazyledger.app.data.model

enum class CurrencyCode(
    val code: String,
    val shortSymbol: String,
    val displayLabel: String,
    val minorScale: Long,
    val fractionDigits: Int
) {
    JPY(
        code = "JPY",
        shortSymbol = "¥",
        displayLabel = "日元 JPY",
        minorScale = 1L,
        fractionDigits = 0
    ),
    CNY(
        code = "CNY",
        shortSymbol = "CN¥",
        displayLabel = "人民币 CNY",
        minorScale = 100L,
        fractionDigits = 2
    )
}
