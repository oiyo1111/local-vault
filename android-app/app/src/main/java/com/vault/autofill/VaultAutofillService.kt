package com.vault.autofill

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.*
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.vault.R
import com.vault.data.VaultEntry
import com.vault.data.VaultRepository
import com.vault.ui.AutofillAuthActivity

class VaultAutofillService : AutofillService() {

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val fields = AssistStructureParser(structure).parse()
        if (fields.usernameId == null && fields.passwordId == null) {
            return callback.onSuccess(null)
        }

        // 未解锁：返回“点击指纹解锁”身份验证条
        if (!VaultRepository.isUnlocked.value) {
            val authIntent = Intent(this, AutofillAuthActivity::class.java).apply {
                putExtra("PKG", fields.packageName)
                putExtra("DOMAIN", fields.webDomain)
                putExtra("USER_ID", fields.usernameId)
                putExtra("PASS_ID", fields.passwordId)
            }
            val pi = PendingIntent.getActivity(
                this, 2001, authIntent,
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_CANCEL_CURRENT
            )
            val view = RemoteViews(packageName, R.layout.autofill_item).apply {
                setTextViewText(R.id.af_title, "解锁本地密码库")
                setTextViewText(R.id.af_subtitle, "点击验证指纹或主密码以填充")
            }
            val ids = listOfNotNull(fields.usernameId, fields.passwordId).toTypedArray()
            val response = FillResponse.Builder()
                .setAuthentication(ids, pi.intentSender, view)
                .build()
            return callback.onSuccess(response)
        }

        // 已解锁：按包名或域名匹配账密
        val matches = VaultRepository.queryForAutofill(fields.packageName, fields.webDomain)
        if (matches.isEmpty()) return callback.onSuccess(null)

        val builder = FillResponse.Builder()
        for (entry in matches) {
            builder.addDataset(buildDataset(packageName, entry, fields.usernameId, fields.passwordId))
        }
        callback.onSuccess(builder.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onSuccess()
    }

    companion object {
        fun buildDataset(
            pkgName: String,
            entry: VaultEntry,
            userId: android.view.autofill.AutofillId?,
            passId: android.view.autofill.AutofillId?
        ): Dataset {
            val view = RemoteViews(pkgName, R.layout.autofill_item).apply {
                setTextViewText(R.id.af_title, entry.title.ifBlank { entry.web_domain.ifBlank { entry.package_name } })
                setTextViewText(R.id.af_subtitle, entry.username)
            }
            val ds = Dataset.Builder(view)
            userId?.let { ds.setValue(it, AutofillValue.forText(entry.username)) }
            passId?.let { ds.setValue(it, AutofillValue.forText(entry.password)) }
            return ds.build()
        }
    }
}
