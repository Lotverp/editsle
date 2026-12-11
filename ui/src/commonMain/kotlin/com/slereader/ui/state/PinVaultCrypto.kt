package com.slereader.ui.state

expect object PinVaultCrypto {
    fun encrypt(plaintext: String, password: String): String
    fun decrypt(payload: String, password: String): String
}
