package com.noxproject.noxvault.ui.vault

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.core.content.FileProvider
import com.noxproject.noxvault.MainActivity
import com.noxproject.noxvault.Session
import com.noxproject.noxvault.data.IntruderKind
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.data.vault.KeystoreLostException
import com.noxproject.noxvault.data.vault.OriginalsCleaner
import com.noxproject.noxvault.data.vault.VaultItem
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.data.vault.WrongBackupPasswordException
import com.noxproject.noxvault.ui.ActionRow
import com.noxproject.noxvault.ui.GhostButton
import com.noxproject.noxvault.ui.NoxCard
import com.noxproject.noxvault.ui.NoxTextField
import com.noxproject.noxvault.ui.PageHeader
import com.noxproject.noxvault.ui.PinField
import com.noxproject.noxvault.ui.PrimaryButton
import com.noxproject.noxvault.ui.SectionLabel
import com.noxproject.noxvault.ui.ToggleRow
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.BiometricHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================================================ root

/**
 * Photo / video vault. Routing is driven by the vault itself: not set up -> setup, closed -> PIN or
 * fingerprint every single time, open -> the vault. The vault locks the moment this screen goes away.
 */
@Composable
fun VaultRoot(activity: MainActivity, prefs: SecurePrefs, onExit: () -> Unit, onOpenSettings: () -> Unit = {}) {
    val vault = remember { VaultStore.get(activity) }
    val scope = rememberCoroutineScope()
    var setupDone by remember { mutableStateOf(vault.isSetUp()) }
    var stale by remember { mutableStateOf(prefs.vaultPinStale) }
    var linkSkipped by remember { mutableStateOf(false) }

    BackHandler { onExit() }

    // Whatever happens, the vault is closed again when this screen is left or the screen turns off.
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                vault.lock()
            }
        }
        activity.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        onDispose {
            try { activity.unregisterReceiver(receiver) } catch (_: Exception) { }
            vault.lock()
            activity.applyWindowSecurity()
        }
    }

    // Screenshots are only allowed while the vault is open AND the user switched the block off.
    val openNow = vault.isOpen
    val blockNow = vault.screenshotBlock
    SideEffect { activity.applyWindowSecurity() }
    @Suppress("UNUSED_VARIABLE") val keep = openNow to blockNow

    when {
        !setupDone -> VaultSetup(activity, prefs, vault, onCancel = onExit, onDone = { setupDone = true })

        !vault.isOpen -> VaultAuthPanel(
            activity = activity,
            prefs = prefs,
            vault = vault,
            title = "Photo Vault",
            subtitle = "Enter your PIN or use your fingerprint.\nEvery time you open the vault.",
            onAuthenticated = { key, usedPin ->
                scope.launch {
                    if (usedPin != null) {
                        // The PIN that opened the vault is not the app PIN any more -> the vault PIN is stale.
                        val s = withContext(Dispatchers.Default) { !prefs.verifyPin(usedPin) }
                        prefs.vaultPinStale = s
                        stale = s
                    }
                    linkSkipped = false
                    vault.open(key)
                    key.fill(0)
                    withContext(Dispatchers.IO) { try { vault.purgeExpired(prefs.binDays) } catch (_: Exception) { } }
                }
            },
            onCancel = onExit
        )

        stale && !linkSkipped -> LinkPinScreen(
            prefs = prefs,
            vault = vault,
            onLinked = { stale = false },
            onSkip = { linkSkipped = true }
        )

        else -> VaultHome(activity, prefs, vault, onExit, onOpenSettings)
    }
}

// ============================================================================================ small helpers

@Composable
internal fun VDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String?,
    onConfirm: () -> Unit = {},
    dismissText: String = "Cancel",
    confirmEnabled: Boolean = true,
    body: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        containerColor = NoxColors.Elevated,
        title = { Text(title, color = NoxColors.Text, fontSize = 18.sp) },
        text = { Column { body() } },
        confirmButton = {
            if (confirmText != null) TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText, color = NoxColors.Slate) } }
    )
}

@Composable
internal fun Body(text: String) {
    Text(text, color = NoxColors.Slate, fontSize = 14.sp, lineHeight = 20.sp)
}

private fun toast(ctx: Context, text: String) {
    Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
}

private class OpenMedia : ActivityResultContract<Array<String>, List<Uri>>() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, input)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
        val out = ArrayList<Uri>()
        intent.data?.let { out += it }
        val clip = intent.clipData
        if (clip != null) for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { out += it }
        return out.distinct()
    }
}

