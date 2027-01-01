package com.vault.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.vault.data.VaultEntry
import com.vault.data.VaultRepository
import com.vault.security.BiometricKeyManager
import java.security.SecureRandom

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val oledDark = darkColorScheme(background = Color(0xFF000000), surface = Color(0xFF101413), primary = Color(0xFF34D399))
            MaterialTheme(colorScheme = oledDark) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    if (VaultRepository.isUnlocked.value) VaultHomeScreen(this) else UnlockScreen(this)
                }
            }
        }
    }
}

@Composable
fun UnlockScreen(activity: FragmentActivity) {
    val ctx = LocalContext.current
    val hasVault = remember { VaultRepository.hasExistingVault(ctx) }
    var pwd by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (hasVault && BiometricKeyManager.hasEnrolled(ctx)) {
            BiometricKeyManager.unlock(activity, onSuccess = { VaultRepository.unlock(ctx, it) }, onCancel = {})
        }
    }

    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(12.dp))
        Text(if (hasVault) "解锁本地密码库" else "创建本地密码库", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text("主密码（本地派生，永不上传）") },
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = {
            if (pwd.length < 6) { err = "主密码至少 6 位"; return@Button }
            if (hasVault) VaultRepository.unlock(ctx, pwd).onFailure { err = it.message }
            else VaultRepository.createVault(ctx, pwd)
        }, modifier = Modifier.fillMaxWidth()) { Text(if (hasVault) "解锁" else "初始化保险库") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultHomeScreen(activity: FragmentActivity) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<VaultEntry?>(null) }
    var showBackup by remember { mutableStateOf(false) }
    val filtered = VaultRepository.entries.filter {
        query.isBlank() || it.title.contains(query, true) || it.username.contains(query, true) || it.web_domain.contains(query, true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("本地密码库 (${VaultRepository.entries.size})") },
                actions = {
                    IconButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply { data = Uri.parse("package:${ctx.packageName}") })
                    }) { Icon(Icons.Default.AutoFixHigh, "启用自动填充") }
                    IconButton(onClick = { showBackup = true }) { Icon(Icons.Default.Backup, "备份与恢复") }
                    IconButton(onClick = { VaultRepository.lock() }) { Icon(Icons.Default.Lock, "锁定") }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, placeholder = { Text("搜索网站或账号...") },
                        singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    FloatingActionButton(onClick = { editing = VaultEntry() }) { Icon(Icons.Default.Add, "新增") }
                }
            }
        }
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp)) {
            items(filtered, key = { it.id }) { item ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { editing = item },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title.ifBlank { item.web_domain.ifBlank { "未命名" } }, style = MaterialTheme.typography.titleMedium)
                            Text(item.username, style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                        }
                        IconButton(onClick = {
                            VaultRepository.copySecretWithAutoClear(ctx, "password", item.password)
                            Toast.makeText(ctx, "已复制密码（30秒后清空）", Toast.LENGTH_SHORT).show()
                        }) { Icon(Icons.Default.ContentCopy, "复制", tint = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
        }
    }
    editing?.let { entry -> EntryEditorDialog(entry, { editing = null }, { VaultRepository.upsertEntry(ctx, it); editing = null }, { VaultRepository.deleteEntry(ctx, entry.id); editing = null }) }
    if (showBackup) BackupAndSecurityDialog(activity) { showBackup = false }
}

@Composable
fun EntryEditorDialog(entry: VaultEntry, onDismiss: () -> Unit, onSave: (VaultEntry) -> Unit, onDelete: () -> Unit) {
    var title by remember { mutableStateOf(entry.title) }
    var user by remember { mutableStateOf(entry.username) }
    var pass by remember { mutableStateOf(entry.password) }
    var domain by remember { mutableStateOf(entry.web_domain) }
    var pkg by remember { mutableStateOf(entry.package_name) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry.title.isBlank() && entry.username.isBlank()) "新建账号" else "编辑账号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("名称（如 GitHub）") })
                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("账号 / 邮箱") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it }, label = { Text("密码") },
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { pass = generateRandomPassword(16) }) { Icon(Icons.Default.Refresh, "随机生成") }
                }
                OutlinedTextField(value = domain, onValueChange = { domain = it }, label = { Text("网页域名（如 github.com）") })
                OutlinedTextField(value = pkg, onValueChange = { pkg = it }, label = { Text("应用包名（可选）") })
            }
        },
        confirmButton = { Button(onClick = { onSave(entry.copy(title = title, username = user, password = pass, web_domain = domain, package_name = pkg)) }) { Text("保存") } },
        dismissButton = {
            Row {
                if (entry.username.isNotBlank()) TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
fun BackupAndSecurityDialog(activity: FragmentActivity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var backupPwd by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        VaultRepository.exportBackup(ctx, uri, backupPwd.ifBlank { null })
            .onSuccess { Toast.makeText(ctx, "加密备份已导出！", Toast.LENGTH_LONG).show(); onDismiss() }
            .onFailure { Toast.makeText(ctx, "导出失败: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        if (backupPwd.isBlank()) {
            Toast.makeText(ctx, "请先在上方输入该备份文件的解密密码", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        VaultRepository.importBackup(ctx, uri, backupPwd)
            .onSuccess { count -> Toast.makeText(ctx, "智能合并完成，当前共 $count 条", Toast.LENGTH_LONG).show(); onDismiss() }
            .onFailure { Toast.makeText(ctx, "恢复失败: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("备份恢复与指纹安全") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = backupPwd, onValueChange = { backupPwd = it },
                    label = { Text("备份密码（导出留空用主密码）") }, visualTransformation = PasswordVisualTransformation())
                Button(onClick = { exportLauncher.launch("vault_${System.currentTimeMillis()}.vault") }, modifier = Modifier.fillMaxWidth()) {
                    Text("导出加密备份 (.vault)")
                }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("导入备份并智能合并")
                }
                if (BiometricKeyManager.isAvailable(ctx)) {
                    TextButton(onClick = {
                        if (backupPwd.isBlank()) Toast.makeText(ctx, "请先输入主密码以绑定指纹", Toast.LENGTH_SHORT).show()
                        else BiometricKeyManager.enroll(activity, backupPwd) { ok ->
                            Toast.makeText(ctx, if (ok) "指纹解锁已启用" else "绑定取消", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("绑定硬件指纹快捷解锁") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

fun generateRandomPassword(len: Int): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*-_=+"
    val rnd = SecureRandom()
    return (1..len).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
}
