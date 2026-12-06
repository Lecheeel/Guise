package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.data.domain.ProfileSuggest
import java.security.SecureRandom
import java.util.UUID
import kotlin.random.Random

private typealias RandomRepo<T> = ProfilesSuggestRepo.Random<T>

@OptIn(ExperimentalStdlibApi::class)
val AndroidIdRandomRepo = RandomRepo {
    val hexString = ByteArray(8).apply { SecureRandom().nextBytes(this) }.toHexString()
    ProfileSuggest(hexString, hexString)
}

val MacAddressRandomRepo = RandomRepo {
    val bytes = ByteArray(6).apply { SecureRandom().nextBytes(this) }
    bytes[0] = ((bytes[0].toInt() and 0xfc) or 0x02).toByte()
    val macAddress = bytes.joinToString(":") { it.toUByte().toString(16).padStart(2, '0') }
    ProfileSuggest(macAddress, macAddress)
}

private val identifierRandom = SecureRandom()

private fun randomDigits(length: Int): String = buildString(length) {
    repeat(length) { append(identifierRandom.nextInt(10)) }
}

private fun randomLuhnIdentifier(body: String): String {
    val sum = body.reversed().mapIndexed { index, char ->
        val digit = char.digitToInt()
        if (index % 2 == 0) (digit * 2).let { if (it > 9) it - 9 else it } else digit
    }.sum()
    return body + ((10 - sum % 10) % 10)
}

val ImeiRandomRepo = RandomRepo {
    val body = randomDigits(14)
    val imei = randomLuhnIdentifier(body)
    ProfileSuggest(imei, imei)
}

val MeidRandomRepo = RandomRepo {
    val alphabet = "0123456789ABCDEF"
    val meid = buildString(14) { repeat(14) { append(alphabet[identifierRandom.nextInt(alphabet.length)]) } }
    ProfileSuggest(meid, meid)
}

val ImsiRandomRepo = RandomRepo {
    val imsi = "001" + randomDigits(12)
    ProfileSuggest(imsi, imsi)
}

val IccidRandomRepo = RandomRepo {
    val iccid = randomLuhnIdentifier("89" + randomDigits(17))
    ProfileSuggest(iccid, iccid)
}

val AdvertisingIdRandomRepo = RandomRepo {
    val id = UUID.randomUUID().toString()
    ProfileSuggest(id, id)
}

val SerialNumberRandomRepo = RandomRepo {
    val alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    val serial = buildString(16) { repeat(16) { append(alphabet[identifierRandom.nextInt(alphabet.length)]) } }
    ProfileSuggest(serial, serial)
}

val WiFiNameRandomRepo = RandomRepo {
    val wifiBrand = listOf("TP-Link", "ASUS", "Xiaomi", "HUAWEI")
    val randomString = (1..(4..8).random()).joinToString("") { ('A'..'Z').random().toString() }
    val wifiName = listOf(
        wifiBrand.random(),
        randomString,
        if (Random.nextBoolean()) "5G" else ""
    ).joinToString("-")
    ProfileSuggest(wifiName, wifiName)
}
