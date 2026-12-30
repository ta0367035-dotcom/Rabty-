package com.example.contacts

import com.example.data.CountryList
import com.example.model.Country
import java.security.MessageDigest

object PhoneNumberHelper {

    /**
     * Normalizes raw phone numbers (e.g., "0300-1234567", "0092 300 1234567", "+966 50 123 4567")
     * into strict E.164 format ("+923001234567"). Returns null when input cannot form a valid number.
     */
    fun normalizeToE164(rawNumber: String, defaultDialCode: String = "+92"): String? {
        val trimmed = rawNumber.trim()
        if (trimmed.isEmpty()) return null

        val cleanDefaultDial = defaultDialCode.trim()
            .let { if (it.startsWith("+")) it else "+$it" }
            .filterIndexed { idx, ch -> (idx == 0 && ch == '+') || ch.isDigit() }
            .ifBlank { "+92" }

        val candidate = when {
            trimmed.startsWith("+") -> {
                "+" + trimmed.drop(1).filter { it.isDigit() }
            }
            trimmed.startsWith("00") -> {
                "+" + trimmed.drop(2).filter { it.isDigit() }
            }
            else -> {
                val localDigits = trimmed.filter { it.isDigit() }.trimStart('0')
                if (localDigits.isEmpty()) return null
                // If user passed dial code digits without '+', avoid doubling default dial code
                val defaultDigits = cleanDefaultDial.drop(1)
                if (localDigits.startsWith(defaultDigits) && localDigits.length >= defaultDigits.length + 7) {
                    "+$localDigits"
                } else {
                    "$cleanDefaultDial$localDigits"
                }
            }
        }

        val digitCount = candidate.drop(1).length
        return if (digitCount in 7..15) candidate else null
    }

    /**
     * Deterministic lowercase SHA-256 hex digest of a normalized E.164 phone number for
     * privacy-preserving contact discovery lookups against Firestore.
     */
    fun sha256Hex(normalizedE164: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizedE164.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    fun inferCountryFromE164(
        normalizedE164: String,
        fallback: Country = CountryList.defaultCountry
    ): Country {
        val sortedByDialLength = CountryList.allCountries.sortedByDescending { it.dialCode.length }
        return sortedByDialLength.firstOrNull { normalizedE164.startsWith(it.dialCode) } ?: fallback
    }
}
