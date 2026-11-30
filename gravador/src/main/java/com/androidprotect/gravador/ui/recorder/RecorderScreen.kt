package com.androidprotect.gravador.ui.recorder

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.androidprotect.gravador.R
import com.androidprotect.gravador.ui.theme.Gray
import com.androidprotect.gravador.ui.theme.Red
import java.util.Locale

@Composable
fun RecorderScreen(vm: RecorderViewModel = viewModel()) {
    val isRecording by vm.isRecording.collectAsState()
    val elapsedMs by vm.elapsedMs.collectAsState()
    val waveform by vm.waveform.collectAsState()
    val uploadState by vm.uploadState.collectAsState()

    DisposableEffect(Unit) {
        vm.bindService()
        onDispose { vm.unbindService() }
    }

    // Pulse animation for the record button when recording
    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(
        initialValue = 1f, targetValue = if (isRecording) 1.15f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAFAFA)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(0.6f))

        // Timer
        val h = (elapsedMs / 3_600_000).toInt()
        val m = ((elapsedMs % 3_600_000) / 60_000).toInt()
        val s = ((elapsedMs % 60_000) / 1_000).toInt()

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = String.format(Locale.ROOT, "%d", h),
                fontSize = 68.sp,
                fontWeight = FontWeight.Bold,
                color = Red,
                lineHeight = 68.sp
            )
            Text("H", fontSize = 24.sp, fontWeight = FontWeight.Medium, color = Red,
                modifier = Modifier.padding(bottom = 12.dp, start = 2.dp, end = 8.dp))
            Text(
                text = String.format(Locale.ROOT, "%02d", m),
                fontSize = 68.sp,
                fontWeight = FontWeight.Bold,
                color = Red,
                lineHeight = 68.sp
            )
            Text("M", fontSize = 24.sp, fontWeight = FontWeight.Medium, color = Red,
                modifier = Modifier.padding(bottom = 12.dp, start = 2.dp, end = 8.dp))
            Text(
                text = String.format(Locale.ROOT, "%02d", s),
                fontSize = 68.sp,
                fontWeight = FontWeight.Bold,
                color = Red,
                lineHeight = 68.sp
            )
            Text("S", fontSize = 24.sp, fontWeight = FontWeight.Medium, color = Red,
                modifier = Modifier.padding(bottom = 12.dp, start = 2.dp))
        }

        Spacer(Modifier.height(8.dp))

        // Status text
        val statusText = when (uploadState) {
            is UploadState.Uploading -> stringResource(R.string.uploading)
            is UploadState.Done -> if ((uploadState as UploadState.Done).ok)
                stringResource(R.string.upload_ok)
            else stringResource(R.string.upload_fail)
            else -> if (isRecording) stringResource(R.string.recording)
            else stringResource(R.string.press_to_record)
        }
        val statusColor = when (uploadState) {
            is UploadState.Done -> if ((uploadState as UploadState.Done).ok) Color(0xFF2E7D32) else Red
            else -> if (isRecording) Red else Gray
        }
        Text(statusText, color = statusColor, fontSize = 15.sp)

        Spacer(Modifier.height(24.dp))

        // Record button with glow
        Box(contentAlignment = Alignment.Center) {
            if (isRecording) {
                // Glow behind button
                Box(
                    Modifier
                        .size(120.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(Red.copy(alpha = 0.18f))
                )
            }
            Button(
                onClick = vm::toggleRecording,
                modifier = Modifier.size(78.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Red),
                contentPadding = PaddingValues(0.dp)
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // Format info
        Text(
            text = stringResource(R.string.format_info),
            color = Gray,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(16.dp))

        // Waveform
        WaveformCanvas(
            samples = waveform,
            isRecording = isRecording,
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.weight(1f))

        // Empty state hint when not recording
        if (!isRecording && uploadState is UploadState.Idle) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 32.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.start_recording),
                        color = Gray, fontSize = 13.sp,
                        fontStyle = FontStyle.Italic
                    )
                    Text(
                        stringResource(R.string.change_settings),
                        color = Gray, fontSize = 13.sp,
                        fontStyle = FontStyle.Italic
                    )
                }
            }
        } else {
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun WaveformCanvas(
    samples: List<Int>,
    isRecording: Boolean,
    modifier: Modifier = Modifier
) {
    val activeColor = Red
    val inactiveColor = Color(0xFFDDDDDD)
    Canvas(modifier = modifier) {
        val barCount = samples.size
        val barWidth = size.width / barCount * 0.6f
        val gap = size.width / barCount * 0.4f
        val maxAmp = 32768f
        val minH = 4f

        samples.forEachIndexed { i, amp ->
            val normalised = if (isRecording) (amp / maxAmp).coerceIn(0f, 1f) else 0f
            val barH = (normalised * size.height).coerceAtLeast(minH)
            val x = i * (barWidth + gap)
            val y = (size.height - barH) / 2f
            drawRect(
                color = if (isRecording) activeColor else inactiveColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH)
            )
        }
    }
}
