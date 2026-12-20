package com.kishan.together

import android.content.Context
import android.content.SharedPreferences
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
 * [re] is the id of the message this one replies to, [rx] is each person's emoji reaction (uid → emoji),
 * [wave] is the voice note's loudness bars as digits 0-9. A message deleted for everyone has kind "deleted".
 * For a voice note that isn't view-once, [opened] marks that the other person played it.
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
    val re: String = "",
    val rx: Map<String, String> = emptyMap(),
    val wave: String = "",
)

/**
 * Chat: rooms/<code>/chat/<id> holds the messages. Photos and voice notes are never kept on the server:
 * the sender parks them at rooms/<code>/media/<id>, the other phone downloads them into its own storage and
 * deletes them from the server straight away. After that they exist only on the two phones.
 */
object Chat {
    private val db get() = FirebaseDatabase.getInstance()
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences

    val msgs = MutableStateFlow<Map<String, List<Msg>>>(emptyMap())
    /** Messages written on this phone that haven't reached the server yet (shown with a clock). */
    val pending = MutableStateFlow<Set<String>>(emptySet())
    /** Bumped when a media file lands on this phone, so the chat redraws. */
    val files = MutableStateFlow(0)
    /** Connection whose chat screen is open right now, if any. */
    val open = MutableStateFlow<String?>(null)

    private val known = mutableMapOf<String, MutableSet<String>>()
    private val fetching = mutableSetOf<String>()
    /** The partner's reaction on each of my messages, to notify when it changes. */
    private val knownRx = mutableMapOf<String, String>()

    /** Messages this person deleted only from their own phone. */
    val hidden = MutableStateFlow<Set<String>>(emptySet())

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "media").apply { mkdirs() }
        prefs = ctx.getSharedPreferences("chat", Context.MODE_PRIVATE)
        hidden.value = prefs.getStringSet("hidden", emptySet())!!.toSet()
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
                    re = c.child("re").getValue(String::class.java) ?: "",
                    rx = c.child("rx").children.associate { it.key!! to (it.getValue(String::class.java) ?: "") }.filterValues { it.isNotBlank() },
                    wave = c.child("wave").getValue(String::class.java) ?: "",
                )
            }.sortedWith(compareBy({ it.ts }, { it.id }))
            msgs.update { it + (room to list) }

            val first = room !in known
            val seenIds = known.getOrPut(room) { mutableSetOf() }
            val who = Repo.partner(room)?.let { Repo.display(room, it) }
            for (m in list) {
                val isNew = seenIds.add(m.id)
                if (m.kind == "deleted" && file(m).exists()) { file(m).delete(); files.update { it + 1 } }
                if (m.from == Repo.uid) {
                    // Their reaction on my message.
                    val r = m.rx.entries.firstOrNull { it.key != Repo.uid }?.value ?: ""
                    val old = knownRx.put(m.id, r)
                    if (!first && old != null && r.isNotBlank() && r != old && !(open.value == room && Repo.foreground.value)) {
                        Repo.onEvent?.invoke("chat", "${who ?: "They"} reacted $r to: ${preview(m)}")
                    }
                    continue
                }
                if (isNew && !first && !(open.value == room && Repo.foreground.value)) {
                    Repo.onEvent?.invoke("chat", "${who ?: "New message"}: ${preview(m)}")
                }
                if ((m.del == 0L || m.relay) && m.kind != "deleted") deliver(room, m)
            }
            if (open.value == room && Repo.foreground.value) markSeen(room)
        }
    }

    fun detach(room: String) {
        known -= room
        msgs.update { it - room }
    }

    fun preview(m: Msg) = when (m.kind) {
        "photo" -> if (m.once) "📷 Photo (view once)" else "📷 " + m.text.ifBlank { "Photo" }
        "voice" -> if (m.once) "🎤 Voice message (view once)" else "🎤 Voice message"
        "deleted" -> "This message was deleted"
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

    fun sendText(room: String, text: String, re: String? = null) {
        val t = text.trim()
        if (t.isBlank()) return
        val id = root(room).child("chat").push().key!!
        send(room, id, mapOf("kind" to "text", "t" to t) + (if (re != null) mapOf("re" to re) else emptyMap()))
    }

    /** Sends a photo or voice note. A permanent one stays in this phone's storage; a view-once one isn't kept by the sender. */
    fun sendMedia(
        room: String, kind: String, bytes: ByteArray, once: Boolean,
        dur: Long = 0, caption: String = "", re: String? = null, wave: String = "",
    ) {
        val id = root(room).child("chat").push().key!!
        val body = mutableMapOf<String, Any>("kind" to kind, "once" to once, "relay" to true)
        if (dur > 0) body["dur"] = dur
        if (caption.isNotBlank()) body["t"] = caption.trim()
        if (re != null) body["re"] = re
        if (wave.isNotBlank()) body["wave"] = wave
        if (!once) runCatching { File(dir, id + if (kind == "voice") ".m4a" else ".jpg").writeBytes(bytes) }
        send(room, id, body, Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    /** After a view-once photo/voice note has been used: delete it from this phone and tell the sender. */
    fun consume(room: String, m: Msg) {
        file(m).delete()
        root(room).child("chat/${m.id}/opened").setValue(ServerValue.TIMESTAMP)
        files.update { it + 1 }
    }

    /** The other person played a voice note (turns its mic blue for the sender). */
    fun markPlayed(room: String, m: Msg) {
        if (!m.once && m.opened == 0L && m.from != Repo.uid) root(room).child("chat/${m.id}/opened").setValue(ServerValue.TIMESTAMP)
    }

    /** Sets my reaction; tapping the same emoji again removes it. */
    fun react(room: String, m: Msg, emoji: String) {
        val ref = root(room).child("chat/${m.id}/rx/${Repo.uid}")
        if (m.rx[Repo.uid] == emoji) ref.removeValue() else ref.setValue(emoji)
    }

    fun unreact(room: String, m: Msg) = root(room).child("chat/${m.id}/rx/${Repo.uid}").removeValue()

    /** Replaces my message with "This message was deleted" on both phones and removes any media. */
    fun deleteForEveryone(room: String, ms: List<Msg>) {
        val u = mutableMapOf<String, Any?>()
        for (m in ms.filter { it.from == Repo.uid }) {
            for (k in listOf("t", "once", "relay", "dur", "wave", "re", "rx", "opened")) u["chat/${m.id}/$k"] = null
            u["chat/${m.id}/kind"] = "deleted"
            u["media/${m.id}"] = null
            file(m).delete()
        }
        if (u.isNotEmpty()) root(room).updateChildren(u)
        files.update { it + 1 }
    }

    /** Hides messages on this phone only (and removes their media from this phone). */
    fun deleteForMe(ms: List<Msg>) {
        ms.forEach { file(it).delete() }
        hidden.update { it + ms.map { m -> m.id } }
        prefs.edit().putStringSet("hidden", hidden.value).apply()
        files.update { it + 1 }
    }
}
