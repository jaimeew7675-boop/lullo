package app.lullo.core

/** A STUN or TURN server for one connection. */
data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

/** What a connection is for: messages with the nursery, its live picture and sound, or talk-back. */
enum class RtcKind { DATA, WATCH, TALK }

/** Counters read from WebRTC statistics; -1 means the platform didn't report it. */
data class RtcStats(
    val framesDecoded: Long = -1, val audioPackets: Long = -1, val lost: Long = 0, val received: Long = 0, val bytes: Long = 0,
    val rttMs: Int = -1, val relayed: Boolean = false, val width: Int = 0, val height: Int = 0, val hasPath: Boolean = false,
)

/**
 * Everything the core needs from a phone. The core decides; the platform only carries things out.
 *
 * Threading: every call in both directions happens on one thread (the main thread).
 * Media rule (F25): when a WATCH connection's tracks arrive, the platform keeps them disabled and unseen until [play] names
 * that connection. A TALK connection is offered with no microphone track; [talk] attaches it. The core calls both only after
 * the connection's DTLS fingerprints were confirmed over the authenticated channel.
 */
interface Host {
    fun now(): Long
    fun random(n: Int): ByteArray
    /** Small private values; the platform stores them encrypted and out of backups. */
    fun load(key: String): String?
    fun save(key: String, value: String?)

    /** [origin]: the Origin header to send, for Lullo's own signalling server. */
    fun wsOpen(id: Int, url: String, origin: String?)
    fun wsSend(id: Int, text: String)
    fun wsClose(id: Int)
    /** [done] gets the status (0 = no answer) and body. */
    fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit)

    /** DATA: create the channel [label] (ordered) and an offer. TALK: create an offer with a microphone line but no track. WATCH: wait for [rtcRemote]. */
    fun rtcOpen(pc: String, kind: RtcKind, label: String, ice: List<IceServer>)
    /** Apply the other side's description; for an offer, answer it receive-only and report the answer. */
    fun rtcRemote(pc: String, type: String, sdp: String)
    fun rtcCandidate(pc: String, candidate: String, mid: String?, line: Int)
    fun rtcSend(pc: String, data: ByteArray)
    fun rtcClose(pc: String)
    fun rtcStats(pc: String, done: (RtcStats?) -> Unit)
    /** Show and play this verified connection's picture and sound (null: nothing). */
    fun play(pc: String?)
    /** Attach (or detach) the microphone on this verified talk connection. */
    fun talk(pc: String, on: Boolean)
}

/** What went wrong or needs attention; the platform turns these into sounds and notifications. */
enum class Alarm { CRY, LOST, MOVE, JOIN }

interface Listener {
    /** Something visible changed; read [Client.state]. Called at most once per event. */
    fun changed()
    fun alarm(kind: Alarm)
    /** The nursery stopped crying, or the connection came back: a notification about it can go away. */
    fun calm(kind: Alarm) {}
    fun message(text: String) {}
}
