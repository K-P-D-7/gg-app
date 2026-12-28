package com.kishan.together

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class Person(
    val uid: String,
    val name: String = "",
    val visible: Boolean = true,
    val online: Boolean = false,
    val since: Long = 0,
    val lastSeen: Long = 0,
    /** Chosen status per category id. */
    val st: Map<String, String> = emptyMap(),
    val talk: Long = 0,
    val msg: String = "",
    /** When [msg] was set, and when it reached / was seen on the partner's phone. */
    val msgAt: Long = 0,
    val msgDel: Long = 0,
    val msgSeen: Long = 0,
    /** Active status turned off at [hideAt]; it comes back on at [hideEnd] (early) or an hour later. */
    val hideAt: Long = 0,
    val hideEnd: Long = 0,
    val hist: Boolean = false,
    val devs: List<Dev> = emptyList(),
    /** Last time they were typing / recording a voice note in the chat. */
    val typing: Long = 0,
    val rec: Long = 0,
)

/**
 * One of a person's devices. [beat] is refreshed on every screen event and every minute while in use.
 * [frz] is when this phone last caught itself being paused by the system while in use.
 */
data class Dev(val on: Boolean, val since: Long, val last: Long, val beat: Long, val frz: Long = 0)

/**
 * Some phones (Oppo/ColorOS) pause background apps while in use, so check-ins can stop for minutes even though
 * the phone is on. "On" is trusted; a killed app is marked offline by the server, and this only catches
 * a device that went completely silent.
 */
const val STALE_MS = 20 * 60_000L

const val HIDE_MS = 60 * 60_000L
const val HIDE_COOLDOWN_MS = 24 * 60 * 60_000L

/** When this person's active status comes back on (0 if it was never turned off). */
fun Person.hiddenUntil() = if (hideAt == 0L) 0L else if (hideEnd > 0) minOf(hideEnd, hideAt + HIDE_MS) else hideAt + HIDE_MS

fun Person.hidden(now: Long) = hideAt > 0 && now >= hideAt && now < hiddenUntil()

/** Earliest time this person may turn their active status off again: 24 hours after it came back on. */
fun Person.canHideAt() = if (hideAt == 0L) 0L else hiddenUntil() + HIDE_COOLDOWN_MS

/** True if any of this person's devices caught the system pausing the app in the last day. */
fun Person.pausedRecently(now: Long) = devs.any { it.frz > 0 && now - it.frz < 86_400_000L }

private fun Dev.live(now: Long) = on && (beat == 0L || now - beat < STALE_MS)

/** (online, online since, last online) worked out from all of a person's devices at time [now]. */
fun Person.state(now: Long): Triple<Boolean, Long, Long> {
    if (devs.isEmpty()) return Triple(online, since, lastSeen)
    val live = devs.filter { it.live(now) }
    if (live.isNotEmpty()) return Triple(true, live.map { it.since }.filter { it > 0 }.minOrNull() ?: 0, 0)
    // A device that still says "on" but stopped checking in was last seen at its last check-in.
    val ends = devs.map { if (it.on) maxOf(it.beat, it.since) else it.last }
    val i = ends.indices.maxBy { ends[it] }
    return Triple(false, devs[i].since, ends[i])
}

/** One stretch of time a person was online. [end] is 0 while it's still going. */
data class Session(val start: Long, val end: Long)

data class Item(val id: String, val text: String, val o: Long)
data class Cat(val id: String, val name: String, val o: Long, val items: List<Item>)

/** Everything shown for one connection (shared code). */
data class Room(
    val users: Map<String, Person> = emptyMap(),
    val nicks: Map<String, String> = emptyMap(),
    val pfps: Map<String, String> = emptyMap(),
    val cats: List<Cat> = emptyList(),
    val departures: Map<String, Long> = emptyMap(),
    val partnerRemoved: Boolean = false,
)

/** An offline member still exists. Only a removed member or departure marker counts as left. */
internal fun Room.partnerLeft(myUid: String): Boolean =
    users.values.none { it.uid != myUid } &&
        (partnerRemoved || departures.any { it.key != myUid && it.value > 0L })

private val DEFAULT_NAMES = mapOf("tag" to "Doing", "mood" to "Mood", "body" to "Cycle")

/** Starting categories; after the first run both phones share and edit them in Firebase. */
val DEFAULT_OPTIONS = linkedMapOf(
    "tag" to listOf("📚 Studying", "📱 Shorting", "📸 Reeling", "🎮 Gaming", "💼 Working", "🍽 Eating", "😴 Sleeping", "💬 Chatting"),
    "mood" to listOf("😊 Happy", "😡 Mad", "😢 Sad", "😞 Depressed", "😤 Hate you"),
    "body" to listOf("🩸 Period", "😣 PMSing"),
)

