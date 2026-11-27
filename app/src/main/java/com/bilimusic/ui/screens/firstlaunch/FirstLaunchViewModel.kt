package com.bilimusic.ui.screens.firstlaunch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.model.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FirstLaunchViewModel : ViewModel() {

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    private val _cooldownRemaining = MutableStateFlow(5)
    val cooldownRemaining: StateFlow<Int> = _cooldownRemaining.asStateFlow()

    private val _disclaimerAccepted = MutableStateFlow(false)
    val disclaimerAccepted: StateFlow<Boolean> = _disclaimerAccepted.asStateFlow()

    private val _bilibiliBound = MutableStateFlow(false)
    val bilibiliBound: StateFlow<Boolean> = _bilibiliBound.asStateFlow()

    private val _neteaseBound = MutableStateFlow(false)
    val neteaseBound: StateFlow<Boolean> = _neteaseBound.asStateFlow()

    private val _selectedThemeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val selectedThemeMode: StateFlow<ThemeMode> = _selectedThemeMode.asStateFlow()

    init {
        startCooldown()
    }

    private fun startCooldown() {
        viewModelScope.launch {
            for (i in 5 downTo 0) {
                _cooldownRemaining.value = i
                if (i > 0) delay(1000L)
            }
        }
    }

    fun setDisclaimerAccepted(accepted: Boolean) {
        _disclaimerAccepted.value = accepted
    }

    fun goToNextPage() {
        if (_currentPage.value < 2) {
            _currentPage.value += 1
        }
    }

    fun goToPreviousPage() {
        if (_currentPage.value > 0) {
            _currentPage.value -= 1
        }
    }

    fun toggleBilibiliBound() {
        _bilibiliBound.value = !_bilibiliBound.value
    }

    fun toggleNeteaseBound() {
        _neteaseBound.value = !_neteaseBound.value
    }

    fun setThemeMode(mode: ThemeMode) {
        _selectedThemeMode.value = mode
    }

    fun isNextEnabled(): Boolean {
        return when (_currentPage.value) {
            0 -> _disclaimerAccepted.value && _cooldownRemaining.value == 0
            else -> true
        }
    }
}
