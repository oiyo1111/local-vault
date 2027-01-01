package com.vault.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

data class ParsedFields(
    val packageName: String?,
    val webDomain: String?,
    val usernameId: AutofillId?,
    val passwordId: AutofillId?,
    val usernameValue: String?,
    val passwordValue: String?
)

class AssistStructureParser(private val structure: AssistStructure) {
    private var domain: String? = null
    private var userId: AutofillId? = null
    private var passId: AutofillId? = null
    private var userVal: String? = null
    private var passVal: String? = null

    fun parse(): ParsedFields {
        val pkg = structure.activityComponent?.packageName
        for (i in 0 until structure.windowNodeCount) {
            traverse(structure.getWindowNodeAt(i).rootViewNode)
        }
        return ParsedFields(pkg, domain, userId, passId, userVal, passVal)
    }

    private fun traverse(node: AssistStructure.ViewNode) {
        if (domain == null && !node.webDomain.isNullOrBlank()) {
            domain = node.webDomain
        }
        val hints = node.autofillHints?.map { it.lowercase() }.orEmpty()
        val idEntry = node.idEntry?.lowercase().orEmpty()
        val hintText = node.hint?.lowercase().orEmpty()
        val inputType = node.inputType
        val isPasswordType = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (inputType and InputType.TYPE_MASK_VARIATION) in listOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )

        if (node.autofillId != null) {
            when {
                isPasswordType || hints.any { "password" in it } || "password" in idEntry || "密码" in hintText -> {
                    if (passId == null) {
                        passId = node.autofillId
                        passVal = node.autofillValue?.textValue?.toString()
                    }
                }
                hints.any { "username" in it || "email" in it || "phone" in it } ||
                    listOf("user", "account", "email", "login", "phone").any { it in idEntry } ||
                    listOf("账号", "邮箱", "手机", "用户").any { it in hintText } -> {
                    if (userId == null) {
                        userId = node.autofillId
                        userVal = node.autofillValue?.textValue?.toString()
                    }
                }
            }
        }
        for (i in 0 until node.childCount) {
            traverse(node.getChildAt(i))
        }
    }
}
