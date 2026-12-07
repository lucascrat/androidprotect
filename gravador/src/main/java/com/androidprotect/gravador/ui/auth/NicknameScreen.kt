package com.androidprotect.gravador.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.*
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androidprotect.gravador.data.ApiResult
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.service.LiveCommandService
import com.androidprotect.gravador.ui.theme.Gray
import com.androidprotect.gravador.ui.theme.Red
import kotlinx.coroutines.launch

@Composable
fun NicknameScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { PrefsManager(ctx) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    var nickname by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun register(nick: String) {
        val token = prefs.sessionToken ?: run { error = "Sessão expirada. Faça login novamente."; return }
        if (nick.isBlank()) { error = "Informe um apelido"; return }
        loading = true; error = ""
        scope.launch {
            val r = ApiService.registerDevice(token, nick.trim(), prefs.deviceToken)
            if (r is ApiResult.Success) {
                prefs.deviceToken = r.data.first
                prefs.deviceNickname = r.data.second
                // Start live monitoring — it won't be running yet since device was just registered
                val svc = Intent(ctx, LiveCommandService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc)
                else ctx.startService(svc)
                onDone()
            } else {
                error = (r as? ApiResult.Error)?.message ?: "Erro ao registrar aparelho"
            }
            loading = false
        }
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
            onValueChange = { nickname = it; error = "" },
            label = { Text("Apelido do aparelho") },
            placeholder = { Text("Ex: Meu Celular, Trabalho, Casa…", color = Gray) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                register(nickname)
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Red,
                focusedLabelColor = Red,
                cursorColor = Red
            ),
            isError = error.isNotBlank()
        )

        if (error.isNotBlank()) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { focus.clearFocus(); register(nickname) },
            enabled = !loading,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Red),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Text("Salvar apelido", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        TextButton(onClick = { register(android.os.Build.MODEL.take(50)) }, enabled = !loading) {
            Text("Pular — usar nome do modelo", color = Gray, fontSize = 14.sp)
        }
    }
}
