package com.vault.data

import android.content.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.google.gson.Gson
import com.vault.core.NativeVault
import java.io.File
import java.util.UUID

data class VaultEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val package_name: String = "",
    val web_domain: String = "",
    val notes: String = "",
    val updated_at: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

data class VaultDatabase(val version: Int = 1, val entries: List<VaultEntry> = emptyList())

object VaultRepository {
    private val gson = Gson()
    private var masterPassword: String? = null
    val isUnlocked = mutableStateOf(false)
    val entries = mutableStateListOf<VaultEntry>()

    private fun vaultFile(ctx: Context): File = File(ctx.filesDir, "primary.vault")
    fun hasExistingVault(ctx: Context): Boolean = vaultFile(ctx).exists()

    fun createVault(ctx: Context, password: String) {
        masterPassword = password
        entries.clear()
        saveToDisk(ctx)
        isUnlocked.value = true
    }

    fun unlock(ctx: Context, password: String): Result<Unit> = runCatching {
        val file = vaultFile(ctx)
        if (!file.exists()) error("尚未创建保险库")
        val plain = NativeVault.openVault(file.readBytes(), password)
        val db = gson.fromJson(String(plain, Charsets.UTF_8), VaultDatabase::class.java)
        plain.fill(0)
        masterPassword = password
        entries.clear()
        entries.addAll(db.entries.filter { !it.deleted })
        isUnlocked.value = true
    }

    fun lock() {
        masterPassword = null
        entries.clear()
        isUnlocked.value = false
    }

    fun upsertEntry(ctx: Context, entry: VaultEntry) {
        val updated = entry.copy(updated_at = System.currentTimeMillis())
        val idx = entries.indexOfFirst { it.id == updated.id }
        if (idx >= 0) entries[idx] = updated else entries.add(0, updated)
        saveToDisk(ctx)
    }

    fun deleteEntry(ctx: Context, id: String) {
        val pwd = masterPassword ?: return
        val file = vaultFile(ctx)
        val full = if (file.exists()) {
            gson.fromJson(String(NativeVault.openVault(file.readBytes(), pwd), Charsets.UTF_8), VaultDatabase::class.java)
        } else VaultDatabase()
        val next = full.entries.map { if (it.id == id) it.copy(deleted = true, updated_at = System.currentTimeMillis()) else it }
        file.writeBytes(NativeVault.sealVault(gson.toJson(VaultDatabase(1, next)), pwd))
        entries.removeAll { it.id == id }
    }

    private fun saveToDisk(ctx: Context) {
        val pwd = masterPassword ?: return
        val file = vaultFile(ctx)
        val deletedHistory = if (file.exists()) {
            runCatching {
                gson.fromJson(String(NativeVault.openVault(file.readBytes(), pwd), Charsets.UTF_8), VaultDatabase::class.java)
                    .entries.filter { it.deleted }
            }.getOrDefault(emptyList())
        } else emptyList()
        val activeIds = entries.map { it.id }.toSet()
        val all = entries.toList() + deletedHistory.filter { it.id !in activeIds }
        file.writeBytes(NativeVault.sealVault(gson.toJson(VaultDatabase(1, all)), pwd))
    }

    fun exportBackup(ctx: Context, uri: Uri, backupPassword: String? = null): Result<Unit> = runCatching {
        val pwd = backupPassword?.takeIf { it.isNotEmpty() } ?: masterPassword ?: error("保险库未解锁")
        val rawJson = gson.toJson(VaultDatabase(1, entries.toList()))
        val sealed = NativeVault.sealVault(rawJson, pwd)
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(sealed) } ?: error("无法写入目标文件")
    }

    fun importBackup(ctx: Context, uri: Uri, backupPassword: String): Result<Int> = runCatching {
        val pwd = masterPassword ?: error("请先解锁当前保险库")
        val blob = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取文件")
        val plain = NativeVault.openVault(blob, backupPassword)
        val incomingJson = String(plain, Charsets.UTF_8)
        plain.fill(0)
        val localJson = if (vaultFile(ctx).exists()) {
            String(NativeVault.openVault(vaultFile(ctx).readBytes(), pwd), Charsets.UTF_8)
        } else gson.toJson(VaultDatabase())
        val mergedBytes = NativeVault.mergeVaultJson(localJson, incomingJson)
        val mergedDb = gson.fromJson(String(mergedBytes, Charsets.UTF_8), VaultDatabase::class.java)
        vaultFile(ctx).writeBytes(NativeVault.sealVault(gson.toJson(mergedDb), pwd))
        entries.clear()
        entries.addAll(mergedDb.entries.filter { !it.deleted })
        entries.size
    }

    fun queryForAutofill(pkg: String?, domain: String?): List<VaultEntry> {
        val d = domain?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }
        val p = pkg?.lowercase()?.takeIf { it.isNotBlank() }
        return entries.filter { e ->
            (d != null && e.web_domain.isNotBlank() && (d == e.web_domain.lowercase() || d.endsWith(".${e.web_domain.lowercase()}"))) ||
            (p != null && e.package_name.isNotBlank() && p == e.package_name.lowercase())
        }
    }

    fun copySecretWithAutoClear(ctx: Context, label: String, secret: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, secret))
        Handler(Looper.getMainLooper()).postDelayed({
            if (cm.primaryClip?.getItemAt(0)?.text?.toString() == secret) {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }, 30_000L)
    }
}