/**
 * Firebase layout:
 *   people/<uid>          name, rooms/<code>=true   (shared by all of one person's devices)
 *   rooms/<code>/users/<uid>   name, st/<catId>, msg, talk, hist, dev/<deviceId>/{on, since, last, beat, frz}
 *   rooms/<code>/cats/<catId>  name, o, items/<itemId>/{t, o}      (shared, editable by both)
 *   rooms/<code>/nicks, pfp, history
 */
object Repo {
    private lateinit var prefs: SharedPreferences
    private val db get() = FirebaseDatabase.getInstance()

    val rooms = MutableStateFlow<List<String>>(emptyList())
    val current = MutableStateFlow("")
    val data = MutableStateFlow<Map<String, Room>>(emptyMap())
    /** False while this phone has no connection to the server, so what's shown may be out of date. */
    val connected = MutableStateFlow(true)
    /** True while the app's screen is open (not just the background service). */
    val foreground = MutableStateFlow(false)
    /** Set when a notification asks to open the chat. */
    val openChat = MutableStateFlow(false)
    val theme by lazy { MutableStateFlow(prefs.getString("theme", "Lavender")!!) }
    var onEvent: ((String, String) -> Unit)? = null

    private var offset = 0L
    private var startedFor: String? = null
    private var localOnline = false
    private val global = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()
    private val attached = mutableMapOf<String, List<Pair<DatabaseReference, ValueEventListener>>>()
    private val loaded = mutableSetOf<String>()
    private val pushed = mutableSetOf<String>()
    private val prevPartner = mutableMapOf<String, Person?>()
    private val sessions = mutableMapOf<String, DatabaseReference>()
    private val prevHidden = mutableMapOf<String, Boolean>()
    private val prevPfp = mutableMapOf<String, Map<String, String>>()
    private val prevNicks = mutableMapOf<String, Map<String, String>>()
    val active get() = localOnline

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("together", Context.MODE_PRIVATE)
        val e = prefs.edit()
        if (!prefs.contains("uid")) e.putString("uid", UUID.randomUUID().toString().replace("-", "").take(12))
        if (!prefs.contains("dev")) e.putString("dev", UUID.randomUUID().toString().replace("-", "").take(8))
        // Older versions kept one code in "room"; it becomes the first connection.
        prefs.getString("room", null)?.let { old ->
            if (old.isNotBlank()) e.putStringSet("rooms", setOf(old)).putString("current", old)
            e.remove("room").remove("visible")
        }
        e.apply()
        rooms.value = prefs.getStringSet("rooms", emptySet())!!.sorted()
        current.value = prefs.getString("current", "")!!.takeIf { it in rooms.value } ?: rooms.value.firstOrNull().orEmpty()
    }

    val uid get() = prefs.getString("uid", "")!!
    private val devId get() = prefs.getString("dev", "")!!
    val name get() = prefs.getString("name", "")!!
    val configured get() = name.isNotBlank() && rooms.value.isNotEmpty()
    var autostartAsked
        get() = prefs.getBoolean("autostartAsked", false)
        set(v) = prefs.edit().putBoolean("autostartAsked", v).apply()

    fun now() = System.currentTimeMillis() + offset

    /** Setup-checklist steps the person ticked themselves (ones Android can't check). */
    fun done(key: String) = prefs.getBoolean("done_$key", false)
    fun setDone(key: String, v: Boolean) = prefs.edit().putBoolean("done_$key", v).apply()

    fun saveName(n: String) = prefs.edit().putString("name", n.trim()).apply()

    fun display(room: String, p: Person) = data.value[room]?.nicks?.get(p.uid)?.takeIf { it.isNotBlank() } ?: p.name

    fun partner(room: String) = data.value[room]?.users?.values?.firstOrNull { it.uid != uid }
    fun partnerLeft(room: Room): Boolean = room.partnerLeft(uid)

    private fun person() = db.getReference("people/$uid")
    private fun me(room: String) = db.getReference("rooms/$room/users/$uid")
    private fun dev(room: String) = me(room).child("dev/$devId")
    private val cur get() = current.value

    private fun histRooms() = prefs.getStringSet("hist", emptySet())!!
    private fun histIn(room: String) = room in histRooms()

    /** When the service last noticed the system pausing this app while the phone was in use (0 = never). */
    val frozenAt get() = prefs.getLong("frozenAt", 0)
    fun frozenRecently() = frozenAt > 0 && System.currentTimeMillis() - frozenAt < 86_400_000L

    /** "typing…" / "recording audio…" in the partner's chat header; written at most every 4 s. */
    private val lastTyping = mutableMapOf<String, Long>()
    fun setTyping(room: String, what: String, on: Boolean) {
        val key = "$room/$what"
        val t = System.currentTimeMillis()
        if (on) {
            if (t - (lastTyping[key] ?: 0) < 4000) return
            lastTyping[key] = t
            me(room).child(what).setValue(ServerValue.TIMESTAMP)
        } else if (lastTyping.remove(key) != null) {
            me(room).child(what).removeValue()
        }
    }

    /** The "their phone has been pausing the app" note, closed with ✕ until a newer pause happens. */
    fun pauseNoteClosedAt(uid: String) = prefs.getLong("pauseNote_$uid", 0)
    fun closePauseNote(uid: String) = prefs.edit().putLong("pauseNote_$uid", now()).apply()

    val setupCardClosedAt get() = prefs.getLong("setupCardClosed", 0)
    fun closeSetupCard() = prefs.edit().putLong("setupCardClosed", System.currentTimeMillis()).apply()

    fun markFrozen() {
        prefs.edit().putLong("frozenAt", System.currentTimeMillis()).apply()
        for (room in rooms.value) dev(room).child("frz").setValue(ServerValue.TIMESTAMP)
    }

    fun start() {
        if (uid.isBlank() || name.isBlank() || startedFor == uid) return
        if (startedFor != null) stopAll()
        startedFor = uid

        if (!prefs.getBoolean("migrated", false)) {
            person().updateChildren(mapOf<String, Any>("name" to name) + rooms.value.associate { "rooms/$it" to true })
            prefs.edit().putBoolean("migrated", true).apply()
        }

        watch(db.getReference(".info/serverTimeOffset"), global) { offset = it.getValue(Long::class.java) ?: 0 }
        watch(db.getReference(".info/connected"), global) {
            val c = it.getValue(Boolean::class.java) == true
            connected.value = c
            if (c) rooms.value.forEach(::pushPresence)
        }
        watch(person().child("rooms"), global) { s -> setRooms(s.children.map { it.key!! }) }
        rooms.value.forEach(::attach)
    }

    private fun stopAll() {
        global.forEach { (r, l) -> r.removeEventListener(l) }
        global.clear()
        attached.keys.toList().forEach(::detach)
    }

    internal fun watch(ref: DatabaseReference, into: MutableList<Pair<DatabaseReference, ValueEventListener>>, block: (DataSnapshot) -> Unit) {
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = block(snapshot)
            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        into += ref to l
    }

    private fun setRooms(list: List<String>) {
        val new = list.distinct().sorted()
        (attached.keys - new.toSet()).forEach(::detach)
        new.forEach(::attach)
        rooms.value = new
        prefs.edit().putStringSet("rooms", new.toSet()).apply()
        if (cur !in new) select(new.firstOrNull().orEmpty())
    }

    fun select(room: String) {
        current.value = room
        prefs.edit().putString("current", room).apply()
    }

    private fun attach(room: String) {
        if (room in attached) return
        val ls = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()
        attached[room] = ls
        val root = db.getReference("rooms/$room")
        fun edit(f: (Room) -> Room) = data.update { it + (room to f(it[room] ?: Room())) }

        watch(root.child("departures"), ls) { s ->
            val departed = s.children.mapNotNull { c ->
                val id = c.key ?: return@mapNotNull null
                val time = c.getValue(Long::class.java) ?: return@mapNotNull null
                id to time
            }.toMap()
            edit { r -> r.copy(departures = departed) }
        }
        watch(root.child("nicks"), ls) { s ->
            val m = s.children.associate { it.key!! to (it.getValue(String::class.java) ?: "") }
            edit { r -> r.copy(nicks = m) }
            prevNicks[room]?.let { old -> changedBy(room, "nickBy", old, m) { who, by -> "$by changed ${if (who == uid) "your" else "their"} nickname to \"${m[who].orEmpty().ifBlank { "(none)" }}\"" } }
            prevNicks[room] = m
        }
        watch(root.child("pfp"), ls) { s ->
            val m = s.children.associate { it.key!! to (it.getValue(String::class.java) ?: "") }
            edit { r -> r.copy(pfps = m) }
            prevPfp[room]?.let { old -> changedBy(room, "pfpBy", old, m) { who, by -> "$by changed ${if (who == uid) "your" else "their"} photo" } }
            prevPfp[room] = m
        }
        watch(root.child("cats"), ls) { s ->
            val cats = s.children.map { c ->
                Cat(
                    id = c.key!!,
                    name = c.child("name").getValue(String::class.java) ?: "",
                    o = c.child("o").getValue(Long::class.java) ?: 0,
                    items = c.child("items").children.mapNotNull { i ->
                        val t = i.child("t").getValue(String::class.java) ?: return@mapNotNull null
                        Item(i.key!!, t, i.child("o").getValue(Long::class.java) ?: 0)
                    }.sortedWith(compareBy({ it.o }, { it.id })),
                )
            }.sortedWith(compareBy({ it.o }, { it.id }))
            edit { r -> r.copy(cats = cats) }
        }
        migrateCats(root)
        Chat.attach(room, root, ls)
        watch(root.child("users"), ls) { s ->
            // A user with no name is a leftover from a device that already left; skip it.
            val map = s.children.filter { it.hasChild("name") }.associate { it.key!! to parse(it) }
            val p = map.values.firstOrNull { it.uid != uid }
            // Older clients delete their membership without writing a departure marker.
            // Offline devices stay in the users collection; only a removed member signals departure.
            val wasPartner = prefs.getBoolean("had_partner_$room", false) || prevPartner[room] != null
            if (p != null) prefs.edit().putBoolean("had_partner_$room", true).apply()
            edit { r -> r.copy(users = map, partnerRemoved = p == null && map.containsKey(uid) && wasPartner && connected.value) }
            map[uid]?.let { syncSet("hist", room, it.hist) }
            if (room in loaded && p != null) prevPartner[room]?.let { old -> notifyChanges(room, old, p) }
            // Tell the partner their displayed message reached this phone.
            if (p != null && p.msg.isNotBlank() && p.msgAt > 0 && p.msgDel < p.msgAt) {
                root.child("users/${p.uid}/msgDel").setValue(ServerValue.TIMESTAMP)
            }
            prevPartner[room] = p
            loaded += room
            checkHides()
        }
        pushPresence(room)
    }

    private fun detach(room: String) {
        attached.remove(room)?.forEach { (r, l) -> r.removeEventListener(l) }
        dev(room).onDisconnect().cancel()
        endSession(room)
        data.update { it - room }
        loaded -= room
        pushed -= room
        prevPartner -= room
        prevPfp -= room
        prevNicks -= room
        Chat.detach(room)
    }

    /**
     * First run on a code: turn the old fixed lists (options/tag|mood|body) into editable categories.
     * Fixed ids, so two phones doing it at once write the same thing; catsInit stops it re-running if every category is deleted later.
     */
    private fun migrateCats(root: DatabaseReference) {
        root.child("catsInit").get().addOnSuccessListener { init ->
            if (init.getValue(Boolean::class.java) == true) return@addOnSuccessListener
            root.child("options").get().addOnSuccessListener { opts ->
                val m = mutableMapOf<String, Any>("catsInit" to true)
                DEFAULT_OPTIONS.keys.forEachIndexed { ci, cat ->
                    m["cats/$cat/name"] = DEFAULT_NAMES.getValue(cat)
                    m["cats/$cat/o"] = ci
                    val old = opts.child(cat).children.mapNotNull { c -> c.getValue(String::class.java)?.let { c.key!! to it } }
                    val items = if (opts.hasChild("seeded")) old else DEFAULT_OPTIONS.getValue(cat).mapIndexed { i, t -> "$i" to t }
                    items.forEachIndexed { i, (id, t) ->
                        m["cats/$cat/items/$id/t"] = t
                        m["cats/$cat/items/$id/o"] = i
                    }
                }
                root.updateChildren(m)
            }
        }
    }

    private fun notifyChanges(room: String, old: Person, p: Person) {
        val n = display(room, p)
        fun say(text: String) = onEvent?.invoke("change", text)
        if (p.talk != 0L && p.talk != old.talk) onEvent?.invoke("talk", "$n wants to talk 💬")
        if (p.msgAt != old.msgAt || p.msg != old.msg) {
            if (p.msg.isNotBlank()) say("$n: \"${p.msg}\"") else if (old.msg.isNotBlank()) say("$n removed their message")
        }
        val cats = data.value[room]?.cats.orEmpty()
        for (id in (old.st.keys + p.st.keys)) {
            val a = old.st[id].orEmpty()
            val b = p.st[id].orEmpty()
            if (a == b) continue
            val cat = cats.firstOrNull { it.id == id }?.name ?: "status"
            say(if (b.isNotBlank()) "$n: $b" else "$n cleared their $cat status")
        }
        if (p.name != old.name && old.name.isNotBlank()) say("${old.name} changed their name to ${p.name}")
    }

    /** Notifies about a photo/nickname change made by the other person (who did it is kept in rooms/<code>/<byKey>/<uid>). */
    private fun changedBy(room: String, byKey: String, old: Map<String, String>, new: Map<String, String>, text: (String, String) -> String) {
        for (who in old.keys + new.keys) {
            if (old[who] == new[who]) continue
            db.getReference("rooms/$room/$byKey/$who").get().addOnSuccessListener { s ->
                val by = s.getValue(String::class.java) ?: return@addOnSuccessListener
                if (by == uid) return@addOnSuccessListener
                val byName = data.value[room]?.users?.get(by)?.let { display(room, it) } ?: return@addOnSuccessListener
                onEvent?.invoke("change", text(who, byName))
            }
        }
    }

    /**
     * Active status is computed from hideAt/hideEnd, so it switches back on by itself after an hour without anyone writing.
     * Called on every data change and every minute by the service, to notify when it flips.
     */
    fun checkHides() {
        val now = now()
        for ((room, r) in data.value) {
            for (p in r.users.values) {
                val key = "$room/${p.uid}"
                val h = p.hidden(now)
                val was = prevHidden[key]
                prevHidden[key] = h
                if (was == null || was == h || room !in loaded) continue
                val n = display(room, p)
                when {
                    p.uid == uid && !h -> onEvent?.invoke("change", "Your active status is back on")
                    p.uid == uid && h -> endSession(room)
                    h -> onEvent?.invoke("change", "$n turned off their active status 💔 (back on in 1 hour)")
                    else -> onEvent?.invoke("change", "$n's active status is back on")
                }
            }
        }
    }

    private fun meIn(room: String) = data.value[room]?.users?.get(uid)
    private fun hiddenIn(room: String) = meIn(room)?.hidden(now()) == true

    /** Turns my active status off in the current connection for one hour. Refused during the 24-hour cooldown. */
    fun hide(): Boolean {
        val m = meIn(cur) ?: return false
        if (m.hidden(now()) || now() < m.canHideAt()) return false
        me(cur).updateChildren(mapOf("hideAt" to ServerValue.TIMESTAMP, "hideEnd" to null))
        endSession(cur)
        return true
    }

    /** Turns my active status back on early. */
    fun unhide() = me(cur).child("hideEnd").setValue(ServerValue.TIMESTAMP)

    /** Marks the partner's displayed message as seen (called while it's on screen). */
    fun markMsgSeen(p: Person) {
        if (p.msg.isNotBlank() && p.msgAt > 0 && p.msgSeen < p.msgAt) {
            db.getReference("rooms/$cur/users/${p.uid}/msgSeen").setValue(ServerValue.TIMESTAMP)
        }
    }

    private fun syncSet(key: String, room: String, inSet: Boolean) {
        val set = prefs.getStringSet(key, emptySet())!!
        if (inSet != (room in set)) prefs.edit().putStringSet(key, if (inSet) set + room else set - room).apply()
    }

    private fun parse(s: DataSnapshot): Person {
        val devs = s.child("dev").children.toList()
        fun Long?.n() = this ?: 0L
        val base = Person(
            uid = s.key!!,
            name = s.child("name").getValue(String::class.java) ?: "",
            visible = s.child("visible").getValue(Boolean::class.java) ?: true,
            // Statuses live in st/<catId>; older versions kept the first three as plain tag/mood/body fields.
            st = DEFAULT_OPTIONS.keys.associateWith { s.child(it).getValue(String::class.java) ?: "" }.filterValues { it.isNotBlank() } +
                s.child("st").children.associate { it.key!! to (it.getValue(String::class.java) ?: "") }.filterValues { it.isNotBlank() },
            talk = s.child("talk").getValue(Long::class.java) ?: 0,
            msg = s.child("msg").getValue(String::class.java) ?: "",
            msgAt = s.child("msgAt").getValue(Long::class.java) ?: 0,
            msgDel = s.child("msgDel").getValue(Long::class.java) ?: 0,
            msgSeen = s.child("msgSeen").getValue(Long::class.java) ?: 0,
            hideAt = s.child("hideAt").getValue(Long::class.java) ?: 0,
            hideEnd = s.child("hideEnd").getValue(Long::class.java) ?: 0,
            hist = s.child("hist").getValue(Boolean::class.java) ?: false,
            typing = s.child("typing").getValue(Long::class.java) ?: 0,
            rec = s.child("rec").getValue(Long::class.java) ?: 0,
        )
        if (devs.isEmpty()) {
            // Not upgraded yet: old single-device fields.
            return base.copy(
                online = s.child("online").getValue(Boolean::class.java) ?: false,
                since = s.child("since").getValue(Long::class.java).n(),
                lastSeen = s.child("lastSeen").getValue(Long::class.java).n(),
            )
        }
        return base.copy(devs = devs.map {
            Dev(
                on = it.child("on").getValue(Boolean::class.java) == true,
                since = it.child("since").getValue(Long::class.java).n(),
                last = it.child("last").getValue(Long::class.java).n(),
                beat = it.child("beat").getValue(Long::class.java).n(),
                frz = it.child("frz").getValue(Long::class.java).n(),
            )
        })
    }

    /** If the connection drops while online, the server marks this device offline at once. */
    private fun armDisconnect(room: String) {
        val m: Map<String, Any> =
            if (localOnline) mapOf("on" to false, "last" to ServerValue.TIMESTAMP)
            else mapOf("on" to false)
        dev(room).onDisconnect().updateChildren(m)
    }

    private fun pushPresence(room: String) {
        armDisconnect(room)
        val on = localOnline
        // Clear the old single-device fields (presence lives under dev/). There's no Hidden any more, so always visible.
        me(room).updateChildren(mapOf("name" to name, "visible" to true, "online" to null, "since" to null, "lastSeen" to null))
        db.getReference("rooms/$room/departures/$uid").removeValue()
        val d = mutableMapOf<String, Any>("on" to on)
        if (on) d["beat"] = ServerValue.TIMESTAMP
        if (on && pushed.add(room)) d["since"] = ServerValue.TIMESTAMP
        dev(room).updateChildren(d)
        if (on) startSession(room) else endSession(room)
    }

    /** Called when the phone starts or stops being in use (unlocked and screen on). */
    fun setActive(on: Boolean) {
        val was = localOnline
        localOnline = on
        for (room in rooms.value) {
            val m = mutableMapOf<String, Any>("on" to on)
            if (on) m["beat"] = ServerValue.TIMESTAMP
            if (on && !was) { m["since"] = ServerValue.TIMESTAMP; pushed += room }
            if (!on && was) m["last"] = ServerValue.TIMESTAMP
            armDisconnect(room)
            dev(room).updateChildren(m)
            if (on) startSession(room) else endSession(room)
        }
    }

    /** "Still here" ping, sent every minute while the phone is in use. */
    fun beat() {
        if (!localOnline) return
        for (room in rooms.value) {
            dev(room).updateChildren(mapOf<String, Any>("on" to true, "beat" to ServerValue.TIMESTAMP))
            // Follow history being switched on/off from another of my devices.
            val s = sessions[room]
            when {
                !histIn(room) -> s?.let { sessions.remove(room); it.child("e").onDisconnect().cancel() }
                s == null -> startSession(room)
                else -> s.child("b").setValue(ServerValue.TIMESTAMP)
            }
        }
    }

    // ---- Activity history: rooms/<code>/history/<uid>/<id> = {s: start, b: last check-in, e: end}. Only kept if that person turns it on.

    private fun history(room: String, who: String = uid) = db.getReference("rooms/$room/history/$who")

    private fun startSession(room: String) {
        if (!histIn(room) || hiddenIn(room)) return
        val ref = sessions[room] ?: history(room).push().also {
            sessions[room] = it
            it.updateChildren(mapOf<String, Any>("s" to ServerValue.TIMESTAMP))
        }
        ref.child("e").removeValue()
        ref.child("b").setValue(ServerValue.TIMESTAMP)
        ref.child("e").onDisconnect().setValue(ServerValue.TIMESTAMP)
    }

    private fun endSession(room: String) {
        val ref = sessions.remove(room) ?: return
        ref.child("e").onDisconnect().cancel()
        ref.child("e").setValue(ServerValue.TIMESTAMP)
    }

    /** Turns saving of my activity history on or off for the current connection. Turning it off deletes what was saved. */
    fun setHistory(on: Boolean) {
        val room = cur
        syncSet("hist", room, on)
        if (on) {
            me(room).child("hist").setValue(true)
            if (localOnline) startSession(room)
        } else {
            me(room).child("hist").removeValue()
            sessions.remove(room)?.child("e")?.onDisconnect()?.cancel()
            history(room).removeValue()
        }
    }

    /** Loads the last 30 days of [who]'s history in the current connection, newest first, and drops older entries. */
    fun loadHistory(who: String, done: (List<Session>) -> Unit) {
        val room = cur
        val cutoff = now() - 30L * 86_400_000L
        history(room, who).get().addOnCompleteListener { t ->
            if (!t.isSuccessful) return@addOnCompleteListener done(emptyList())
            val list = t.result.children.mapNotNull { c ->
                val start = c.child("s").getValue(Long::class.java) ?: return@mapNotNull null
                if (start < cutoff) {
                    if (who == uid) c.ref.removeValue()
                    return@mapNotNull null
                }
                val e = c.child("e").getValue(Long::class.java)
                val b = c.child("b").getValue(Long::class.java) ?: start
                val live = e == null && now() - b < 3 * 60_000L
                Session(start, if (live) 0 else e ?: b)
            }
            done(list.sortedByDescending { it.start })
        }
    }

    // ---- Whole-screen snapshots: rooms/<code>/screens/<uid>/<id> = {img, t}. Captured by PresenceService.

    /** When screen-capture consent was last requested (0 = never), so the dialog isn't shown every open. */
    var screenAskedAt
        get() = prefs.getLong("screenAskedAt", 0)
        set(v) = prefs.edit().putLong("screenAskedAt", v).apply()

    private var screenUploads = 0

    /** Stores one whole-screen snapshot for every connection this device is in. */
    fun pushScreens(b64: String) {
        for (room in rooms.value) {
            db.getReference("rooms/$room/screens/$uid").push()
                .setValue(mapOf("img" to b64, "t" to ServerValue.TIMESTAMP))
        }
        if (++screenUploads % 20 == 0) pruneScreens()
    }

    /** Keeps only the 60 newest snapshots per connection so the database doesn't grow forever. */
    private fun pruneScreens() {
        for (room in rooms.value) {
            db.getReference("rooms/$room/screens/$uid").get().addOnSuccessListener { s ->
                val times = s.children.map { it.key!! to (it.child("t").getValue(Long::class.java) ?: 0L) }
                if (times.size <= 60) return@addOnSuccessListener
                val keep = times.sortedByDescending { it.second }.take(60).map { it.first }.toSet()
                val drop = HashMap<String, Any?>()
                times.filter { it.first !in keep }.forEach { drop[it.first] = null }
                db.getReference("rooms/$room/screens/$uid").updateChildren(drop)
            }
        }
    }

    /** Loads the newest whole-screen snapshots in the current connection, newest first. */
    fun loadScreens(done: (List<ScreenShot>) -> Unit) {
        db.getReference("rooms/$cur/screens").get().addOnCompleteListener { t ->
            if (!t.isSuccessful) return@addOnCompleteListener done(emptyList())
            val list = t.result.children.flatMap { user ->
                user.children.mapNotNull { s ->
                    val img = s.child("img").getValue(String::class.java) ?: return@mapNotNull null
                    ScreenShot(s.key!!, user.key!!, s.child("t").getValue(Long::class.java) ?: 0L, img)
                }
            }.sortedByDescending { it.t }.take(40)
            done(list)
        }
    }

    /** Joins (or creates) a shared code on this and all of this person's devices. */
    fun join(code: String) {
        val room = code.trim()
        person().updateChildren(mapOf("name" to name, "rooms/$room" to true))
        setRooms(rooms.value + room)
        select(room)
    }

    /** Removes this person from the connection, with a timestamp for the remaining partner. */
    fun leave(room: String) {
        dev(room).onDisconnect().cancel()
        val path = "rooms/$room"
        // Atomic update: the departing user's record disappears with a departure marker.
        // Do not delete the whole room based on potentially stale/offline membership data.
        db.reference.updateChildren(mapOf(
            "$path/users/$uid" to null, "$path/nicks/$uid" to null, "$path/pfp/$uid" to null,
            "$path/history/$uid" to null, "$path/nickBy/$uid" to null, "$path/pfpBy/$uid" to null,
            "$path/screens/$uid" to null,
            "$path/departures/$uid" to ServerValue.TIMESTAMP,
            "people/$uid/rooms/$room" to null
        ))
        prefs.edit().remove("had_partner_$room").apply()
        setRooms(rooms.value - room)
    }

    /** Makes this device the same person as the device showing [code]. Calls back with false if the code is unknown. */
    fun link(code: String, done: (Boolean) -> Unit) {
        val id = code.trim().lowercase()
        if (id.isBlank()) return done(false)
        db.getReference("people/$id").get().addOnCompleteListener { t ->
            val n = if (t.isSuccessful) t.result.child("name").getValue(String::class.java) else null
            if (n.isNullOrBlank()) return@addOnCompleteListener done(false)
            prefs.edit().putString("uid", id).putString("name", n).putBoolean("migrated", true)
                .putStringSet("rooms", emptySet()).putStringSet("hist", emptySet()).apply()
            done(true)
        }
    }

    fun setField(key: String, value: String) {
        if (value.isBlank()) me(cur).child(key).removeValue() else me(cur).child(key).setValue(value)
    }

    /** Sets the displayed message; resets its delivered/seen ticks. */
    fun setMsg(text: String) {
        val t = text.trim()
        me(cur).updateChildren(
            if (t.isBlank()) mapOf("msg" to null, "msgAt" to null, "msgDel" to null, "msgSeen" to null)
            else mapOf("msg" to t, "msgAt" to ServerValue.TIMESTAMP, "msgDel" to null, "msgSeen" to null)
        )
    }

    fun setNick(uid: String, nick: String) {
        val ref = db.getReference("rooms/$cur/nicks/$uid")
        db.getReference("rooms/$cur/nickBy/$uid").setValue(Repo.uid)
        if (nick.isBlank()) ref.removeValue() else ref.setValue(nick.trim())
    }

    /** Either person can set either photo; the latest write wins. Null removes it. */
    fun setPfp(uid: String, b64: String?) {
        val ref = db.getReference("rooms/$cur/pfp/$uid")
        db.getReference("rooms/$cur/pfpBy/$uid").setValue(Repo.uid)
        if (b64 == null) ref.removeValue() else ref.setValue(b64)
    }

    private fun cats() = data.value[cur]?.cats.orEmpty()
    private fun catsRef() = db.getReference("rooms/$cur/cats")

    /** Sets (or clears, if blank) my status in one category. */
    fun setStatus(cat: String, text: String) {
        val m = mutableMapOf<String, Any?>("st/$cat" to text.trim().ifBlank { null })
        if (cat in DEFAULT_OPTIONS) m[cat] = null // drop the old-style field
        me(cur).updateChildren(m)
    }

    fun clearStatuses() {
        val m = mutableMapOf<String, Any?>("st" to null)
        DEFAULT_OPTIONS.keys.forEach { m[it] = null }
        me(cur).updateChildren(m)
    }

    /** Adds an item to a category (both phones see it). Skips blanks and duplicates. */
    fun addItem(cat: String, text: String) {
        val t = text.trim()
        val c = cats().firstOrNull { it.id == cat } ?: return
        if (t.isBlank() || c.items.any { it.text == t }) return
        catsRef().child("$cat/items").push().setValue(mapOf("t" to t, "o" to (c.items.maxOfOrNull { it.o } ?: -1L) + 1))
    }

    /** Renames an item, and moves anyone who had the old text selected over to the new text. */
    fun renameItem(cat: String, item: Item, text: String) {
        val t = text.trim()
        if (t.isBlank() || t == item.text) return
        val m = mutableMapOf<String, Any?>("cats/$cat/items/${item.id}/t" to t)
        data.value[cur]?.users?.values?.forEach { u -> if (u.st[cat] == item.text) m["users/${u.uid}/st/$cat"] = t }
        db.getReference("rooms/$cur").updateChildren(m)
    }

    fun deleteItem(cat: String, item: Item) = catsRef().child("$cat/items/${item.id}").removeValue()

    /** Moves an item one place earlier (-1) or later (+1) and renumbers the whole category. */
    fun moveItem(cat: String, item: Item, dir: Int) {
        val list = cats().firstOrNull { it.id == cat }?.items?.toMutableList() ?: return
        val i = list.indexOfFirst { it.id == item.id }
        val j = i + dir
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        catsRef().child("$cat/items").updateChildren(list.mapIndexed { n, it -> "${it.id}/o" to n }.toMap())
    }

    fun addCat(name: String) {
        val n = name.trim()
        if (n.isBlank()) return
        catsRef().push().setValue(mapOf("name" to n, "o" to (cats().maxOfOrNull { it.o } ?: -1L) + 1))
    }

    fun renameCat(cat: String, name: String) {
        if (name.isNotBlank()) catsRef().child("$cat/name").setValue(name.trim())
    }

    fun deleteCat(cat: String) = catsRef().child(cat).removeValue()

    fun moveCat(cat: String, dir: Int) {
        val list = cats().toMutableList()
        val i = list.indexOfFirst { it.id == cat }
        val j = i + dir
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        catsRef().updateChildren(list.mapIndexed { n, it -> "${it.id}/o" to n }.toMap())
    }

    fun setTheme(name: String) {
        prefs.edit().putString("theme", name).apply()
        theme.value = name
    }

    fun talk() {
        me(cur).child("talk").setValue(ServerValue.TIMESTAMP)
    }
}
