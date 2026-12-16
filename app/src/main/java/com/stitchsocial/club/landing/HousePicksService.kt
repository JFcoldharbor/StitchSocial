package com.stitchsocial.club.landing

import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.tasks.await

/**
 * Reads House Picks from the housePicks_view callable (no arguments).
 * Keeps the last good board so the hub card and the screen open on it.
 *
 * Layer 4: Core Services
 */
object HousePicksService {
    private val functions by lazy { FirebaseFunctions.getInstance("us-central1") }

    @Volatile
    var last: HousePicksBoard? = null
        private set

    /** Set once the server has refused this viewer as a teen; the hub hides the card. */
    @Volatile
    var notForTeens: Boolean = false
        private set

    suspend fun load(): HousePicksResult = try {
        val data = functions.getHttpsCallable("housePicks_view").call(emptyMap<String, Any>()).await()
            .data as? Map<*, *> ?: emptyMap<String, Any?>()
        val board = HousePicksParser.board(data)
        last = board
        notForTeens = false
        HousePicksResult.Loaded(board)
    } catch (e: Exception) {
        val fe = e as? FirebaseFunctionsException
        android.util.Log.w("STITCH_HOUSE", "housePicks_view failed: ${fe?.code ?: e.javaClass.simpleName}: ${e.message}")
        if (fe?.code == FirebaseFunctionsException.Code.PERMISSION_DENIED && fe.message?.contains("not_for_teens") == true) {
            notForTeens = true
            HousePicksResult.NotForTeens
        } else {
            HousePicksResult.Failed(
                when (fe?.code) {
                    FirebaseFunctionsException.Code.UNAUTHENTICATED -> "Sign in to see House Picks."
                    else -> "Couldn't load House Picks. Pull to try again."
                }
            )
        }
    }
}
