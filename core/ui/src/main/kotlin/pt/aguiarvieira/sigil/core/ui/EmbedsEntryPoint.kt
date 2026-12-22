package pt.aguiarvieira.sigil.core.ui

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import pt.aguiarvieira.sigil.core.data.embed.Embeds

/** How note content reaches [Embeds] without a view model per quote. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface EmbedsEntryPoint {
    fun embeds(): Embeds
}

internal fun Context.embeds(): Embeds =
    EntryPointAccessors.fromApplication(applicationContext, EmbedsEntryPoint::class.java).embeds()
