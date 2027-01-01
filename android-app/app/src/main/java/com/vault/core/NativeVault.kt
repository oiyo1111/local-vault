package com.vault.core

object NativeVault {
    init { System.loadLibrary("vault_core") }
    external fun sealVault(jsonData: String, password: String): ByteArray
    external fun openVault(blob: ByteArray, password: String): ByteArray
    external fun mergeVaultJson(localJson: String, incomingJson: String): ByteArray
}
