package com.example.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight shared snackbar message bus so screen-scoped ViewModels can surface user feedback
 * without coupling directly to each other or to Activity references.
 */
class KromaMessageBus {
    private val _activeToast = MutableStateFlow<String?>(null)
    val activeToast: StateFlow<String?> = _activeToast.asStateFlow()

    fun emit(message: String) {
        _activeToast.value = message
    }

    fun clear() {
        _activeToast.value = null
    }
}
