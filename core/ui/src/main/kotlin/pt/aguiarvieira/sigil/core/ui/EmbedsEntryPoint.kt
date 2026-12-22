package pt.aguiarvieira.sigil.core.ui

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import pt.aguiarvieira.sigil.core.data.embed.Embeds
import pt.aguiarvieira.sigil.core.data.poll.Polls
import pt.aguiarvieira.sigil.core.data.reaction.Reactions

/** How note content reaches [Embeds] (and a note its [Reactions]) without a view model per note. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface EmbedsEntryPoint {
    fun embeds(): Embeds

    fun reactions(): Reactions

    fun polls(): Polls
}

internal fun Context.embeds(): Embeds =
    EntryPointAccessors.fromApplication(applicationContext, EmbedsEntryPoint::class.java).embeds()

internal fun Context.reactions(): Reactions =
    EntryPointAccessors.fromApplication(applicationContext, EmbedsEntryPoint::class.java).reactions()

internal fun Context.polls(): Polls =
    EntryPointAccessors.fromApplication(applicationContext, EmbedsEntryPoint::class.java).polls()
