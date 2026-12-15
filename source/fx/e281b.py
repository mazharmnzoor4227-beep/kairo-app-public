import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Onboarding28.kt').read()
def rep(a,b):
    global s
    assert a in s, a[:80]
    s=s.replace(a,b,1)
rep('            setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)\n','')
# button label colour: Material3 Text uses typography colour (pal.text) -> white on white in dark mode
rep('''else -> "Continue" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)''','''else -> "Continue" }, color = pal.bg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)''')
# notifications
rep('''    var notifOk by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || granted("android.permission.POST_NOTIFICATIONS")) }
    val micL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micOk = it }
    val notL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }''','''    fun notifEnabled() = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || granted("android.permission.POST_NOTIFICATIONS"))
    var notifOk by remember { mutableStateOf(notifEnabled()) }
    var notifAsked by remember { mutableStateOf(false) }
    fun openNotifSettings() { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    val micL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micOk = it }
    val notL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notifOk = ok && notifEnabled()
        val act = ctx as? android.app.Activity
        if (!ok && act != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(act, "android.permission.POST_NOTIFICATIONS")) openNotifSettings()
    }
    fun askNotif() {
        when {
            Build.VERSION.SDK_INT >= 33 && !granted("android.permission.POST_NOTIFICATIONS") -> {
                val act = ctx as? android.app.Activity
                if (notifAsked && act != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(act, "android.permission.POST_NOTIFICATIONS")) openNotifSettings()
                else { notifAsked = true; notL.launch("android.permission.POST_NOTIFICATIONS") }
            }
            else -> openNotifSettings()   // Android 12 and lower, or notifications switched off in system settings
        }
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { notifOk = notifEnabled(); micOk = granted(Manifest.permission.RECORD_AUDIO) } }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }''')
rep('''                            if (Build.VERSION.SDK_INT >= 33) PermRow("Notifications", "Tell you when long tasks finish", notifOk) { notL.launch("android.permission.POST_NOTIFICATIONS") }''','''                            PermRow("Notifications", "Tell you when long tasks finish", notifOk) { askNotif() }''')
open('Onboarding28.kt','w').write(s)
m=open('/workspace/lumi/app/src/main/AndroidManifest.xml').read()
if 'POST_NOTIFICATIONS' not in m:
    m=m.replace('<uses-permission android:name="android.permission.RECORD_AUDIO"/>','<uses-permission android:name="android.permission.RECORD_AUDIO"/>\n  <uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>',1)
open('/workspace/lumi/app/src/main/AndroidManifest.xml','w').write(m)
g=open('/workspace/lumi/app/build.gradle.kts').read().replace('versionCode = 19','versionCode = 20').replace('versionName = "2.8"','versionName = "2.8.1"')
open('/workspace/lumi/app/build.gradle.kts','w').write(g)
print('ok')
