/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.handoff

import java.security.SecureRandom

/** Why the handoff device said no; the server turns it into a short English sentence. */
sealed interface HandoffError {
    data object Disabled : HandoffError
    data object WrongCode : HandoffError
    data object TokenExpired : HandoffError
    data object TokenUnknown : HandoffError
    data object NotOwner : HandoffError
    data object NoTrack : HandoffError
    data object BadRequest : HandoffError
}

sealed interface HandoffAnswer<out T> {
    data class Ok<T>(val value: T) : HandoffAnswer<T>
    data class Refused(val error: HandoffError) : HandoffAnswer<Nothing>
}

/** A pairing token or the owner's control token: one device, one use, an expiry. */
internal data class HandoffGrant(val token: String, val deviceId: String, val deviceName: String, val expiresAtMs: Long)

/**
 * The publishing device's handoff state: the code it shows, the one-time tokens it gives out,
 * who owns playback right now, and the resume point it last published.
 *
 * Rules, all enforced here rather than in the HTTP layer so they are unit-testable:
 * - a code pairs exactly one device and is then replaced;
 * - a pairing token is one-time and expires after [PAIR_TTL_MS];
 * - taking over transfers ownership and invalidates every other issued token, so exactly one
 *   device owns playback at a time ([isRemote], [ownerName]);
 * - a paired device may pause/play/seek/queue the handoff while this one still owns it, through
 *   its pairing token (which expires), and nothing else on the account is reachable;
 * - the pairing code and tokens are drawn from injected sources, so tests are deterministic.
 */
