# AndroidProtect — Memória do Projeto

## Visão Geral
App Android de monitoramento remoto (câmera, tela, áudio, localização) com painel web em tempo real via WebSocket.

- **Pacote:** `com.androidprotect`
- **Repo:** `lucascrat/androidprotect`
- **Branch de desenvolvimento:** `claude/app-nao-abre-instalacao-siqgcg`
- **Painel web:** `https://androidprotect.appbr.pro`
- **Deploy:** Coolify em `https://appbr.pro` (credenciais em variáveis de ambiente, não commitar)
- **Versão atual:** 2.0.1 (versionCode 21)

---

## Arquitetura

### Serviço Principal: `AntiTheftService`
- Estende `LifecycleService` (necessário para CameraX)
- Deve **sempre** permanecer como foreground service para ter acesso à câmera (Android 9+)
- WebSocket conecta ao servidor; recebe comandos START/STOP para câmera, áudio, tela
- AlarmManager (`setExactAndAllowWhileIdle`) reinicia o serviço a cada 5 min (KeepAlive)
- WakeLock mantém CPU ativa

### Captura de Tela — Dois Caminhos
1. **AccessibilityService** (`ProtectAccessibilityService`): usa `takeScreenshot()` (API 30+). Permanente — autorizado uma vez nas configurações de Acessibilidade. **Preferido.**
2. **MediaProjection**: requer token de sessão. Token perdido ao matar o processo; `ScreenCaptureReauthActivity` (Activity transparente) solicita novo token ao usuário.

### `startScreenStreaming()` — Lógica de Retry
- Verifica se `ProtectAccessibilityService.instance` não é null
- Se for null mas o serviço estiver habilitado, aguarda até 10s (5 tentativas × 2s) para reconexão após reinício do processo
- Fallback para MediaProjection se acessibilidade não disponível

### `restoreActiveStreams()`
- Chamado no reconect do WebSocket
- Lê `SharedPreferences` (`stream_state`): `camera_active`, `audio_active`, `screen_active`
- Restaura streams que estavam ativos antes da desconexão

---

## Regras Críticas — Nunca Violar

### ❌ NUNCA chamar `stopForeground()` no serviço principal
**Motivo:** `stopForeground()` converte foreground service → background service. Android 9+ bloqueia acesso à câmera e ao MediaProjection de background services. Isso causa o bug onde câmera e tela mostram "AO VIVO" mas não transmitem frames.

**Bug histórico:** Em v1.9.6–v1.9.8, chamávamos `stopForeground(true)` 400ms após `startForeground()` para remover a notificação visualmente. Isso quebrou câmera e tela no Android 9+. Corrigido em v1.9.9 removendo esse bloco.

### ✅ Notificação Invisível — Abordagem Correta
- Canal `CHANNEL_ID = "protect_svc_v2"` com `IMPORTANCE_NONE`
- O serviço **permanece** como foreground (câmera funciona)
- **Android 13+:** permissão `POST_NOTIFICATIONS` tem `maxSdkVersion="32"` → app não tem permissão de notificação → `startForeground()` funciona mas não exibe nenhuma notificação ao usuário. Isso também resolve o problema de "desativar notificações mata o serviço".
- **Android 8–12:** notificação com `IMPORTANCE_NONE` é praticamente invisível na maioria dos dispositivos

### ⚠️ Trocar CHANNEL_ID ao mudar importância do canal
Android não permite reduzir a importância de um canal já criado. Para forçar a criação de um canal novo com `IMPORTANCE_NONE`, trocar o valor de `CHANNEL_ID`. Histórico: `antitheft_security_channel` → `protect_svc_v2`.

---

## Permissões no Manifesto

| Permissão | Observação |
|-----------|------------|
| `POST_NOTIFICATIONS` | `maxSdkVersion="32"` — Android 13+ não recebe, serviço roda silenciosamente |
| `FOREGROUND_SERVICE_CAMERA` | Necessária para câmera em foreground (API 29+) |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Necessária para MediaProjection em foreground |
| `FOREGROUND_SERVICE_MICROPHONE` | Necessária para microfone em foreground |

---

## Build e Assinatura

**Keystore:** `app/protect.keystore` (não versionado)
**`local.properties`** (não versionado — adicionar após clonar):
```
signing.storeFile=protect.keystore
signing.storePassword=<senha>
signing.keyAlias=protect
signing.keyPassword=<senha>
```

**Gerar keystore (se não existir):**
```bash
keytool -genkeypair -keystore app/protect.keystore -alias protect \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass <senha> -keypass <senha> \
  -dname "CN=AndroidProtect,O=Protect,C=BR"
```

**Build APK:**
```bash
./gradlew assembleRelease
# APK em: app/build/outputs/apk/protect/release/app-protect-release.apk
```

---

## Histórico de Versões e Correções

| Versão | Código | Correção |
|--------|--------|----------|
| 1.9.9 | 19 | Removido `stopForeground(true)` — restaura câmera e tela no Android 9+ |
| 2.0.0 | 20 | `POST_NOTIFICATIONS` com `maxSdkVersion="32"` — notificação invisível no Android 13+; CHANNEL_ID novo |
| 2.0.1 | 21 | Galeria carrega fotos + vídeos juntos; comando `LOAD_GALLERY` substitui `LOAD_GALLERY_PHOTOS`; `uploadFile()` aceita `extraFields` |

---

## Problemas Conhecidos e Soluções

### "Câmera / tela mostrando AO VIVO mas desligada"
**Causa:** Serviço perdeu status foreground (alguém chamou `stopForeground()`).
**Solução:** Garantir que `startForegroundNotification()` nunca chame `stopForeground()`.

### "App vai offline em segundo plano"
**Causa:** Android matou o serviço. O AlarmManager deve reiniciá-lo.
**Verificar:** Se `KeepAliveReceiver` está registrado e `setExactAndAllowWhileIdle` está sendo chamado.

### "Captura de tela precisa ser reautorizada a cada reinício"
**Causa:** Token MediaProjection é baseado em sessão — não pode ser persistido.
**Solução atual:** `AccessibilityService.takeScreenshot()` (API 30+) é permanente — não precisa de token. Habilitar nas configurações de Acessibilidade uma vez, nunca mais solicitar.

### "Serviço para quando desativo notificações (Android 13+)"
**Solução implementada em v2.0.0:** `POST_NOTIFICATIONS` com `maxSdkVersion="32"` — no Android 13+ o app não tem permissão de notificação, `startForeground()` continua funcionando silenciosamente.

---

## Comandos WebSocket do Android

| Comando | Parâmetros | Descrição |
|---------|-----------|-----------|
| `LOAD_GALLERY` | `limit` (padrão 5) | Carrega as N fotos **e** N vídeos mais recentes da galeria |
| `LOAD_GALLERY_PHOTOS` | `limit` (padrão 5) | Carrega apenas as N fotos mais recentes |
| `LOAD_GALLERY_VIDEOS` | `limit` (padrão 5) | Carrega apenas os N vídeos mais recentes |

**Nota:** Vídeos da galeria são enviados via `/upload/camera-recording/{id}` com campo `face=gallery`, para serem listados na seção de gravações de câmera do painel.
