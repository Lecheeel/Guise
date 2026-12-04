package io.github.lecheeel.guise.ui.screen.profile.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.CarrierNumberOptions
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.data.repository.profile.carrierPresets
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
    val countries = koinInject<ProfilesSuggestRepo_Enum>().carrierCountries
    val regions = remember(countries) { countries.filter { country -> carrierPresets.any { it.country == country.value } } }
    val current = profile.carrierCountry()
    var region by remember { mutableStateOf(regions.firstOrNull { it.value == current }) }
    val selectedRegion = region
    Text(
        stringResource(R.string.profile_carrier_preset),
        Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge,
    )
    if (selectedRegion == null) {
        ProfileOptionList(regions, current) { region = it }
    } else {
        TextButton(onClick = { region = null }) { Text(selectedRegion.label) }
        val options = remember(selectedRegion) {
            carrierPresets.filter { it.country == selectedRegion.value }.map { preset ->
                ProfileSuggest("${preset.simName} (${preset.plmn})", preset)
            }
        }
        key(selectedRegion.value) {
            ProfileOptionList(options, options.firstOrNull { it.value.plmn == profile.simOperator }?.value) {
                val applied = it.value.applyTo(profile)
                state.updateAndDone(if (simulateSimPresence) applied else applied.copy(simPresent = profile.simPresent))
            }
        }
    }
}

@Composable
internal fun CarrierPhoneNumberEditor(state: ProfileReviseState) {
    val profile by state.profilesState
    val assets = LocalContext.current.assets
    val country = profile.carrierCountry()
    val plmn = profile.simOperator
    val loaded by produceState<Result<CarrierNumberOptions>?>(null, assets, country, plmn) {
        value = withContext(Dispatchers.IO) {
            try {
                Result.success(loadCarrierNumberOptions(assets, country, plmn))
            } catch (error: IOException) {
                Result.failure(error)
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            }
        }
    }
    val options = loaded?.getOrNull()
    var staging by remember { mutableStateOf(profile.simPhoneNumber.orEmpty()) }
    var choosingCity by remember { mutableStateOf(false) }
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
        country == null -> R.string.profile_phone_region_required
        loaded?.isFailure == true -> R.string.profile_phone_rules_unavailable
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
