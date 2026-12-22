package pt.aguiarvieira.sigil.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** Edit the account's profile: names, about, pictures, website, NIP-05 and lightning address. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditProfileRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: EditProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = LocalSnackbar.current
    val resources = LocalResources.current
    val edited by remember(state.original) { derivedStateOf { viewModel.fields() != state.original } }
    val close by rememberUpdatedState(onBack)
    LaunchedEffect(viewModel) {
        viewModel.results.collect { result ->
            when (result) {
                EditProfileResult.Saved -> {
                    close()
                    snackbar.showSnackbar(resources.getString(R.string.edit_profile_saved))
                }

                is EditProfileResult.UploadFailed -> {
                    snackbar.showSnackbar(resources.getString(R.string.edit_profile_upload_failed, result.reason))
                }

                is EditProfileResult.NotSaved -> {
                    val text =
                        if (result.message ==
                            WriteMessage.ReadOnly
                        ) {
                            R.string.edit_profile_read_only
                        } else {
                            R.string.follow_failed
                        }
                    snackbar.showSnackbar(resources.getString(text))
                }
            }
        }
    }
    val pictures =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { viewModel.upload(ProfileImage.Picture, it) }
        }
    val banners =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { viewModel.upload(ProfileImage.Banner, it) }
        }
    val imagesOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    val pickPicture = { pictures.launch(imagesOnly) }
    val pickBanner = { banners.launch(imagesOnly) }
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        // Include the keyboard so the focused field scrolls above it and Save rides on top of it.
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.edit_profile_title)) },
                subtitle = { Text(stringResource(R.string.edit_profile_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            AnimatedVisibility(visible = edited && state.canSign && !state.loading) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::save,
                    icon = {
                        if (state.saving) {
                            SigilLoadingIndicator(
                                Modifier.size(24.dp)
                            )
                        } else {
                            Icon(Icons.Filled.Check, null)
                        }
                    },
                    text = { Text(stringResource(R.string.edit_profile_save)) },
                )
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                SigilLoadingIndicator(Modifier.size(64.dp))
            }
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Preview(
                key = state.key,
                name = viewModel.displayName.text.toString(),
                picture = viewModel.picture.text.toString(),
                banner = viewModel.banner.text.toString(),
            )
            if (!state.canSign) Notice(stringResource(R.string.edit_profile_read_only))
            if (state.fresh) Notice(stringResource(R.string.edit_profile_fresh))
            val enabled = state.canSign && !state.saving
            Field(viewModel.displayName, R.string.edit_profile_display_name, enabled, capitalize = true)
            Field(viewModel.name, R.string.edit_profile_name, enabled, hint = R.string.edit_profile_name_hint)
            Field(viewModel.about, R.string.edit_profile_about, enabled, multiline = true, capitalize = true)
            Field(
                viewModel.picture,
                R.string.edit_profile_picture,
                enabled,
                type = KeyboardType.Uri,
                trailing = { UploadButton(state.uploading == ProfileImage.Picture, enabled, pickPicture) },
            )
            Field(
                viewModel.banner,
                R.string.edit_profile_banner,
                enabled,
                type = KeyboardType.Uri,
                trailing = { UploadButton(state.uploading == ProfileImage.Banner, enabled, pickBanner) },
            )
            Field(viewModel.website, R.string.edit_profile_website, enabled, type = KeyboardType.Uri)
            Field(
                viewModel.nip05,
                R.string.edit_profile_nip05,
                enabled,
                type = KeyboardType.Email,
                hint = R.string.edit_profile_nip05_hint,
            )
            Field(
                viewModel.lud16,
                R.string.edit_profile_lud16,
                enabled,
                type = KeyboardType.Email,
                hint = R.string.edit_profile_lud16_hint,
            )
        }
    }
}

/** The banner and picture as typed, so a broken link shows before it's saved. */
@Composable
private fun Preview(
    key: PublicKey?,
    name: String,
    picture: String,
    banner: String,
) {
    Box(Modifier.fillMaxWidth().height(PREVIEW_HEIGHT)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BANNER_HEIGHT)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            if (banner.isNotBlank()) {
                AsyncImage(
                    model = banner.trim(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        if (key != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = 16.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(4.dp),
            ) {
                SigilAvatar(
                    key = key,
                    name = name.ifBlank { null },
                    picture = picture.trim().ifEmpty { null },
                    size = AVATAR_SIZE,
                )
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun Field(
    state: TextFieldState,
    label: Int,
    enabled: Boolean,
    type: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
    capitalize: Boolean = false,
    hint: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        state = state,
        label = { Text(stringResource(label)) },
        trailingIcon = trailing,
        supportingText = hint?.let { { Text(stringResource(it)) } },
        enabled = enabled,
        lineLimits =
            if (multiline) TextFieldLineLimits.MultiLine(minHeightInLines = 3) else TextFieldLineLimits.SingleLine,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = type,
                capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                autoCorrectEnabled = capitalize,
                imeAction = if (multiline) ImeAction.Default else ImeAction.Next,
            ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Picks an image and uploads it to Blossom; a spinner while it goes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UploadButton(
    uploading: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
) {
    if (uploading) {
        SigilLoadingIndicator(Modifier.size(32.dp))
    } else {
        IconButton(onClick = onPick, enabled = enabled) {
            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = stringResource(R.string.edit_profile_upload))
        }
    }
}

private val BANNER_HEIGHT = 140.dp
private val AVATAR_SIZE = 80.dp
private val PREVIEW_HEIGHT = BANNER_HEIGHT + AVATAR_SIZE / 2 + 8.dp
