package com.neurochord.bandit

import kotlin.math.sqrt

/**
 * On-device Disjoint LinUCB contextual bandit optimizing for **minimum user frustration**
 * and **minimum horizontal swipes (`swipes_to_accept`)**.
 *
 * Uses O(d^2) Sherman-Morrison incremental inverse updates on a 6-dim context vector:
 * `[normBpm, arousal, valence, normHour, usbDacActive, rollingFrustration]`.
 */
class PersonalNeuroBandit(
    private val dim: Int = 6,
    private val alpha: Double = 0.45,
) {
    private class ArmState(d: Int) {
        // Inverse of A = I + sum(x x^T), initialized to identity
        val aInv = Array(d) { r -> DoubleArray(d) { c -> if (r == c) 1.0 else 0.0 } }
        val b = DoubleArray(d)
        var pulls: Int = 0
    }

    private val arms = LinkedHashMap<String, ArmState>()

    @Synchronized
    fun scoreArm(armId: String, context: DoubleArray): Double {
        val x = normalizeContext(context)
        val arm = arms.getOrPut(armId) { ArmState(dim) }
        val theta = matVec(arm.aInv, arm.b)
        val mean = dot(theta, x)
        val aInvX = matVec(arm.aInv, x)
        val variance = dot(x, aInvX).coerceAtLeast(0.0)
        return mean + alpha * sqrt(variance)
    }

    @Synchronized
    fun rankArms(armIds: List<String>, context: DoubleArray): List<Pair<String, Double>> =
        armIds.map { it to scoreArm(it, context) }.sortedByDescending { it.second }

    /**
     * Updates arm with escalating **frustration penalty** for extra horizontal Play-Next swipes
     * or <15s fast skips so the bandit converges rapidly toward 0-swipe / 1-swipe acceptance.
     */
    @Synchronized
    fun recordOutcome(
        armId: String,
        context: DoubleArray,
        completionRatio: Float,
        swipesToAccept: Int,
        skipLatencyMs: Long? = null,
    ): Double {
        val x = normalizeContext(context)
        val fastSkip = skipLatencyMs != null && skipLatencyMs < 15_000L
        val frustrationPenalty = 0.35 * swipesToAccept.coerceAtLeast(0) + (if (fastSkip) 0.65 else 0.0)
        val reward = (completionRatio.toDouble() - frustrationPenalty).coerceIn(-1.0, 1.0)

        val arm = arms.getOrPut(armId) { ArmState(dim) }
        // Sherman-Morrison rank-1 update: (A + x x^T)^-1 = A^-1 - (A^-1 x x^T A^-1) / (1 + x^T A^-1 x)
        val aInvX = matVec(arm.aInv, x)
        val denom = 1.0 + dot(x, aInvX)
        if (denom > 1e-9) {
            for (r in 0 until dim) {
                for (c in 0 until dim) {
                    arm.aInv[r][c] -= (aInvX[r] * aInvX[c]) / denom
                }
            }
        }
        for (i in 0 until dim) {
            arm.b[i] += reward * x[i]
        }
        arm.pulls++
        return reward
    }

    private fun normalizeContext(ctx: DoubleArray): DoubleArray =
        DoubleArray(dim) { i -> if (i < ctx.size) ctx[i] else 0.0 }

    private fun dot(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    private fun matVec(m: Array<DoubleArray>, v: DoubleArray): DoubleArray =
        DoubleArray(dim) { r ->
            var s = 0.0
            for (c in 0 until dim) s += m[r][c] * v[c]
            s
        }
}
