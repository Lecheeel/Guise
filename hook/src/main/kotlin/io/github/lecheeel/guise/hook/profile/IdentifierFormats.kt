package io.github.lecheeel.guise.hook.profile

/** Input checks for identifier values that have stable platform-defined formats. */
object IdentifierFormats {
    private val macAddress = Regex("^[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}$")
    private val meidHex = Regex("^[0-9a-fA-F]{14}$")
    private val meidDecimal = Regex("^[0-9]{18}$")
    private val imsi = Regex("^[0-9]{14,15}$")
    private val iccid = Regex("^[0-9]{18,22}$")
    private val printableIdentifier = Regex("^[^\\p{Cntrl}\\s]{1,128}$")

    fun isMacAddress(value: String?): Boolean {
        if (value == null || !macAddress.matches(value)) return false
        val firstOctet = value.substringBefore(':').toInt(16)
        return (firstOctet and 1) == 0 && value != "00:00:00:00:00:00"
    }

    fun isImei(value: String?): Boolean =
        value != null && value.length == 15 && value.all { it in '0'..'9' } && hasLuhnCheckDigit(value)

    fun isMeid(value: String?): Boolean =
        value != null && (meidHex.matches(value) || meidDecimal.matches(value))

    fun isImsi(value: String?): Boolean = value != null && imsi.matches(value)

    fun isIccid(value: String?): Boolean = value != null && iccid.matches(value)

    fun isAdvertisingIdentifier(value: String?): Boolean =
        value != null && printableIdentifier.matches(value)

    fun isSerialNumber(value: String?): Boolean =
        value != null && printableIdentifier.matches(value)

    private fun hasLuhnCheckDigit(value: String): Boolean {
        val sum = value.reversed().mapIndexed { index, char ->
            val digit = char.digitToInt()
            if (index % 2 == 1) (digit * 2).let { if (it > 9) it - 9 else it } else digit
        }.sum()
        return sum % 10 == 0
    }
}
