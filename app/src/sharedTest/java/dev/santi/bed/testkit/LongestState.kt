package dev.santi.bed.testkit

import bed.core.MassageStatus
import dev.santi.bed.MassageView

/**
 * The massage state with the most text on screen, for every fit / cut / split check (AC-35, AC-51): massage on,
 * timer at 30 min (Temporizador then shows "quedan 30 min" AND "otro toque: apagar"), highest levels and mode.
 * Hub v0.1.59: the fit tests used the 10 min timer, so the third Temporizador line was never on screen and its cut
 * at font 0.9 went unseen. Fit tests use this, not their own state.
 */
val LONGEST_MASSAGE = MassageView(MassageStatus(on = true, timerMin = 30, head = 3, foot = 3, remainingSec = 1799, mode = 3), fromBed = true)
