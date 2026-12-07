package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo
import io.github.lecheeel.guise.ui.style.OutlinedTextFieldTransparentBorderColor
import io.github.lecheeel.guise.util.asciiDecimalDigits
import org.koin.compose.koinInject


@Composable
private fun BasicTextReviseEditor(
    value: String?,
    onDone: (String?) -> Unit,
    label: String,
    placeholder: String,
    suggestRepo: ProfilesSuggestRepo?,
    validator: (String) -> Boolean = { true },
    keyboardType: KeyboardType = KeyboardType.Text,
    number: Boolean = false,
    multiline: Boolean = false,
    supportingText: (@Composable (String) -> Unit)? = null,
) {
    val focusRequester = remember { FocusRequester() }
    var staging by rememberSaveable { mutableStateOf(value.orEmpty()) }
    val valid = staging.isBlank() || validator(staging)
    val onStagingValueChange: (String) -> Unit = { staging = it }
    val trailingIcon = @Composable {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = staging.isNotBlank()) {
                IconButton(onClick = { staging = "" }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.settings_reset_value, label))
                }
            }
        }
    }

    ListItem(
        content = { Text(text = label, style = MaterialTheme.typography.titleLarge) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )

    TextField(
        value = staging,
        onValueChange = onStagingValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        placeholder = { Text(text = placeholder) },
        textStyle = if (number) LocalTextStyle.current.copy(textDirection = TextDirection.Ltr) else LocalTextStyle.current,
        trailingIcon = trailingIcon,
        singleLine = !multiline,
        isError = !valid,
        supportingText = if (!valid) {
            { Text(stringResource(R.string.profile_invalid_value)) }
        } else if (supportingText != null) {
            { supportingText(staging) }
        } else null,
        keyboardOptions = KeyboardOptions(
            imeAction = if (multiline) ImeAction.Default else ImeAction.Done,
            keyboardType = keyboardType
        ),
        keyboardActions = KeyboardActions(
            onDone = { if (valid) onDone(staging.takeIf { it.isNotBlank() }) },
        ),
        shape = MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(
            unfocusedIndicatorColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
        )
    )

    Button(
        onClick = { onDone(staging.takeIf { it.isNotBlank() }) },
        enabled = valid,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = MaterialTheme.shapes.medium
    ) {
        Text(text = stringResource(id = R.string.confirm))
    }

    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
    }


    @Composable
    fun SuggestItem(currentValue: String, suggest: ProfileSuggest<*>) {
        val selected = suggest.value.toString() == currentValue
        val containerColor =
            if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent

        ListItem(
            content = { Text(text = suggest.label) },
            modifier = Modifier.clickable { onStagingValueChange.invoke(suggest.value.toString()) },
            colors = ListItemDefaults.colors(containerColor = containerColor)
        )
    }


    /**
     * Random Suggestions Repo Content
     */
    @Composable
    fun ProfilesSuggestRepo.Random<*>.Content() {
        val getter = { generate(6).toList() }
        var suggests by remember(this) {
            mutableStateOf(getter.invoke())
        }

        Box {
            LazyColumn(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                items(suggests) { SuggestItem(suggest = it, currentValue = staging) }
            }
            FilledIconButton(
                onClick = { suggests = getter.invoke() },
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
            }
        }
    }

    @Composable
    fun ProfilesSuggestRepo.Local<*>.Content() {
        val suggests = remember { get() }
        val state = rememberLazyListState()
        LazyColumn(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surface),
            state = state
        ) {
            items(suggests) {
                SuggestItem(
                    suggest = it,
                    currentValue = staging
                )
            }
        }

        LaunchedEffect(Unit) {
            suggests.indexOfFirst { it.value.toString() == staging }.takeIf { it != -1 }?.let {
                state.scrollToItem(it)
            }
        }
    }

    when (suggestRepo) {
        is ProfilesSuggestRepo.Random<*> -> suggestRepo.Content()
        is ProfilesSuggestRepo.Local<*> -> suggestRepo.Content()
        else -> Unit
    }
}

@Composable
fun ProfileReviseEditor.Text.EditorContent(
    state: ProfileReviseState,
    placeholders: Profiles,
) {
    val profiles by state.profilesState
    val suggestions = remember(this, profiles) { suggestRepo(profiles) }
    BasicTextReviseEditor(
        value = value.invoke(profiles),
        onDone = { state.updateAndDone(onValueChange.invoke(profiles, it)) },
        label = stringResource(title),
        placeholder = value(placeholders)?.let(display).orEmpty(),
        suggestRepo = suggestions,
        validator = validator,
        multiline = multiline
    )
}


@Composable
fun <T : Number> ProfileReviseEditor.TextNumber<T>.EditorContent(state: ProfileReviseState, placeholders: Profiles) {
    val profiles by state.profilesState
    fun parse(input: String): T? =
        stringToNumber(input.asciiDecimalDigits().replace('\u066B', '.').replace('\u2212', '-'))
    val preview = supportingText?.let { render ->
        @Composable { input: String ->
            val value = parse(input)
            if (value != null) render(value)
        }
    }
    BasicTextReviseEditor(
        value = value.invoke(profiles)?.toString(),
        onDone = { state.updateAndDone(onValueChange.invoke(profiles, it?.let(::parse))) },
        label = stringResource(title),
        placeholder = value(placeholders)?.let(display).orEmpty(),
        suggestRepo = suggestRepo,
        validator = { validator.invoke(parse(it)) },
        keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        number = true,
        supportingText = preview,
    )
}


@Composable
fun <T> ProfileReviseEditor.Enum<T>.EditorContent(
    state: ProfileReviseState,
) {
    val profiles by state.profilesState
    val options = options.invoke(koinInject())
    val value = value.invoke(profiles)
    ProfileOptionList(options = options, selected = value) {
        state.updateAndDone(profiles.onSelectedChange(it))
    }
}

@Composable
internal fun <T> ProfileOptionList(
    options: List<ProfileSuggest<T>>,
    selected: T?,
    showSearch: Boolean = true,
    onClick: (ProfileSuggest<T>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }

    if (showSearch && options.size > 10) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldTransparentBorderColor,
            placeholder = { Text(text = stringResource(id = R.string.search_hint)) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null)
            }
        )
        HorizontalDivider()
    }

    val filtered = remember(options, query) {
        options.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }
    LazyColumn(
        contentPadding = PaddingValues(vertical = 5.dp)
    ) {
        items(
            items = filtered,
            key = { it.value.toString() }
        ) {
            val isSelected = selected == it.value
            val containerColor =
                if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent

            ListItem(
                content = { Text(text = it.label) },
                modifier = Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onClick(it) }
                    .animateItem(),
                trailingContent = {
                    if (isSelected) Icon(
                        Icons.Default.Check,
                        contentDescription = null
                    )
                },
                colors = ListItemDefaults.colors(containerColor = containerColor),
            )
        }
    }
}
