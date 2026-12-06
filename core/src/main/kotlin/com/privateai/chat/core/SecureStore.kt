package com.privateai.chat.core

/**
 * Small key/value file store. On Android this is backed by AES-256-GCM encryption with a key that
 * never leaves the Android Keystore (see KeystoreSecureStore in the app module).
 */
interface SecureStore {
    fun read(name: String): String?
    fun write(name: String, data: String)
    fun delete(name: String)
}

class InMemorySecureStore : SecureStore {
    val files = mutableMapOf<String, String>()
    override fun read(name: String) = files[name]
    override fun write(name: String, data: String) { files[name] = data }
    override fun delete(name: String) { files.remove(name) }
}

fun interface Clock { fun now(): Long }
