package com.offlinemsg.crypto

import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.signature.SignatureConfig
import com.google.crypto.tink.util.Bytes

object Verify {
    fun ok(pub: ByteArray, data: ByteArray, sig: ByteArray): Boolean = runCatching {
        SignatureConfig.register()
        val key = Ed25519PublicKey.create(Bytes.copyFrom(pub))
        val h = KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.importKey(key).withRandomId().makePrimary()).build()
        h.getPrimitive(RegistryConfiguration.get(), PublicKeyVerify::class.java).verify(sig, data)
        true
    }.getOrDefault(false)
}
