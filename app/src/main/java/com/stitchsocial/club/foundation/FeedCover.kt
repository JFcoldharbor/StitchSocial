package com.stitchsocial.club.foundation

import androidx.compose.runtime.mutableStateOf

/**
 * "Something full-screen is over the feeds" — a community (main route) for now.
 *
 * The feeds play by "is my page current?", and a community on top doesn't
 * change that, so their video kept playing under it. A one-shot pause
 * broadcast doesn't hold either: the Home tab is rebuilt when the recorder
 * closes, and its player starts again, under the community, with sound.
 * MainActivity sets this; HomeFeedView and DiscoveryView read it.
 */
object FeedCover {
    val covered = mutableStateOf(false)
}