private enum class Cat(val label: String) { ALL("All"), PHOTOS("Photos"), VIDEOS("Videos"), DOCS("Docs"), BIN("Bin") }

@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Text(
        label,
        color = if (selected) Color.Black else NoxColors.Text,
        fontSize = 13.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) accent else NoxColors.Elevated)
            .combinedClickableNoRipple(onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    )
}

private fun Modifier.combinedClickableNoRipple(onClick: () -> Unit): Modifier =
    this.pointerInput(onClick) { detectTapGestures { onClick() } }

private fun fmtDuration(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

// ============================================================================================ setup

@Composable
private fun VaultSetup(
    activity: MainActivity,
    prefs: SecurePrefs,
    vault: VaultStore,
    onCancel: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var understood by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val canFp = remember { BiometricHelper.canUseStrongFingerprint(activity) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PageHeader("Set up Photo Vault", onCancel)
        NoxCard {
            Text("Read this first", color = NoxColors.Warn, fontSize = 17.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your photos and videos are encrypted on this phone. They open only with your app PIN or your fingerprint.\n\n" +
                    "If you lose both, NOTHING can bring them back. Not the recovery key, not the security question, " +
                    "not the 10-tap fallback and not your phone's lock. Nobody can help, including the developer.\n\n" +
                    "Uninstalling the app or clearing its data also erases the vault. Make an encrypted backup from the vault settings.",
                color = NoxColors.Text, fontSize = 14.sp, lineHeight = 20.sp
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = understood,
                onCheckedChange = { understood = it },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = Color.Black,
                    uncheckedColor = NoxColors.Slate
                )
            )
            Text(
                "I understand. If I lose my PIN and fingerprint, my vault is gone for good.",
                color = NoxColors.Text, fontSize = 14.sp, lineHeight = 19.sp
            )
        }
        PinField("Enter your app PIN to continue", pin) { pin = it; error = null }
        if (canFp) {
            ToggleRow(
                title = "Also unlock with fingerprint",
                subtitle = "Optional. You will be asked to touch the sensor once.",
                checked = fingerprint,
                onChange = { fingerprint = it }
            )
        } else {
            Text(
                "This phone has no strong fingerprint sensor enrolled for apps, so the vault opens with your PIN only.",
                color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp
            )
        }
        if (error != null) Text(error!!, color = NoxColors.Danger, fontSize = 13.sp)
        PrimaryButton("Create vault", enabled = understood && pin.length >= 4 && !busy) {
            val wait = prefs.lockoutRemainingMs()
            if (wait > 0) {
                error = "Too many attempts. Try again in ${(wait + 999) / 1000} s."
                return@PrimaryButton
            }
            busy = true
            val entered = pin
            scope.launch {
                val ok = withContext(Dispatchers.Default) { prefs.verifyPin(entered) }
                if (!ok) {
                    prefs.registerFailure()
                    prefs.logIntruder(IntruderKind.PIN, VAULT_TARGET)
                    pin = ""
                    busy = false
                    error = "Wrong PIN."
                    return@launch
                }
                prefs.registerSuccess()
                val created = withContext(Dispatchers.Default) {
                    try { vault.create(entered); true } catch (e: Exception) { false }
                }
                if (!created) {
                    busy = false
                    error = "Could not create the vault on this phone."
                    return@launch
                }
                prefs.vaultPinStale = false
                if (canFp && fingerprint) {
                    enableVaultFingerprint(activity, vault) { onDone() }
                } else onDone()
            }
        }
    }
}

// ============================================================================================ link new PIN

