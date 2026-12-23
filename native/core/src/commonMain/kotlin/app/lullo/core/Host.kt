package app.lullo.core

/** A STUN or TURN server for one connection. */
data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

/** What a connection is for: messages with the nursery, its live picture and sound, or talk-back. */
enum class RtcKind { DATA, WATCH, TALK,
    /** The nursery's side of the same three: messages from a phone, the camera and microphone going out, talk-back coming in. */
    SERVE, SEND, HEAR }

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
    /** Local time minus UTC at [t], in ms: days, nights and routine times are the family's own. */
    fun zone(t: Long): Long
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

/** What the platform reports back; [Client] and [Nursery] both listen. */
interface Endpoint {
    fun onWsText(id: Int, text: String)
    fun onWsClosed(id: Int)
    fun onLocalDescription(pc: String, type: String, sdp: String)
    fun onLocalCandidate(pc: String, candidate: String, mid: String?, line: Int)
    fun onDataOpen(pc: String)
    fun onData(pc: String, data: ByteArray)
    fun onRtcClosed(pc: String)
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

/** The camera and microphone as they are now: 0 not in use, 1 working, 2 stopped. */
data class Media(val cam: Int = 0, val mic: Int = 0, val cams: Int = 0, val visible: Boolean = true, val battery: Int = -1, val charging: Boolean = true)
/** What a sender measured; null when the platform didn't report it. */
data class SendStats(val loss: Double?, val rttMs: Int?, val available: Double?, val limited: String, val frames: Long = -1)

/**
 * What the core needs from a device used as the nursery, on top of [Host].
 * Media rule (F25): a SEND connection is offered with a camera and a microphone line but no track; only [send] attaches them,
 * and the core calls it after the phone confirmed the call. A HEAR connection stays silent until [hear] names it.
 */
interface NurseryHost : Host {
    val db: CareDb
    fun media(): Media
    /** Attach or detach the camera and microphone on this verified call. */
    fun send(pc: String, video: Boolean, audio: Boolean)
    /** Sender limits; 0 = none. */
    fun limit(pc: String, bitrate: Int, fps: Int, scale: Int)
    fun sendStats(pc: String, done: (SendStats?) -> Unit)
    /** Play this phone's voice on the speaker (null: nobody's). */
    fun hear(pc: String?)
    /** Switch to the next camera. */
    fun flip()
}

/** The nursery's care records on disk. Everything in one [commit] is saved, or nothing is and it returns false. */
interface CareDb {
    fun meta(): String?
    fun all(): List<String>
    fun commit(put: Map<String, String>, delete: Collection<String>, meta: String, clear: Boolean): Boolean
}
