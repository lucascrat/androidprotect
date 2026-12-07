package com.androidprotect

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Activity transparente usada exclusivamente para renovar o token de MediaProjection.
 *
 * Fluxo:
 *  1. O serviço chama notifyReactivateScreenCapture() → notificação abre esta Activity
 *  2. Esta Activity exibe imediatamente o dialog do sistema "Permitir captura de tela?"
 *  3. Ao tocar em Permitir, o token é salvo e o serviço inicia a transmissão
 *  4. A Activity fecha sozinha sem mostrar nenhuma UI própria
 */
class ScreenCaptureReauthActivity : Activity() {

    private val REQUEST_SCREEN = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Sem setContentView — a Activity é completamente transparente

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        // Abre direto o dialog do sistema
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST_SCREEN)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_SCREEN && resultCode == RESULT_OK && data != null) {
            // Salva o token no companion object do serviço
            AntiTheftService.mediaProjectionResultCode = resultCode
            AntiTheftService.mediaProjectionData = data
            getSharedPreferences("androidprotect_prefs", MODE_PRIVATE)
                .edit().putBoolean("screen_perm_granted", true).apply()

            // Envia comando para o serviço iniciar a transmissão com o novo token
            val svcIntent = Intent(this, AntiTheftService::class.java).apply {
                action = "REAUTH_SCREEN_DONE"
            }
            startService(svcIntent)
        }

        // Fecha imediatamente, com ou sem permissão
        Handler(Looper.getMainLooper()).post { finish() }
    }

    override fun onStop() {
        super.onStop()
        // Garante que fecha mesmo se o usuário pressionar voltar
        finish()
    }
}
