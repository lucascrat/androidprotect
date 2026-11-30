package com.androidprotect.gravador.ui.auth

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidprotect.gravador.data.ApiResult
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    object Success : AuthState()
    data class Error(val message: String) : AuthState()
}

class AuthViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = PrefsManager(app)

    private val _state = MutableStateFlow<AuthState>(AuthState.Idle)
    val state: StateFlow<AuthState> = _state

    fun login(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _state.value = AuthState.Error("Preencha e-mail e senha")
            return
        }
        _state.value = AuthState.Loading
        viewModelScope.launch {
            when (val r = ApiService.login(email, password)) {
                is ApiResult.Success -> {
                    prefs.sessionToken = r.data.token
                    prefs.linkToken    = r.data.linkToken
                    prefs.userEmail    = r.data.email
                    prefs.userName     = r.data.name
                    _state.value = AuthState.Success
                }
                is ApiResult.Error -> _state.value = AuthState.Error(r.message)
            }
        }
    }

    fun register(name: String, email: String, password: String) {
        if (name.isBlank() || email.isBlank() || password.isBlank()) {
            _state.value = AuthState.Error("Preencha todos os campos")
            return
        }
        if (password.length < 6) {
            _state.value = AuthState.Error("Senha deve ter pelo menos 6 caracteres")
            return
        }
        _state.value = AuthState.Loading
        viewModelScope.launch {
            when (val r = ApiService.register(name, email, password)) {
                is ApiResult.Success -> {
                    prefs.sessionToken = r.data.token
                    prefs.linkToken    = r.data.linkToken
                    prefs.userEmail    = r.data.email
                    prefs.userName     = r.data.name
                    _state.value = AuthState.Success
                }
                is ApiResult.Error -> _state.value = AuthState.Error(r.message)
            }
        }
    }

    fun reset() { _state.value = AuthState.Idle }
}