/** After an app PIN reset the vault still has the old PIN: let the user link the current one. */
@Composable
private fun LinkPinScreen(prefs: SecurePrefs, vault: VaultStore, onLinked: () -> Unit, onSkip: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Link your current PIN", color = NoxColors.Text, fontSize = 22.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "You reset your app PIN, so the vault still uses the old one. Enter your current app PIN to make it open the vault too.",
            color = NoxColors.Slate, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp
        )
        Spacer(Modifier.height(20.dp))
        PinField("Current app PIN", pin) { pin = it; error = null }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error!!, color = NoxColors.Danger, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Link PIN", enabled = pin.length >= 4 && !busy) {
            val wait = prefs.lockoutRemainingMs()
            if (wait > 0) {
                error = "Too many attempts. Try again in ${(wait + 999) / 1000} s."
                return@PrimaryButton
            }
            busy = true
            val entered = pin
            scope.launch {
                val ok = withContext(Dispatchers.Default) { prefs.verifyPin(entered) }
                if (!ok) {
                    prefs.registerFailure()
                    prefs.logIntruder(IntruderKind.PIN, VAULT_TARGET)
                    pin = ""
                    busy = false
                    error = "Wrong PIN."
                    return@launch
                }
                prefs.registerSuccess()
                val linked = withContext(Dispatchers.Default) {
                    try { vault.relinkPin(entered); true } catch (e: Exception) { false }
                }
                busy = false
                if (linked) {
                    prefs.vaultPinStale = false
                    onLinked()
                } else error = "Could not link the PIN."
            }
        }
        GhostButton("Not now") { onSkip() }
    }
}

