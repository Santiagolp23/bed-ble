package bed.core

/**
 * A simulated CB2442 control box (spec 006), built only from evidence: frames from
 * docs/okin-cb2442-codes.md, status replies in the 17-byte format of docs/captures/status-format.md.
 * Used by the "sim" app flavor so the app can be explored and tested on the phone without the real bed.
 *
 * - Motors (0..100, [FULL_TRAVEL_MS] end to end) move only while their frames keep arriving; they stop
 *   [DEADMAN_MS] after the last frame, or at once on STOP ("no key pressed"). Spec 013: any frame with only motor
 *   bits ([MotorBits]) is the full key state: each motor whose bit is set moves, a motor whose bit is absent (or with
 *   both of its bits set) stops at once. Raw positions use the measured range (head 0..3948, foot 12..2195; spec 015).
 * - Presets travel to a target; any key press stops them (PARAR's massage-off key stopped a preset half-way on
 *   the real bed, Q1); a plain STOP does not (the official app sends STOP 105 ms after every preset).
 * - Massage: the state machine seen in the capture; replies to `00b0` after [replyLatencyMs].
 * Thread-safe (synchronized): the app drives it on the BLE thread, on-device tests read it from theirs.
 * Positions are computed up to the moment they are read.
 */
class FakeBed(
    private val scheduler: Scheduler,
    private val replyLatencyMs: Long = 200,
    private val log: (String) -> Unit = {},
    private val notify: (ByteArray) -> Unit = {},
) {
    data class Frame(val t: Long, val name: String, val hex: String)

    /** A status reply as sent, with its time (tests compare the screen with what the bed said, spec 011 AC-45). */
    class Reply(val t: Long, val bytes: ByteArray)

    private enum class Motor { HEAD, FOOT, TILT }

    private val byHex = BedCommand.entries.associateBy { it.hex.lowercase() }
    private val received = mutableListOf<Frame>()
    private val sentReplies = mutableListOf<Reply>()
    private val pos = mutableMapOf(Motor.HEAD to 0.0, Motor.FOOT to 0.0, Motor.TILT to 0.0)
    private val driveUntil = mutableMapOf<Motor, Long>() // motor -> time its last frame stops counting
    private val driveDir = mutableMapOf<Motor, Int>()
    private var preset: BedCommand? = null
    private var lastTick = 0L
    private var started = false

    private var left = 0
    private var headMem = 0
    private var footMem = 1 // first ON from cold: head 0, foot 1 (capture)

    val frames: List<Frame> @Synchronized get() = received.toList()
    val replies: List<Reply> @Synchronized get() = sentReplies.toList()
    val head: Double get() = position(Motor.HEAD)
    val foot: Double get() = position(Motor.FOOT)
    val tilt: Double get() = position(Motor.TILT)
    val massageOn: Boolean @Synchronized get() = left > 0
    val secondsLeft: Int @Synchronized get() = left
    @Volatile var mode: Int = 1
        private set
    @Volatile var headLevel: Int = 0
        private set
    @Volatile var footLevel: Int = 0
        private set
    @Volatile var light: Boolean = false
        private set

    /** Positions in the bed's raw units, exactly as the next status reply will carry them. */
    val rawPositions: BedPositions
        @Synchronized get() {
            advance(scheduler.now())
            return BedPositions(rawHead(), rawFoot())
        }

    @Synchronized
    private fun position(m: Motor): Double {
        advance(scheduler.now())
        return pos.getValue(m)
    }

    /** Starts the 50 ms motion tick and the 1 s massage countdown. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        lastTick = scheduler.now()
        tick()
        countdown()
    }

    @Synchronized
    fun receive(frame: ByteArray) {
        val hex = frame.toHexString()
        val cmd = byHex[hex]
        val bits = MotorBits.bits(frame)
        val name = cmd?.name ?: bits?.let(MotorBits::name) ?: when (hex) {
            Frames.ALL_MASSAGE_OFF -> "ALL_MASSAGE_OFF"
            Frames.STATUS_QUERY -> "STATUS_QUERY"
            else -> "UNKNOWN"
        }
        val now = scheduler.now()
        received += Frame(now, name, hex)
        advance(now)
        // Any key press stops a moving preset; a plain STOP ("no key") and status queries do not (real bed, Q1).
        if (hex != Frames.STATUS_QUERY && bits != 0 && cmd !in PRESET_TARGETS) preset = null
        when {
            bits != null -> drive(bits, now)
            cmd != null -> apply(cmd, now)
            hex == Frames.ALL_MASSAGE_OFF -> massageOff()
            hex == Frames.STATUS_QUERY -> scheduler.schedule(replyLatencyMs) { notify(reply()) }
        }
        log("rx $name $hex | ${state()}")
    }

    private fun apply(cmd: BedCommand, now: Long) {
        if (cmd.kind == Kind.ONESHOT) oneshot(cmd) else drive(MotorBits.bits(cmd.frame) ?: 0, now)
    }

    /** A motor (or STOP) frame: the full key state. Set bit = drive that way; absent or both bits = stop now. */
    private fun drive(bits: Int, now: Long) {
        for ((m, upBit, downBit) in MOTOR_BITS) {
            val up = bits and upBit != 0
            val down = bits and downBit != 0
            if (up == down) {
                driveUntil.remove(m)
            } else {
                driveUntil[m] = now + DEADMAN_MS
                driveDir[m] = if (up) 1 else -1
            }
        }
    }

    private fun oneshot(cmd: BedCommand) {
        if (cmd in PRESET_TARGETS) {
            preset = if (preset == cmd) null else cmd // the same preset again stops it
            driveUntil.clear()
            return
        }
        val on = massageOn
        when (cmd) {
            BedCommand.LIGHT -> light = !light
            BedCommand.MASSAGE_TOGGLE -> if (on) massageOff() else {
                left = TEN_MIN
                headLevel = headMem
                footLevel = footMem
            }
            BedCommand.MASSAGE_TIMER -> if (on) when {
                left <= 600 -> left = TWENTY_MIN
                left <= 1200 -> left = THIRTY_MIN
                else -> massageOff()
            }
            BedCommand.MASSAGE_HEAD_UP -> if (on) headLevel = up(headLevel) else startWith(head = 1, foot = 0)
            BedCommand.MASSAGE_FOOT_UP -> if (on) footLevel = up(footLevel) else startWith(head = 0, foot = 1)
            BedCommand.MASSAGE_HEAD_DOWN -> if (on) headLevel = down(headLevel)
            BedCommand.MASSAGE_FOOT_DOWN -> if (on) footLevel = down(footLevel)
            BedCommand.MASSAGE_MODE_NEXT -> mode = mode % MODES + 1
            BedCommand.MASSAGE_MODE_PREV -> mode = (mode + MODES - 2) % MODES + 1
            else -> Unit
        }
    }

    private fun startWith(head: Int, foot: Int) {
        left = TEN_MIN
        headLevel = head
        footLevel = foot
    }

    private fun massageOff() {
        if (massageOn) {
            headMem = headLevel
            footMem = footLevel
        }
        left = 0
        headLevel = 0
        footLevel = 0
    }

    private fun up(level: Int) = LEVELS.firstOrNull { it > level } ?: LEVELS.last()
    private fun down(level: Int) = LEVELS.lastOrNull { it < level } ?: 0

    private fun tick() {
        synchronized(this) { advance(scheduler.now()) }
        scheduler.schedule(TICK_MS) { tick() }
    }

    private fun countdown() {
        scheduler.schedule(1_000) {
            synchronized(this) { countdownStep() }
            countdown()
        }
    }

    private fun countdownStep() {
        if (left > 0) {
            left--
            if (left == 0) massageOff()
        }
    }

    /** Moves motors and presets from the last tick to [now]. */
    private fun advance(now: Long) {
        val from = lastTick
        if (now <= from) return
        lastTick = now
        for (m in Motor.entries) {
            val until = driveUntil[m] ?: continue
            val dt = minOf(now, until) - from
            if (dt > 0) move(m, driveDir.getValue(m) * dt * SPEED)
            if (now >= until) driveUntil.remove(m)
        }
        val p = preset ?: return
        var moving = false
        for ((m, target) in PRESET_TARGETS.getValue(p)) {
            val d = target - pos.getValue(m)
            if (kotlin.math.abs(d) < 1e-9) continue
            moving = true
            move(m, d.coerceIn(-(now - from) * SPEED, (now - from) * SPEED))
        }
        if (!moving) preset = null
    }

    private fun move(m: Motor, delta: Double) {
        pos[m] = (pos.getValue(m) + delta).coerceIn(0.0, 100.0)
    }

    @Synchronized
    private fun reply(): ByteArray = statusReply().also { sentReplies += Reply(scheduler.now(), it) }

    /** The 17-byte status reply: header, seconds left, mode, head, foot, constant tail (status-format.md). */
    private fun statusReply(): ByteArray = byteArrayOf(
        0xa5.toByte(), 0x0b, 0x0e, 0x00,
        (left shr 8).toByte(), (left and 0xff).toByte(),
        mode.toByte(), headLevel.toByte(), footLevel.toByte(),
        (rawHead() shr 8).toByte(), (rawHead() and 0xff).toByte(), (rawFoot() shr 8).toByte(), (rawFoot() and 0xff).toByte(),
        0x00, 0x00, 0x00, 0x00,
    )

    // Real units: flat = head 0, foot 12; maxima head 3948, foot 2195 (PositionPercent, spec 015). The sim's
    // 0..100 maps onto that range (spec 013 AC-60), so the screen's percent equals the sim's position.
    private fun rawHead() = Math.round(pos.getValue(Motor.HEAD) * PositionPercent.HEAD_MAX / 100).toInt()
    private fun rawFoot() = PositionPercent.FOOT_FLAT +
        Math.round(pos.getValue(Motor.FOOT) * (PositionPercent.FOOT_MAX - PositionPercent.FOOT_FLAT) / 100).toInt()

    private fun state() = "head=%.1f foot=%.1f tilt=%.1f preset=%s massage left=%d mode=%d h=%d f=%d light=%s".format(
        head, foot, tilt, preset?.name ?: "-", left, mode, headLevel, footLevel, light,
    )

    private fun ByteArray.toHexString() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        const val FULL_TRAVEL_MS = 25_000L
        const val DEADMAN_MS = 320L
        const val TICK_MS = 50L
        private const val SPEED = 100.0 / FULL_TRAVEL_MS
        private const val TEN_MIN = 599
        private const val TWENTY_MIN = 1199
        private const val THIRTY_MIN = 1799
        private const val MODES = 4 // owner, v0.1.34: 4 modes, wraps 4 -> 1
        private val LEVELS = listOf(0, 1, 3) // seen on the bed (spec 006 A-19)
        private val MOTOR_BITS = listOf(Triple(Motor.HEAD, 0x01, 0x02), Triple(Motor.FOOT, 0x04, 0x08), Triple(Motor.TILT, 0x10, 0x20))

        /** Made-up preset positions (spec 006 A-20); only the motion rules matter for testing. */
        private val PRESET_TARGETS: Map<BedCommand, Map<Motor, Double>> = mapOf(
            BedCommand.FLAT to mapOf(Motor.HEAD to 0.0, Motor.FOOT to 0.0, Motor.TILT to 0.0),
            BedCommand.ZERO_G to mapOf(Motor.HEAD to 30.0, Motor.FOOT to 40.0, Motor.TILT to 0.0),
            BedCommand.LOUNGE to mapOf(Motor.HEAD to 60.0, Motor.FOOT to 10.0, Motor.TILT to 10.0),
            BedCommand.TV_PC to mapOf(Motor.HEAD to 70.0, Motor.FOOT to 0.0, Motor.TILT to 20.0),
            BedCommand.ANTI_SNORE to mapOf(Motor.HEAD to 15.0, Motor.FOOT to 0.0, Motor.TILT to 0.0),
            BedCommand.MEMORY to mapOf(Motor.HEAD to 40.0, Motor.FOOT to 20.0, Motor.TILT to 5.0),
        )
    }
}
