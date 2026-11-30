package com.androidprotect.gravador.ui.settings

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.androidprotect.gravador.R
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.ui.theme.Gray
import com.androidprotect.gravador.ui.theme.Red

@Composable
fun SettingsScreen(
    onLoginRequired: () -> Unit,
    onLogout: () -> Unit
) {
    val ctx = LocalContext.current
    val prefs = remember { PrefsManager(ctx) }
    var isLoggedIn by remember { mutableStateOf(prefs.isLoggedIn) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAFAFA))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))

            // Avatar / account section
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .background(if (isLoggedIn) Red else Color(0xFFEEEEEE), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.AccountCircle,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = if (isLoggedIn) Color.White else Gray
                )
            }

            Spacer(Modifier.height(12.dp))

            if (isLoggedIn) {
                Text(
                    text = prefs.userName ?: "Utilizador",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(text = prefs.userEmail ?: "", color = Gray, fontSize = 14.sp)
            } else {
                Text("Sem conta", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("Gravações salvas apenas localmente", color = Gray, fontSize = 14.sp)
            }

            Spacer(Modifier.height(32.dp))

            // Panel link status card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isLoggedIn) Color(0xFFFFEBEE) else Color(0xFFF5F5F5)
                )
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isLoggedIn) Icons.Default.Link else Icons.Default.LinkOff,
                        contentDescription = null,
                        tint = if (isLoggedIn) Red else Gray
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (isLoggedIn) stringResource(R.string.linked_panel)
                            else stringResource(R.string.not_linked),
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isLoggedIn)
                                "Gravações enviadas ao painel automaticamente"
                            else "Entre com sua conta para sincronizar",
                            fontSize = 12.sp, color = Gray
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Format info card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Formato de gravação", fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.format_info), fontSize = 13.sp, color = Gray)
                }
            }

            Spacer(Modifier.weight(1f))

            // Login or logout button
            if (isLoggedIn) {
                OutlinedButton(
                    onClick = {
                        prefs.logout()
                        isLoggedIn = false
                        onLogout()
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Red),
                    border = ButtonDefaults.outlinedButtonBorder.copy(
                        brush = androidx.compose.ui.graphics.SolidColor(Red)
                    )
                ) {
                    Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.logout), fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = onLoginRequired,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)
                ) {
                    Text(stringResource(R.string.login), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(24.dp))

            Text("Gravador v1.0 · AndroidProtect", color = Gray, fontSize = 12.sp)
        }
    }
}
