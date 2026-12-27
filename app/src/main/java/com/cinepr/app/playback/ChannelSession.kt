package com.cinepr.app.playback

import com.cinepr.player.PlayItem
import com.cinepr.player.PlaySession
import com.cinepr.sources.sports.Channel

/** Un canal en directo y, por si se cae, otros que dan lo mismo. */
class ChannelSession(channel: Channel, others: List<Channel>) : PlaySession {
    private val rest = ArrayDeque(others.filter { it.url != channel.url }.distinctBy { it.url })

    override var current: PlayItem = item(channel)
        private set
    override val nextLabel: String? = null

    override suspend fun alternative(): PlayItem? = rest.removeFirstOrNull()?.let(::item)?.also { current = it }
    override suspend fun prepareNext(): PlayItem? = null
    override fun started(item: PlayItem) = Unit

    private fun item(c: Channel) = PlayItem(c.url, c.name, headers = c.headers, autoSubtitles = false, live = true)
}
