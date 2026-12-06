package com.offlinemsg

import com.offlinemsg.core.Engine
import com.offlinemsg.transport.InternetTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Process-wide UI/service state. */
object Bus {
    val lines = MutableStateFlow<List<String>>(emptyList())
    val running = MutableStateFlow(false)
    val peers = MutableStateFlow<Set<String>>(emptySet())            // transport endpoint ids
    val online = MutableStateFlow<Set<String>>(emptySet())           // verified friend codes in range
    val requests = MutableStateFlow<Map<String, String>>(emptyMap()) // friend code -> nickname (unpaired, verified)
    val openChat = MutableStateFlow<String?>(null)
    val pendingOpen = MutableStateFlow<String?>(null)
    val tick = MutableStateFlow(0)   // bumps when a per-friend local setting changes
    fun bump() = tick.update { it + 1 }   // friend code to open in the Chats tab
    @Volatile var internet: InternetTransport? = null
    @Volatile var mailbox: com.offlinemsg.core.Mailbox? = null
    /** friend code -> why their waiting messages have not gone out yet */
    val mailNote = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Active status from the relay: tag-hex -> online. Use isActive(friendCode). */
    val presence = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    fun keyOf(code: String): String = com.offlinemsg.crypto.FriendCode.tag(code).joinToString("") { "%02x".format(it) }
    val typing = MutableStateFlow<Set<String>>(emptySet())           // friend codes currently typing to us
    val foreground = MutableStateFlow(false)
    @Volatile var engine: Engine? = null

    fun log(s: String) = lines.update { (listOf(s) + it).take(200) }
}
