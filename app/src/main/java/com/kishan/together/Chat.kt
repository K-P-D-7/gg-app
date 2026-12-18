package com.kishan.together

import android.content.Context
import android.util.Base64
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * One chat message. [kind] is "text", "photo" or "voice".
 * [ts] = reached the server, [del] = reached the other phone, [seen] = they opened the chat, [opened] = a view-once item was used.
 * [relay] is true while a photo/voice note is still parked on the server waiting for the other phone.
 */
data class Msg(
    val id: String,
    val from: String,
    val kind: String,
    val text: String,
    val once: Boolean,
    val dur: Long,
    val ts: Long,
    val del: Long,
    val seen: Long,
    val opened: Long,
    val relay: Boolean,
)

/**
 * Chat: rooms/<code>/chat/<id> holds the messages. Photos and voice notes are never kept on the server:
 * the sender parks them at rooms/<code>/media/<id>, the other phone downloads them into its own storage and
 * deletes them from the server straight away. After that they exist only on the two phones.
 */
object Chat {
    private val db get() = FirebaseDatabase.getInstance()
    private lateinit var dir: File

    val msgs = MutableStateFlow<Map<String, List<Msg>>>(emptyMap())
    /** Messages written on this phone that haven't reached the server yet (shown with a clock). */
    val pending = MutableStateFlow<Set<String>>(emptySet())
    /** Bumped when a media file lands on this phone, so the chat redraws. */
    val files = MutableStateFlow(0)
    /** Connection whose chat screen is open right now, if any. */
    val open = MutableStateFlow<String?>(null)

    private val known = mutableMapOf<String, MutableSet<String>>()
    private val fetching = mutableSetOf<String>()

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "media").apply { mkdirs() }
    }

    fun file(m: Msg) = File(dir, m.id + if (m.kind == "voice") ".m4a" else ".jpg")

    private fun root(room: String) = db.getReference("rooms/$room")

    fun attach(room: String, r: DatabaseReference, ls: MutableList<Pair<DatabaseReference, ValueEventListener>>) {
        Repo.watch(r.child("chat"), ls) { s ->
            val list = s.children.mapNotNull { c ->
                val from = c.child("from").getValue(String::class.java) ?: return@mapNotNull null
                fun l(k: String) = c.child(k).getValue(Long::class.java) ?: 0L
                Msg(
                    id = c.key!!, from = from,
                    kind = c.child("kind").getValue(String::class.java) ?: "text",
                    text = c.child("t").getValue(String::class.java) ?: "",
                    once = c.child("once").getValue(Boolean::class.java) == true,
                    dur = l("dur"), ts = l("ts"), del = l("del"), seen = l("seen"), opened = l("opened"),
                    relay = c.child("relay").getValue(Boolean::class.java) == true,
                )
            }.sortedWith(compareBy({ it.ts }, { it.id }))
            msgs.update { it + (room to list) }

            val first = room !in known
            val seenIds = known.getOrPut(room) { mutableSetOf() }
            for (m in list) {
                val isNew = seenIds.add(m.id)
                if (m.from == Repo.uid) continue
                if (isNew && !first && !(open.value == room && Repo.foreground.value)) {
                    val who = Repo.partner(room)?.let { Repo.display(room, it) } ?: "New message"
                    Repo.onEvent?.invoke("chat", "$who: ${preview(m)}")
                }
                if (m.del == 0L || m.relay) deliver(room, m)
            }
            if (open.value == room && Repo.foreground.value) markSeen(room)
        }
    }

    fun detach(room: String) {
        known -= room
        msgs.update { it - room }
    }

    fun preview(m: Msg) = when (m.kind) {
        "photo" -> if (m.once) "📷 Photo (view once)" else "📷 Photo"
        "voice" -> if (m.once) "🎤 Voice message (view once)" else "🎤 Voice message"
        else -> m.text
    }

    /** Fetches a parked photo/voice note into this phone's storage, deletes it from the server, then ticks "delivered". */
    private fun deliver(room: String, m: Msg) {
        val r = root(room)
        if (!m.relay) {
            if (m.del == 0L) r.child("chat/${m.id}/del").setValue(ServerValue.TIMESTAMP)
            return
        }
        if (!fetching.add(m.id)) return
        r.child("media/${m.id}").get().addOnCompleteListener { t ->
            val b64 = if (t.isSuccessful) t.result.getValue(String::class.java) else null
            if (b64 != null) runCatching { file(m).writeBytes(Base64.decode(b64, Base64.DEFAULT)) }
            if (b64 != null || t.isSuccessful) {
                // Gone from the server for good; only the phones have it now.
                r.updateChildren(mapOf("media/${m.id}" to null, "chat/${m.id}/relay" to null, "chat/${m.id}/del" to ServerValue.TIMESTAMP))
            }
            fetching -= m.id
            files.update { it + 1 }
        }
    }

    fun markSeen(room: String) {
        val m = msgs.value[room].orEmpty().filter { it.from != Repo.uid && it.seen == 0L }
        if (m.isEmpty()) return
        root(room).child("chat").updateChildren(m.associate { "${it.id}/seen" to ServerValue.TIMESTAMP })
    }

    fun unread(room: String) = msgs.value[room].orEmpty().count { it.from != Repo.uid && it.seen == 0L }

    private fun send(room: String, id: String, body: Map<String, Any>, media: String? = null) {
        pending.update { it + id }
        val m = mutableMapOf<String, Any>("chat/$id" to body + mapOf("from" to Repo.uid, "ts" to ServerValue.TIMESTAMP))
        if (media != null) m["media/$id"] = media
        root(room).updateChildren(m).addOnCompleteListener { pending.update { p -> p - id } }
    }

    fun sendText(room: String, text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        val id = root(room).child("chat").push().key!!
        send(room, id, mapOf("kind" to "text", "t" to t))
    }

    /** Sends a photo or voice note. A permanent one stays in this phone's storage; a view-once one isn't kept by the sender. */
    fun sendMedia(room: String, kind: String, bytes: ByteArray, once: Boolean, dur: Long = 0) {
        val id = root(room).child("chat").push().key!!
        val body = mutableMapOf<String, Any>("kind" to kind, "once" to once, "relay" to true)
        if (dur > 0) body["dur"] = dur
        if (!once) runCatching { File(dir, id + if (kind == "voice") ".m4a" else ".jpg").writeBytes(bytes) }
        send(room, id, body, Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    /** After a view-once photo/voice note has been used: delete it from this phone and tell the sender. */
    fun consume(room: String, m: Msg) {
        file(m).delete()
        root(room).child("chat/${m.id}/opened").setValue(ServerValue.TIMESTAMP)
        files.update { it + 1 }
    }
}
