package com.androidprotect.gravador.ui.auth

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.androidprotect.gravador.data.ApiResult
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.ui.theme.Gray
import com.androidprotect.gravador.ui.theme.Red
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class NicknameState {
    object Idle : NicknameState()
    object Loading : NicknameState()
    object Success : NicknameState()
    data class Error(val message: String) : NicknameState()
}

class NicknameViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = PrefsManager(app)
    private val _state = MutableStateFlow<NicknameState>(NicknameState.Idle)
    val state: StateFlow<NicknameState> = _state

    fun save(nickname: String) {
        val token = prefs.sessionToken ?: run {
            _state.value = NicknameState.Error("Sessão expirada")
            return
        }
        if (nickname.isBlank()) {
            _state.value = NicknameState.Error("Informe um apelido")
            return
        }
        _state.value = NicknameState.Loading
        viewModelScope.launch {
            val existing = prefs.deviceToken
            when (val r = ApiService.registerDevice(token, nickname.trim(), existing)) {
                is ApiResult.Success -> {
                    prefs.deviceToken    = r.data.first
                    prefs.deviceNickname = r.data.second
                    _state.value = NicknameState.Success
                }
                is ApiResult.Error -> _state.value = NicknameState.Error(r.message)
            }
        }
    }

    fun skip() {
        // Register with device model name as nickname if no deviceToken yet
        if (prefs.deviceToken.isNullOrBlank()) {
            val token = prefs.sessionToken ?: return
            val autoName = android.os.Build.MODEL.take(50)
            viewModelScope.launch {
                when (val r = ApiService.registerDevice(token, autoName, null)) {
                    is ApiResult.Success -> {
                        prefs.deviceToken    = r.data.first
                        prefs.deviceNickname = r.data.second
                    }
                    else -> {}
                }
            }
        }
    }

    fun reset() { _state.value = NicknameState.Idle }
}

@Composable
fun NicknameScreen(
    onDone: () -> Unit,
    vm: NicknameViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val focus = LocalFocusManager.current
    var nickname by remember { mutableStateOf("") }

    LaunchedEffect(state) {
        if (state is NicknameState.Success) onDone()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAFAFA))
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(80.dp))

        Box(
            modifier = Modifier
                .size(80.dp)
                .background(Color(0xFFFFEBEE), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PhoneAndroid,
                contentDescription = null,
                tint = Red,
                modifier = Modifier.size(44.dp)
            )
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Dê um apelido a este aparelho",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = "O apelido aparecerá no painel para identificar de qual aparelho vem cada gravação.",
            fontSize = 14.sp,
            color = Color(0xFF666666),
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(36.dp))

        OutlinedTextField(
            value = nickname,
            onValueChange = { nickname = it; vm.reset() },
            label = { Text("Apelido do aparelho") },
            placeholder = { Text("Ex: Meu Celular, Trabalho, Casa…", color = Gray) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                vm.save(nickname)
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Red,
                focusedLabelColor = Red,
                cursorColor = Red
            )
        )

        if (state is NicknameState.Error) {
            Text(
                text = (state as NicknameState.Error).message,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { focus.clearFocus(); vm.save(nickname) },
            enabled = state !is NicknameState.Loading,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Red),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (state is NicknameState.Loading) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Text("Salvar apelido", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        TextButton(onClick = { vm.skip(); onDone() }) {
            Text("Pular — usar nome do modelo", color = Gray, fontSize = 14.sp)
        }
    }
}