class HandoffSession(
    val deviceId: String,
    val deviceName: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val tokenSource: () -> String = { secureToken() },
    private val codeSource: () -> String = { sixDigits() },
) {
    companion object {
        const val PAIR_TTL_MS = 2 * 60_000L
        const val OWNER_TTL_MS = 10 * 60_000L
        const val MAX_QUEUE = 25

        private val random = SecureRandom()

        internal fun sixDigits(): String = "%06d".format(random.nextInt(1_000_000))

        internal fun secureToken(): String {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }

    var enabled: Boolean = false
        private set

    private var codeValue: String = codeSource()
    private val pairTokens = LinkedHashMap<String, HandoffGrant>()
    private var owner: HandoffGrant? = null
    private var point: HandoffResumePoint? = null

    val code: String get() = codeValue

    /** Some other device has taken over: this one shows "playing on <device>". */
    val isRemote: Boolean get() = owner != null

    val ownerDeviceId: String get() = owner?.deviceId ?: deviceId
    val ownerDeviceName: String get() = owner?.deviceName ?: deviceName

    @Synchronized
    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) {
            pairTokens.clear()
            owner = null
            codeValue = codeSource()
        }
    }

    /** A new pairing code, e.g. when the user asks for another one. */
    @Synchronized
    fun newCode() {
        codeValue = codeSource()
        pairTokens.clear()
    }

    fun info(): HandoffInfo = HandoffInfo(
        deviceId = deviceId,
        deviceName = deviceName,
        ownerDeviceId = ownerDeviceId,
        ownerDeviceName = ownerDeviceName,
        playing = point?.playing == true && owner == null,
    )

    /** What this device publishes: while it owns playback, the live state, retimed to now. */
    @Synchronized
    fun publish(live: HandoffResumePoint) {
        if (owner != null) return
        val now = clock()
        point = live.retimed(now).copy(
            queue = live.queue.take(MAX_QUEUE),
            deviceId = deviceId,
            deviceName = deviceName,
            ownerDeviceId = deviceId,
            ownerDeviceName = deviceName,
        )
    }

    /** The resume point as another device would receive it (null before the first publish). */
    @Synchronized
    fun snapshot(): HandoffResumePoint? {
        prune()
        val p = point ?: return null
        return if (owner == null) {
            p.retimed(clock()).copy(ownerDeviceId = deviceId, ownerDeviceName = deviceName)
        } else {
            p.copy(ownerDeviceId = ownerDeviceId, ownerDeviceName = ownerDeviceName)
        }
    }

    /** A paired device may read the resume point before it takes over. */
    @Synchronized
    fun hasPairingToken(token: String): Boolean {
        prune()
        return token.isNotBlank() && pairTokens.containsKey(token)
    }

    private var failedPairAttempts = 0

    /** A device pairs with the six-digit code shown here; its token buys one take-over. */
    @Synchronized
    fun pair(codeText: String, clientId: String, clientName: String): HandoffAnswer<HandoffPairResponse> {
        if (!enabled) return HandoffAnswer.Refused(HandoffError.Disabled)
        prune()
        val matches = HandoffProtocol.isCode(codeText) &&
            java.security.MessageDigest.isEqual(codeText.toByteArray(Charsets.UTF_8), codeValue.toByteArray(Charsets.UTF_8))
        if (!matches) {
            failedPairAttempts++
            if (failedPairAttempts >= 5) {
                failedPairAttempts = 0
                codeValue = codeSource()
            }
            return HandoffAnswer.Refused(HandoffError.WrongCode)
        }
        failedPairAttempts = 0
        val now = clock()
        val token = tokenSource()
        val device = clientId.trim().take(64).ifEmpty { "unknown" }
        val name = clientName.trim().take(64).ifEmpty { "Another device" }
        pairTokens[token] = HandoffGrant(token, device, name, now + PAIR_TTL_MS)
        codeValue = codeSource()
        return HandoffAnswer.Ok(HandoffPairResponse(ok = true, token = token, expiresAtMs = now + PAIR_TTL_MS))
    }

    /**
     * The paired device takes over: the publisher's playback is paused by the caller, ownership
     * moves here, and every other token is dropped — one owner at a time.
     */
    @Synchronized
    fun takeover(token: String): HandoffAnswer<HandoffTakeoverResponse> {
        if (!enabled) return HandoffAnswer.Refused(HandoffError.Disabled)
        val now = clock()
        val grant = pairTokens.remove(token) ?: return HandoffAnswer.Refused(HandoffError.TokenUnknown)
        if (grant.expiresAtMs <= now) return HandoffAnswer.Refused(HandoffError.TokenExpired)
        val p = point ?: return HandoffAnswer.Refused(HandoffError.NoTrack)
        if (!p.hasTrack) return HandoffAnswer.Refused(HandoffError.NoTrack)
        val control = tokenSource()
        owner = HandoffGrant(control, grant.deviceId, grant.deviceName, now + OWNER_TTL_MS)
        pairTokens.clear()
        point = p.retimed(now).copy(
            playing = false,
            ownerDeviceId = grant.deviceId,
            ownerDeviceName = grant.deviceName,
        )
        return HandoffAnswer.Ok(
            HandoffTakeoverResponse(
                ok = true,
                ownerToken = control,
                ownerTokenExpiresAtMs = owner!!.expiresAtMs,
                resume = snapshot(),
            ),
        )
    }

    /**
     * Pause/play/seek/queue of the handoff, from a paired device, while this one still owns the
     * music. Everything else is refused; after a take-over there is no remote control left —
     * the new owner plays its own copy, and this device only shows "playing on <device>".
     */
    @Synchronized
    fun control(token: String, action: HandoffAction, positionMs: Long?, queue: List<HandoffQueueItem>): HandoffAnswer<Unit> {
        if (!enabled) return HandoffAnswer.Refused(HandoffError.Disabled)
        if (owner != null) return HandoffAnswer.Refused(HandoffError.NotOwner)
        val grant = pairTokens[token] ?: return HandoffAnswer.Refused(HandoffError.TokenUnknown)
        val now = clock()
        if (grant.expiresAtMs <= now) {
            pairTokens.remove(token)
            return HandoffAnswer.Refused(HandoffError.TokenExpired)
        }
        val refusal = when (action) {
            HandoffAction.SEEK -> if (positionMs == null || positionMs < 0L) HandoffError.BadRequest else null
            HandoffAction.QUEUE -> if (queue.isEmpty() || queue.size > MAX_QUEUE) HandoffError.BadRequest else null
            HandoffAction.PAUSE, HandoffAction.PLAY -> null
        }
        return if (refusal != null) HandoffAnswer.Refused(refusal) else HandoffAnswer.Ok(Unit)
    }

    /** Quit playing here, bring the music back: ownership returns and the caller resumes locally. */
    @Synchronized
    fun takeBack(): HandoffResumePoint? {
        owner = null
        pairTokens.clear()
        val p = point ?: return null
        point = p.copy(ownerDeviceId = deviceId, ownerDeviceName = deviceName, playing = false, publishedAtMs = clock())
        return snapshot()
    }

    @Synchronized
    fun clear() {
        pairTokens.clear()
        owner = null
        point = null
    }

    private fun prune() {
        val now = clock()
        pairTokens.entries.removeAll { it.value.expiresAtMs <= now }
        if (owner?.expiresAtMs?.let { it <= now } == true) owner = null
    }
}
