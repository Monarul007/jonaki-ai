package com.offlinegemma.explainer.visual.simulation

import com.offlinegemma.explainer.lesson.Arrangement
import java.util.Random
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The particle model behind a PARTICLES line, for any lesson about how particles sit and move:
 * - PACKED: each particle has its own place in a grid and only shakes around it.
 * - LOOSE: particles stay close together in the lower part of the box but slide past each other.
 * - FREE: particles fly in straight lines and bounce off the walls, far apart.
 * - MIX: two kinds start on opposite sides and wander randomly until they are mixed.
 * Speed scales every motion (0 = still). Switching arrangement moves the particles smoothly. Positions
 * are in a unit box (x right, y down). Seeded, so the same lesson always starts the same way.
 */
class ParticleBox(val count: Int, private val seed: Long = 7L) {
  val xs = FloatArray(count)
  val ys = FloatArray(count)
  private val vx = FloatArray(count)
  private val vy = FloatArray(count)
  private val homeX = FloatArray(count)
  private val homeY = FloatArray(count)
  private var rnd = Random(seed)
  var arrangement = Arrangement.PACKED; private set
  var speed = 1.0
  var time = 0.0; private set

  init { reset(Arrangement.PACKED) }

  /** Kind of each particle: 0 or 1 (only MIX uses two kinds). */
  fun kind(i: Int): Int = if (arrangement == Arrangement.MIX && i % 2 == 1) 1 else 0

  fun reset(a: Arrangement) {
    rnd = Random(seed)
    arrangement = a
    time = 0.0
    lattice()
    for (i in 0 until count) {
      val ang = rnd.nextDouble() * 2 * Math.PI
      vx[i] = (cos(ang) * FLY).toFloat(); vy[i] = (sin(ang) * FLY).toFloat()
      when (a) {
        Arrangement.PACKED -> { xs[i] = homeX[i]; ys[i] = homeY[i] }
        Arrangement.LOOSE -> { xs[i] = homeX[i]; ys[i] = homeY[i] }
        Arrangement.FREE -> { xs[i] = R + rnd.nextFloat() * (1 - 2 * R); ys[i] = R + rnd.nextFloat() * (1 - 2 * R) }
        Arrangement.MIX -> {
          // kind 0 on the left, kind 1 on the right
          val left = i % 2 == 0
          xs[i] = (if (left) R + rnd.nextFloat() * 0.28f else 1 - R - rnd.nextFloat() * 0.28f)
          ys[i] = R + rnd.nextFloat() * (1 - 2 * R)
        }
      }
    }
  }

  /** Change arrangement without jumping: particles move to where the new arrangement puts them. */
  fun switchTo(a: Arrangement) {
    if (a == Arrangement.MIX || arrangement == Arrangement.MIX) { reset(a); return }
    arrangement = a
  }

  private fun lattice() {
    val cols = ceil(sqrt(count * 1.6)).toInt().coerceAtLeast(1)
    val rows = ceil(count / cols.toDouble()).toInt()
    val gap = (1f - 2 * R) / cols
    for (i in 0 until count) {
      val c = i % cols; val r = i / cols
      homeX[i] = R + gap * (c + 0.5f)
      homeY[i] = 1f - R - gap * (rows - 1 - r + 0.5f) * 0.95f
    }
  }

  fun update(dtIn: Double) {
    val dt = dtIn.coerceIn(0.0, 0.1).toFloat()
    if (dt == 0f) return
    time += dt
    val s = speed.toFloat()
    for (i in 0 until count) {
      when (arrangement) {
        Arrangement.PACKED -> {
          // pulled back to its own place, shaking around it
          xs[i] += (homeX[i] - xs[i]) * (dt * 8f).coerceAtMost(1f) + gauss() * SHAKE * s
          ys[i] += (homeY[i] - ys[i]) * (dt * 8f).coerceAtMost(1f) + gauss() * SHAKE * s
        }
        Arrangement.LOOSE -> {
          val sd = sqrt(2 * SLIDE * s * dt)
          xs[i] += gauss() * sd
          ys[i] += gauss() * sd
          // stays in the lower part, as a liquid fills the bottom of its container
          if (ys[i] < LIQUID_TOP) ys[i] += (LIQUID_TOP - ys[i]) * (dt * 6f).coerceAtMost(1f)
        }
        Arrangement.FREE -> {
          xs[i] += vx[i] * s * dt
          ys[i] += vy[i] * s * dt
          if (xs[i] < R || xs[i] > 1 - R) vx[i] = -vx[i]
          if (ys[i] < R || ys[i] > 1 - R) vy[i] = -vy[i]
        }
        Arrangement.MIX -> {
          val sd = sqrt(2 * WANDER * s * dt)
          xs[i] += gauss() * sd
          ys[i] += gauss() * sd
        }
      }
      xs[i] = reflect(xs[i]); ys[i] = reflect(ys[i])
    }
  }

  /** How mixed the two kinds are, 0 (apart) to 1 (even), from how many of each sit in each half. */
  fun mixing(): Double {
    if (arrangement != Arrangement.MIX || count < 2) return 0.0
    var leftA = 0; var a = 0; var leftB = 0; var b = 0
    for (i in 0 until count) {
      if (kind(i) == 0) { a++; if (xs[i] < 0.5f) leftA++ } else { b++; if (xs[i] < 0.5f) leftB++ }
    }
    val fa = leftA / a.toDouble(); val fb = leftB / b.toDouble()
    return (1.0 - kotlin.math.abs(fa - fb)).coerceIn(0.0, 1.0)
  }

  private fun gauss() = rnd.nextGaussian().toFloat()

  private fun reflect(v: Float): Float {
    var x = v
    if (x < R) x = 2 * R - x
    if (x > 1 - R) x = 2 * (1 - R) - x
    return x.coerceIn(R, 1 - R)
  }

  companion object {
    /** Particle radius in box units: nothing is drawn across the wall. */
    const val R = 0.03f
    private const val LIQUID_TOP = 0.4f
    private const val SHAKE = 0.0035f
    private const val SLIDE = 0.004f
    private const val FLY = 0.35f
    private const val WANDER = 0.006f
  }
}
