package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.CarrierCatalog
import io.github.lecheeel.guise.data.repository.profile.CarrierNumberOptions
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.data.repository.profile.carrierPlmnSearchKey
import io.github.lecheeel.guise.data.repository.profile.carrierPresets
import io.github.lecheeel.guise.data.repository.profile.carrierSearchKey
import io.github.lecheeel.guise.data.repository.profile.chinaOperator
import io.github.lecheeel.guise.data.repository.profile.loadCarrierNumberOptions
import io.github.lecheeel.guise.data.repository.profile.normalizePhoneNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.IOException
import java.util.Locale

@Composable
internal fun CarrierPresetEditor(state: ProfileReviseState, simulateSimPresence: Boolean) {
    val profile by state.profilesState
    val assets = LocalContext.current.assets
    val catalog by produceState<CarrierCatalog?>(null, assets) { value = CarrierCatalog.load(assets) }
    val available = catalog ?: CarrierCatalog.Curated
    val countries = koinInject<ProfilesSuggestRepo_Enum>().carrierCountries
    val names = remember(countries) { countries.associate { it.value to it.label } }
    var region by rememberSaveable { mutableStateOf(profile.carrierCountry()) }
    var choosingRegion by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    Text(
        stringResource(R.string.profile_carrier_preset),
        Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge,
    )
    if (catalog == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (choosingRegion) {
        TextButton(onClick = {
            region = null
            choosingRegion = false
        }) {
            Text(stringResource(R.string.profile_carrier_all_regions))
        }
        val regions = remember(available, countries, names) {
            countries.filter { it.value in available.countries } + (available.countries - names.keys).sorted().map {
                ProfileSuggest(it.uppercase(Locale.ROOT), it)
            }
        }
        ProfileOptionList(regions, region) {
            region = it.value
            choosingRegion = false
        }
        return
    }

    val regionLabel = region?.let { names[it] ?: it.uppercase(Locale.ROOT) }
        ?: stringResource(R.string.profile_carrier_all_regions)
    TextButton(onClick = { choosingRegion = true }) {
        Text(stringResource(R.string.profile_carrier_filter_region, regionLabel))
    }
    OutlinedTextField(
        value = search,
        onValueChange = { search = it },
        label = { Text(stringResource(R.string.profile_carrier_search)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
    val options = remember(available, region, names) {
        available.presetsFor(region).map { preset ->
            val location = if (region == null) " · ${names[preset.country] ?: preset.country.uppercase(Locale.ROOT)}" else ""
            val option = ProfileSuggest("${preset.simName} (${preset.plmn})$location", preset)
            option to "${option.label} ${preset.networkName}".carrierSearchKey()
        }
    }
    val matches = remember(options, search) {
        val normalized = search.carrierSearchKey()
        val code = search.carrierPlmnSearchKey()
        options.mapNotNull { (option, searchKey) ->
            option.takeIf { normalized in searchKey || (code != null && code in option.value.plmn) }
        }
    }
    val currentCountry = profile.carrierCountry() ?: available.countryFor(profile.simOperator)
    val selected = matches.firstOrNull { it.value.plmn == profile.simOperator && it.value.country == currentCountry }?.value
    if (matches.isEmpty() && catalog != null) {
        Text(stringResource(R.string.settings_no_results), Modifier.padding(16.dp))
    }
    key(region) {
        ProfileOptionList(matches, selected, showSearch = false) {
            val applied = it.value.applyTo(profile).alignImsiWithOperator()
            state.updateAndDone(if (simulateSimPresence) applied else applied.copy(simPresent = profile.simPresent))
        }
    }
}

@Composable
internal fun CarrierPhoneNumberEditor(state: ProfileReviseState) {
    val profile by state.profilesState
    val assets = LocalContext.current.assets
    val country = profile.carrierCountry()
    val plmn = profile.simOperator
    val loaded by produceState<Result<Pair<String?, CarrierNumberOptions>>?>(null, assets, country, plmn) {
        value = withContext(Dispatchers.IO) {
            try {
                val region = country ?: plmn?.let { CarrierCatalog.load(assets).countryFor(it) }
                Result.success(region to loadCarrierNumberOptions(assets, region, plmn))
            } catch (error: IOException) {
                Result.failure(error)
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            }
        }
    }
    val resolved = loaded?.getOrNull()
    val options = resolved?.second
    var staging by rememberSaveable { mutableStateOf(profile.simPhoneNumber.orEmpty()) }
    var choosingCity by rememberSaveable { mutableStateOf(false) }
    val city = remember(options, staging) { options?.cityFor(staging) }
    if (choosingCity && options != null) {
        Text(
            stringResource(R.string.profile_phone_choose_city),
            Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = { choosingCity = false }) { Text(stringResource(R.string.cancel)) }
        val cities = remember(options) { options.cities.keys.map { ProfileSuggest(it, it) } }
        ProfileOptionList(cities, city) {
            options.generate(it.value)?.let { number -> staging = number }
            choosingCity = false
        }
        return
    }

    val normalized = normalizePhoneNumber(staging)
    val valid = ProfileReviseEditor.SimPhoneNumber.validator(normalized.takeUnless { staging.isBlank() })
    val applyNumber = {
        if (valid) state.updateAndDone(profile.copy(simPhoneNumber = normalized.ifEmpty { null }))
    }
    OutlinedTextField(
        value = staging,
        onValueChange = { staging = it },
        label = { Text(stringResource(R.string.profile_sim_phone_number)) },
        supportingText = {
            Text(stringResource(if (valid) R.string.profile_phone_simulation_detail else R.string.profile_invalid_value))
        },
        singleLine = true,
        isError = !valid,
        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { applyNumber() }),
    )
    val cityOptions = options?.cities.orEmpty()
    if (cityOptions.isNotEmpty()) {
        TextButton(onClick = { choosingCity = true }) {
            Text(city ?: stringResource(R.string.profile_phone_choose_city))
        }
    }
    val message = when {
        loaded?.isFailure == true -> R.string.profile_phone_rules_unavailable
        resolved != null && resolved.first == null -> R.string.profile_phone_region_required
        options != null && cityOptions.isEmpty() && options.region == null -> R.string.profile_phone_rules_unavailable
        else -> null
    }
    message?.let {
        Text(stringResource(it), modifier = Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            enabled = city != null || options?.region != null,
            onClick = { options?.generate(city)?.let { staging = it } },
        ) { Text(stringResource(R.string.profile_phone_generate)) }
        Button(onClick = applyNumber, enabled = valid) { Text(stringResource(R.string.confirm)) }
    }
}

private fun Profiles.carrierCountry(): String? =
    simCountryIso?.lowercase(Locale.ROOT) ?: carrierPresets.firstOrNull { it.plmn == simOperator }?.country
        ?: "cn".takeIf { chinaOperator(simOperator) != null }
