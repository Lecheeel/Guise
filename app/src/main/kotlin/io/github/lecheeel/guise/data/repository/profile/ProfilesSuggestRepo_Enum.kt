package io.github.lecheeel.guise.data.repository.profile

import android.content.Context
import android.icu.text.Collator
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import java.util.Locale
import java.util.TimeZone

/**
 * This class represents a repository for storing and retrieving options for revising profiles.
 * It uses the provided context to generate lists of ProfileSuggest objects for various options.
 * @param context The context to use for generating the options.
 */
class ProfilesSuggestRepo_Enum(context: Context) {

    /**
     * A list of ProfileSuggest objects representing device characteristics options.
     */
    val characteristics = ProfileSuggest.create(
        "tablet" to "tablet",
        "nosdcard" to "nosdcard",
        "default" to "default"
    )

    /**
     * A list of ProfileSuggest objects representing language options.
     * The options are sorted by their display name.
     */
    val language = Locale.getAvailableLocales().map {
        ProfileSuggest(it.displayName, it.toString())
    }.sortedWith { o1, o2 ->
        Collator.getInstance().compare(o1.label, o2.label)
    }

    val timezones by lazy {
        TimeZone.getAvailableIDs().sorted().map { ProfileSuggest(it, it) }
    }

    val carrierCountries by lazy {
        val locale = context.resources.configuration.locales[0]
        val collator = Collator.getInstance(locale)
        Locale.getISOCountries().map { code ->
            val country = Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
            ProfileSuggest("$country ($code)", code.lowercase(Locale.ROOT))
        }.sortedWith { first, second -> collator.compare(first.label, second.label) }
    }

    /**
     * A list of ProfileSuggest objects representing boolean options.
     * The options are generated from the context's resources.
     */
    val boolean: List<ProfileSuggest<Boolean>> = ProfileSuggest.create(
        context,
        R.string.turn_on to true,
        R.string.turn_off to false
    )
}
