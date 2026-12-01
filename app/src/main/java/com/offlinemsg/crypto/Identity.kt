package com.offlinemsg.crypto

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.signature.SignatureConfig

/** Ed25519 keypair; keyset is encrypted by an Android Keystore master key (works on API 31+). */
class Identity private constructor(ctx: Context) {
    private val handle = run {
        SignatureConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(ctx, "msgr_keyset", "msgr_keys")
            .withKeyTemplate(KeyTemplates.get("ED25519_RAW"))
            .withMasterKeyUri("android-keystore://msgr_master")
            .build().keysetHandle
    }

    val publicKey: ByteArray =
        (handle.publicKeysetHandle.primary.key as Ed25519PublicKey).publicKeyBytes.toByteArray()
    val body: String = FriendCode.body(publicKey)
    val friendCode: String = FriendCode.forKey(publicKey)

    fun sign(data: ByteArray): ByteArray =
        handle.getPrimitive(RegistryConfiguration.get(), PublicKeySign::class.java).sign(data)

    companion object {
        @Volatile private var i: Identity? = null
        fun get(ctx: Context): Identity = i ?: synchronized(this) {
            i ?: Identity(ctx.applicationContext).also { i = it }
        }
    }
}
