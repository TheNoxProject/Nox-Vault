package com.noxproject.noxvault.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.Permissions
import kotlinx.coroutines.launch

private const val STEP_PIN = 0
private const val STEP_KEY = 1
private const val STEP_QUESTION = 2
private const val STEP_PERMS = 3

/** Single compact screen: PIN -> recovery key -> optional security question -> permissions. */
@Composable
fun OnboardingScreen(activity: FragmentActivity, prefs: SecurePrefs, onFinished: () -> Unit) {
    var step by remember { mutableIntStateOf(if (prefs.hasPin) maxOf(prefs.onboardingStep, STEP_KEY) else STEP_PIN) }
    var recoveryKey by rememberSaveable { mutableStateOf<String?>(null) }
    var keySaved by remember { mutableStateOf(false) }

    var introDone by rememberSaveable { mutableStateOf(prefs.hasPin) }
    if (!introDone) {
        IntroPager(onDone = { introDone = true })
        return
    }

    fun goTo(s: Int) {
        step = s
        prefs.onboardingStep = s
    }

    // Generated when the step is entered. If it was lost (e.g. the process was killed), a fresh key replaces it.
    LaunchedEffect(step) {
        if (step == STEP_KEY && recoveryKey == null) recoveryKey = prefs.generateRecoveryKey()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Set up Nox Vault", color = NoxColors.Text, fontSize = 26.sp)
                Text(
                    listOf("Create your PIN", "Save your recovery key", "Security question", "Permissions")[step.coerceIn(0, 3)],
                    color = NoxColors.Slate, fontSize = 14.sp
                )
            }
            Text("${step + 1}/4", color = androidx.compose.material3.MaterialTheme.colorScheme.primary, fontSize = 15.sp)
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = { (step + 1) / 4f },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)),
            color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
            trackColor = NoxColors.Line
        )

        when (step) {
            STEP_PIN -> NoxCard {
                Text("Create your PIN", color = NoxColors.Text, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text("4 to 6 digits. It opens Nox Vault and every locked app.", color = NoxColors.Slate, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                PinSetupForm(buttonText = "Continue") { pin ->
                    prefs.setPin(pin)
                    goTo(STEP_KEY)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Last-resort escape: booting Android into Safe Mode turns off third-party services and Device Admin.",
                    color = NoxColors.Slate, fontSize = 11.sp, lineHeight = 15.sp
                )
            }

            STEP_KEY -> NoxCard {
                Text("Your recovery key", color = NoxColors.Text, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Save this offline. Without internet, this is the only way to reset a forgotten PIN.",
                    color = NoxColors.Warn, fontSize = 13.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    recoveryKey ?: "…",
                    color = NoxColors.Text,
                    fontSize = 26.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Shown only once.",
                    color = NoxColors.Slate, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                GhostButton("Copy", Modifier.align(Alignment.CenterHorizontally)) {
                    recoveryKey?.let { copySensitive(activity, it) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = keySaved,
                        onCheckedChange = { keySaved = it },
                        colors = CheckboxDefaults.colors(checkedColor = androidx.compose.material3.MaterialTheme.colorScheme.primary)
                    )
                    Text("I have saved this key somewhere safe", color = NoxColors.Text, fontSize = 14.sp)
                }
                PrimaryButton("Continue", enabled = keySaved && recoveryKey != null) {
                    recoveryKey = null
                    goTo(STEP_QUESTION)
                }
            }

            STEP_QUESTION -> NoxCard {
                var q by remember { mutableStateOf("") }
                var a by remember { mutableStateOf("") }
                Text("Security question (optional)", color = NoxColors.Text, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text("A second way to reset your PIN. Pick something only you know.", color = NoxColors.Slate, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                NoxTextField("Question", q, { q = it })
                Spacer(Modifier.height(8.dp))
                NoxTextField("Answer", a, { a = it })
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Save and continue", enabled = q.isNotBlank() && a.isNotBlank()) {
                    prefs.setSecurityQuestion(q, a)
                    goTo(STEP_PERMS)
                }
                GhostButton("Skip", Modifier.align(Alignment.CenterHorizontally)) { goTo(STEP_PERMS) }
            }

            else -> NoxCard {
                Text("Permissions", color = NoxColors.Text, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                PermissionsChecklist()
                Spacer(Modifier.height(12.dp))
                @Suppress("UNUSED_VARIABLE") val reread = rememberResumeTick()
                val ready = Permissions.hasUsageAccess(activity) && Permissions.hasOverlay(activity)
                PrimaryButton(if (ready) "Finish setup" else "Finish anyway") {
                    prefs.protectionEnabled = true
                    prefs.onboardingDone = true
                    AppLockService.start(activity)
                    onFinished()
                }
                if (!ready) {
                    Text(
                        "Apps won't be locked until usage access and display-over-apps are on. The Home screen will remind you.",
                        color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

/** Copies text and asks Android to hide the preview where supported. */
fun copySensitive(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("key", text)
    if (Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
}


private class IntroPage(val title: String, val body: String, val emblem: @Composable () -> Unit)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun IntroPager(onDone: () -> Unit) {
    val pages = listOf(
        IntroPage("Lock any app", "Pick the apps you want to protect. They open only with your PIN or fingerprint.") { LockEmblem() },
        IntroPage("A private vault for photos and videos", "Encrypted on this phone, editable inside, with a recycle bin. Opens only with your PIN or fingerprint.") { VaultEmblem() },
        IntroPage("100% offline", "No internet permission, no accounts, no tracking. Nothing ever leaves your phone.") { ShieldEmblem() }
    )
    val pager = androidx.compose.foundation.pager.rememberPagerState { pages.size }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!last) GhostButton("Skip") { onDone() } else Spacer(Modifier.height(48.dp))
        }
        androidx.compose.foundation.pager.HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { i ->
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                pages[i].emblem()
                Spacer(Modifier.height(36.dp))
                Text(pages[i].title, color = NoxColors.Text, fontSize = 26.sp, textAlign = TextAlign.Center, lineHeight = 32.sp)
                Spacer(Modifier.height(12.dp))
                Text(
                    pages[i].body, color = NoxColors.Slate, fontSize = 15.sp, textAlign = TextAlign.Center,
                    lineHeight = 22.sp, modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
        StepDots(pages.size, pager.currentPage)
        Spacer(Modifier.height(24.dp))
        PrimaryButton(if (last) "Get started" else "Next") {
            if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }
    }
}