// ============================================================================================ home

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultHome(activity: MainActivity, prefs: SecurePrefs, vault: VaultStore, onExit: () -> Unit, onOpenSettings: () -> Unit) {
    val ctx: Context = activity
    val scope = rememberCoroutineScope()

    var selected by remember { mutableStateOf(setOf<String>()) }
    var viewerId by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var reauth by remember { mutableStateOf<(() -> Unit)?>(null) }

    var importing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 0) }
    var importedOk by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var askDeleteOriginals by remember { mutableStateOf(false) }

    var confirmDelete by remember { mutableStateOf<List<VaultItem>?>(null) }
    var blockedAction by remember { mutableStateOf<String?>(null) }
    var confirmEmptyBin by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<VaultItem?>(null) }
    var pendingSave by remember { mutableStateOf<List<VaultItem>>(emptyList()) }

    var cat by remember { mutableStateOf(Cat.ALL) }
    var addMenu by remember { mutableStateOf(false) }
    val binDays = prefs.binDays
    val binItems = vault.items.filter { it.deleted > 0 }
    val ordered = when (cat) {
        Cat.BIN -> binItems.sortedByDescending { it.deleted }
        else -> vault.items.filter { it.deleted == 0L }.filter {
            when (cat) {
                Cat.PHOTOS -> it.isImage
                Cat.VIDEOS -> it.video
                Cat.DOCS -> it.isDoc
                else -> true
            }
        }.sortedByDescending { it.added }
    }

    fun markExternal() {
        Session.markExternalLaunch()
        vault.holdForExternal()
    }

    // ---- launchers
    val deleteOriginalsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        toast(ctx, if (r.resultCode == Activity.RESULT_OK) "Originals deleted." else "Originals were kept.")
    }

    fun runImport(uris: List<Uri>) {
        if (uris.isEmpty()) return
        importing = true
        progress = 0 to uris.size
        vault.beginOp()
        scope.launch {
            val ok = ArrayList<Uri>()
            var failed = 0
            withContext(Dispatchers.IO) {
                uris.forEachIndexed { i, u ->
                    try {
                        vault.importOne(u)
                        ok += u
                    } catch (e: Exception) {
                        failed++
                    }
                    progress = (i + 1) to uris.size
                }
            }
            vault.endOp()
            importing = false
            if (failed > 0) toast(ctx, "$failed file${if (failed == 1) "" else "s"} could not be imported and were left untouched.")
            if (ok.isNotEmpty()) {
                importedOk = ok
                askDeleteOriginals = true
            }
        }
    }

    val picker = rememberLauncherForActivityResult(OpenMedia()) { uris -> runImport(uris) }
    val mediaTypes = arrayOf("image/*", "video/*")
    val docTypes = arrayOf("*/*")

    fun openDocument(item: VaultItem) {
        vault.beginOp()
        scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { vault.exportToCache(listOf(item)).first() }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.vaultshare", f)
                val view = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, item.mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                markExternal()
                ctx.startActivity(Intent.createChooser(view, null))
            } catch (e: Exception) {
                toast(ctx, "No app on this phone can open this file.")
            } finally {
                vault.endOp()
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val list = pendingSave
        pendingSave = emptyList()
        if (tree == null || list.isEmpty()) return@rememberLauncherForActivityResult
        vault.beginOp()
        scope.launch {
            var saved = 0
            withContext(Dispatchers.IO) {
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                for (item in list) {
                    try {
                        val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, item.mime, item.name) ?: continue
                        ctx.contentResolver.openOutputStream(doc)?.use { vault.decryptTo(item, it) }
                        saved++
                    } catch (_: Exception) { }
                }
            }
            vault.endOp()
            toast(ctx, "Saved $saved of ${list.size}.")
        }
    }

    // ---- actions
    fun share(list: List<VaultItem>) {
        vault.beginOp()
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) { vault.exportToCache(list) }
                val uris = files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.vaultshare", it) }
                val send = if (uris.size == 1) {
                    Intent(Intent.ACTION_SEND).apply {
                        type = list[0].mime
                        putExtra(Intent.EXTRA_STREAM, uris[0])
                    }
                } else {
                    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "*/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    }
                }
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                markExternal()
                ctx.startActivity(Intent.createChooser(send, null))
            } catch (e: Exception) {
                toast(ctx, "Could not share.")
            } finally {
                vault.endOp()
            }
        }
    }

    fun saveToFolder(list: List<VaultItem>) {
        pendingSave = list
        markExternal()
        folderPicker.launch(null)
    }

    fun gated(what: String, action: () -> Unit) {
        if (vault.shareBlock) blockedAction = what else action()
    }

    fun exitSelection() {
        selected = emptySet()
    }

    val immersiveNow = viewerId != null || editing != null
    DisposableEffect(immersiveNow) {
        Session.immersive = immersiveNow
        onDispose { Session.immersive = false }
    }

    BackHandler(enabled = true) {
        when {
            editing != null -> editing = null
            reauth != null -> reauth = null
            viewerId != null -> viewerId = null
            showSettings -> showSettings = false
            selected.isNotEmpty() -> exitSelection()
            else -> onExit()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (showSettings) {
            VaultSettings(
                activity = activity,
                vault = vault,
                onBack = { showSettings = false },
                requestAuth = { reauth = it },
                markExternal = ::markExternal,
                onOpenAppSettings = onOpenSettings,
                prefs = prefs
            )
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // top bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selected.isEmpty()) {
                        Text("Vault", color = NoxColors.Text, fontSize = 26.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Box {
                            IconButton(onClick = { addMenu = true }, enabled = !importing && cat != Cat.BIN) {
                                Icon(Icons.Filled.Add, "Add", tint = NoxColors.Text)
                            }
                            androidx.compose.material3.DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Photos and videos") },
                                    onClick = { addMenu = false; markExternal(); picker.launch(mediaTypes) }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Documents") },
                                    onClick = { addMenu = false; markExternal(); picker.launch(docTypes) }
                                )
                            }
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Filled.Settings, "Vault settings", tint = NoxColors.Text)
                        }
                    } else {
                        IconButton(onClick = { exitSelection() }) { Icon(Icons.Filled.Close, "Cancel selection", tint = NoxColors.Text) }
                        Text("${selected.size} selected", color = NoxColors.Text, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        if (cat == Cat.BIN) {
                            TextButton(onClick = {
                                val ids = selected
                                selected = emptySet()
                                scope.launch(Dispatchers.IO) { vault.restore(ids) }
                            }) { Text("Restore") }
                        } else {
                            IconButton(onClick = {
                                val list = ordered.filter { it.id in selected }
                                gated("share") { share(list) }
                            }) { Icon(Icons.Filled.Share, "Share", tint = NoxColors.Text) }
                            TextButton(onClick = {
                                val list = ordered.filter { it.id in selected }
                                gated("save") { saveToFolder(list) }
                            }) { Text("Save") }
                        }
                        IconButton(onClick = { confirmDelete = ordered.filter { it.id in selected } }) {
                            Icon(Icons.Filled.Delete, "Delete", tint = NoxColors.Danger)
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Cat.values().forEach { c ->
                        val n = if (c == Cat.BIN) binItems.size else 0
                        Chip(if (c == Cat.BIN && n > 0) "Bin ($n)" else c.label, cat == c) {
                            cat = c
                            selected = emptySet()
                        }
                    }
                }
                if (cat == Cat.BIN) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Deleted items are kept for $binDays day${if (binDays == 1) "" else "s"}, then erased for good.",
                            color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f)
                        )
                        if (binItems.isNotEmpty()) TextButton(onClick = { confirmEmptyBin = true }) { Text("Empty") }
                    }
                }

                if (importing) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "Encrypting ${progress.first} of ${progress.second}…  Keep the app open.",
                            color = NoxColors.Slate, fontSize = 12.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (progress.second == 0) 0f else progress.first.toFloat() / progress.second },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = NoxColors.Elevated
                        )
                    }
                }

                if (ordered.isEmpty() && !importing) {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (vault.indexBroken) "Can't read the vault index"
                                else if (cat == Cat.BIN) "The bin is empty" else "Nothing here yet",
                                color = NoxColors.Text, fontSize = 18.sp
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (vault.indexBroken) "Nothing was changed and the vault is read-only. Restore a backup into a new vault if this keeps happening."
                                else if (cat == Cat.BIN) "Deleted items wait here before they are erased."
                                else "Tap + to add photos, videos or documents. They are encrypted here, and you can then remove the originals.",
                                color = NoxColors.Slate, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(104.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(ordered, key = { it.id }) { item ->
                            val isSel = item.id in selected
                            Tile(
                                vault = vault,
                                item = item,
                                selected = isSel,
                                binDays = binDays,
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        if (selected.isNotEmpty() || cat == Cat.BIN) {
                                            selected = if (isSel) selected - item.id else selected + item.id
                                        } else if (item.isDoc) {
                                            gated("open") { openDocument(item) }
                                        } else viewerId = item.id
                                    },
                                    onLongClick = { selected = selected + item.id }
                                )
                            )
                        }
                    }
                }
            }
        }

        // ---- full-screen viewer
        val vid = viewerId
        if (vid != null && !showSettings) {
            VaultViewer(
                vault = vault,
                items = ordered.filter { !it.isDoc },
                startId = vid,
                onClose = { viewerId = null },
                onDelete = { confirmDelete = listOf(it) },
                onEdit = { editing = it }
            )
        }
        editing?.let { target ->
            PhotoEditor(
                vault = vault,
                item = target,
                onClose = { editing = null },
                onSaved = { replaced ->
                    editing = null
                    if (replaced) viewerId = null
                }
            )
        }

        // ---- re-authentication overlay (PIN or fingerprint again)
        val onAuthed = reauth
        if (onAuthed != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) { detectTapGestures { } }
            ) {
                VaultAuthPanel(
                    activity = activity,
                    prefs = prefs,
                    vault = vault,
                    title = "Confirm it's you",
                    subtitle = "Enter your PIN or use your fingerprint to continue.",
                    onAuthenticated = { key, _ ->
                        key.fill(0)
                        reauth = null
                        onAuthed()
                    },
                    onCancel = { reauth = null }
                )
            }
        }
    }

    // ---- dialogs
    if (askDeleteOriginals) {
        VDialog(
            title = "Delete the originals?",
            onDismiss = { askDeleteOriginals = false },
            dismissText = "Keep them",
            confirmText = "Delete originals",
            onConfirm = {
                askDeleteOriginals = false
                val uris = importedOk
                importedOk = emptyList()
                scope.launch {
                    val failed = withContext(Dispatchers.IO) { OriginalsCleaner.deleteQuietly(ctx, uris) }
                    if (failed.isEmpty()) {
                        toast(ctx, "Originals deleted.")
                    } else {
                        val sender = OriginalsCleaner.systemDeleteRequest(ctx, failed)
                        if (sender != null) {
                            markExternal()
                            deleteOriginalsLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        } else {
                            toast(ctx, "${failed.size} original${if (failed.size == 1) "" else "s"} could not be deleted. Remove them from your gallery yourself.")
                        }
                    }
                }
            }
        ) {
            Body(
                "${importedOk.size} item${if (importedOk.size == 1) "" else "s"} encrypted and checked: each copy in the vault was decrypted and compared with the original.\n\n" +
                    "Deleting removes them from your gallery. Copies already in Google Photos, WhatsApp or other backups, and the gallery's bin, are not touched."
            )
        }
    }

    confirmDelete?.let { list ->
        val permanent = list.all { it.deleted > 0 }
        VDialog(
            title = (if (permanent) "Erase " else "Delete ") + "${list.size} item${if (list.size == 1) "" else "s"}?",
            onDismiss = { confirmDelete = null },
            confirmText = if (permanent) "Erase forever" else "Move to bin",
            onConfirm = {
                val ids = list.map { it.id }.toSet()
                confirmDelete = null
                selected = selected - ids
                scope.launch(Dispatchers.IO) { if (permanent) vault.delete(ids) else vault.trash(ids) }
            }
        ) {
            Body(
                if (permanent) "This permanently removes them from the vault. It cannot be undone."
                else "They stay in the bin for $binDays day${if (binDays == 1) "" else "s"} and can be restored until then."
            )
        }
    }

    if (confirmEmptyBin) {
        VDialog(
            title = "Empty the bin?",
            onDismiss = { confirmEmptyBin = false },
            confirmText = "Erase everything",
            onConfirm = {
                confirmEmptyBin = false
                selected = emptySet()
                scope.launch(Dispatchers.IO) { vault.emptyBin() }
            }
        ) { Body("All ${binItems.size} items are erased permanently. This cannot be undone.") }
    }

    blockedAction?.let { what ->
        VDialog(
            title = when (what) { "share" -> "Sharing is blocked"; "open" -> "Opening is blocked"; else -> "Saving is blocked" },
            onDismiss = { blockedAction = null },
            confirmText = "Turn block off",
            onConfirm = {
                blockedAction = null
                reauth = { vault.shareBlock = false }
            }
        ) {
            Body(
                "Items in the vault can't leave it while the share block is on. Turning it off needs your PIN or fingerprint again, " +
                    "and it switches back on when you leave the vault."
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(vault: VaultStore, item: VaultItem, selected: Boolean, binDays: Int, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) {
            try { vault.thumbnail(item)?.asImageBitmap() } catch (e: Throwable) { null }
        }
    }
    Box(
        modifier
            .aspectRatio(1f)
            .background(NoxColors.Card)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
    ) {
        bmp?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (item.isDoc) {
            val ext = item.name.substringAfterLast('.', "FILE").take(4).uppercase()
            Column(
                Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(ext, color = MaterialTheme.colorScheme.primary, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text(item.name, color = NoxColors.Slate, fontSize = 10.sp, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 12.sp)
            }
        }
        if (item.deleted > 0) {
            val left = ((item.deleted + binDays * 86_400_000L - System.currentTimeMillis()) / 3_600_000L).coerceAtLeast(0)
            Text(
                if (left >= 24) "${(left + 23) / 24}d left" else "${left}h left",
                color = Color.White, fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        if (item.video) {
            Text(
                "▶ " + (if (item.durationMs > 0) fmtDuration(item.durationMs) else "video"),
                color = Color.White, fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(15.dp)) }
        }
    }
}

// ============================================================================================ settings

@Composable
private fun VaultSettings(
    activity: MainActivity,
    vault: VaultStore,
    onBack: () -> Unit,
    requestAuth: (() -> Unit) -> Unit,
    markExternal: () -> Unit,
    onOpenAppSettings: () -> Unit,
    prefs: SecurePrefs
) {
    val ctx: Context = activity
    var binDays by remember { mutableStateOf(prefs.binDays) }
    val scope = rememberCoroutineScope()
    var fpLinked by remember { mutableStateOf(vault.fingerprintLinked()) }
    val canFp = remember { BiometricHelper.canUseStrongFingerprint(activity) }

    var backupDialog by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePassword by remember { mutableStateOf("") }
    var working by remember { mutableStateOf<String?>(null) }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = backupPassword
        backupPassword = ""
        if (uri == null) return@rememberLauncherForActivityResult
        working = "Writing backup…"
        vault.beginOp()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openOutputStream(uri)?.use { vault.writeBackup(it, pw) } ?: error("no stream")
                    true
                } catch (e: Exception) { false }
            }
            vault.endOp()
            working = null
            toast(ctx, if (ok) "Backup saved. Keep the password safe: it cannot be recovered." else "Backup failed.")
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreUri = uri
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        PageHeader("Vault settings", onBack)

        SectionLabel("Protection")
        NoxCard {
            ToggleRow(
                title = "Block screenshots and screen recording",
                subtitle = "On by default. Turning it off needs your PIN or fingerprint.",
                checked = vault.screenshotBlock,
                onChange = { on -> if (on) vault.screenshotBlock = true else requestAuth { vault.screenshotBlock = false } }
            )
            ToggleRow(
                title = "Block sharing and saving out",
                subtitle = "On by default. Items can't be shared or saved to your phone while this is on.",
                checked = vault.shareBlock,
                onChange = { on -> if (on) vault.shareBlock = true else requestAuth { vault.shareBlock = false } }
            )
            Text(
                "Both switch back on whenever you leave the vault.",
                color = NoxColors.Slate, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
            )
        }

        SectionLabel("Unlock")
        NoxCard {
            if (canFp) {
                ToggleRow(
                    title = "Unlock vault with fingerprint",
                    subtitle = "Your PIN always works too. If you add a new fingerprint to the phone, this turns itself off.",
                    checked = fpLinked,
                    onChange = { on ->
                        if (on) {
                            enableVaultFingerprint(activity, vault) { fpLinked = vault.fingerprintLinked() }
                        } else {
                            vault.removeFingerprint()
                            fpLinked = false
                        }
                    }
                )
            } else {
                Text(
                    "Fingerprint unlock for the vault needs a strong fingerprint sensor. On this phone the vault opens with your PIN only.",
                    color = NoxColors.Slate, fontSize = 13.sp, lineHeight = 18.sp
                )
            }
        }

        SectionLabel("Recycle bin")
        NoxCard {
            Text("Keep deleted items for", color = NoxColors.Text, fontSize = 15.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 5, 7).forEach { d ->
                    Chip("$d day${if (d == 1) "" else "s"}", binDays == d) {
                        binDays = d
                        prefs.binDays = d
                        scope.launch(Dispatchers.IO) { try { vault.purgeExpired(d) } catch (_: Exception) { } }
                    }
                }
            }
        }

        SectionLabel("Backup")
        NoxCard {
            ActionRow("Create encrypted backup", "Protected by a backup password you choose now.") {
                backupPassword = ""
                backupDialog = true
            }
            ActionRow("Restore from backup", "Adds the items from a backup file to this vault.") {
                markExternal()
                openBackupLauncher.launch(arrayOf("*/*"))
            }
        }

        SectionLabel("Session")
        NoxCard {
            ActionRow("Lock vault now") { vault.lock() }
            ActionRow("Nox Vault app settings", "PIN, recovery, disguise, appearance.") { onOpenAppSettings() }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "Reminder: if you lose both your PIN and your fingerprint, nothing can open the vault. " +
                "The recovery key, security question and 10-tap fallback do not work here.",
            color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(24.dp))
    }

    working?.let { label ->
        VDialog(title = label, onDismiss = { }, confirmText = null, dismissText = "Please wait") {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = NoxColors.Black)
        }
    }

    if (backupDialog) {
        var confirm by remember { mutableStateOf("") }
        val valid = backupPassword.length >= 8 && backupPassword == confirm
        VDialog(
            title = "Backup password",
            onDismiss = { backupDialog = false; backupPassword = "" },
            confirmText = "Choose file",
            confirmEnabled = valid,
            onConfirm = {
                backupDialog = false
                markExternal()
                val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                createLauncher.launch("NoxVault-backup-$stamp.noxvault")
            }
        ) {
            Body("At least 8 characters. You need it to restore. If you forget it, the backup cannot be opened by anyone.")
            Spacer(Modifier.height(12.dp))
            NoxTextField("Password", backupPassword, { backupPassword = it }, visualTransformation = PasswordVisualTransformation())
            Spacer(Modifier.height(8.dp))
            NoxTextField("Repeat password", confirm, { confirm = it }, visualTransformation = PasswordVisualTransformation())
        }
    }

    restoreUri?.let { uri ->
        VDialog(
            title = "Backup password",
            onDismiss = { restoreUri = null; restorePassword = "" },
            confirmText = "Restore",
            confirmEnabled = restorePassword.isNotEmpty(),
            onConfirm = {
                val pw = restorePassword
                restorePassword = ""
                restoreUri = null
                working = "Restoring…"
                vault.beginOp()
                scope.launch {
                    var added = 0
                    var message: String? = null
                    withContext(Dispatchers.IO) {
                        try {
                            added = ctx.contentResolver.openInputStream(uri)?.use { vault.restoreBackup(it, pw) } ?: error("no stream")
                        } catch (e: WrongBackupPasswordException) {
                            message = "Wrong backup password."
                        } catch (e: KeystoreLostException) {
                            message = "Restore failed."
                        } catch (e: Exception) {
                            message = e.message?.takeIf { it.startsWith("This is not") } ?: "Restore failed."
                        }
                    }
                    vault.endOp()
                    working = null
                    toast(ctx, message ?: "Restored $added item${if (added == 1) "" else "s"}.")
                }
            }
        ) {
            Body("Enter the password you chose when you made this backup.")
            Spacer(Modifier.height(12.dp))
            NoxTextField("Password", restorePassword, { restorePassword = it }, visualTransformation = PasswordVisualTransformation())
        }
    }
}
