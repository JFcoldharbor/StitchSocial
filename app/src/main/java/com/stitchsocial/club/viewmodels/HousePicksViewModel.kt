package com.stitchsocial.club.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stitchsocial.club.landing.HousePicksBoard
import com.stitchsocial.club.landing.HousePicksResult
import com.stitchsocial.club.landing.HousePicksService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * House Picks screen state. The screen drives refreshes (pull, and every
 * 60 s while it is on screen); a failed refresh keeps the last good board.
 *
 * Layer 5: ViewModels
 */
data class HousePicksUiState(
    val board: HousePicksBoard? = HousePicksService.last,
    val isLoading: Boolean = board == null,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val notForTeens: Boolean = HousePicksService.notForTeens,
)

class HousePicksViewModel : ViewModel() {
    private val _state = MutableStateFlow(HousePicksUiState())
    val state: StateFlow<HousePicksUiState> = _state.asStateFlow()

    private var job: Job? = null

    /** [userPulled] shows the pull-to-refresh spinner; the timer refreshes quietly. */
    fun refresh(userPulled: Boolean = false) {
        if (job?.isActive == true) return
        if (userPulled) _state.update { it.copy(isRefreshing = true) }
        job = viewModelScope.launch {
            when (val r = HousePicksService.load()) {
                is HousePicksResult.Loaded -> _state.update {
                    it.copy(board = r.board, isLoading = false, isRefreshing = false, error = null, notForTeens = false)
                }
                HousePicksResult.NotForTeens -> _state.update {
                    it.copy(board = null, isLoading = false, isRefreshing = false, error = null, notForTeens = true)
                }
                is HousePicksResult.Failed -> _state.update {
                    it.copy(isLoading = false, isRefreshing = false, error = r.reason)
                }
            }
        }
    }
}
