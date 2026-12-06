package com.offlinegemma.explainer.visual.simulation

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Diffusion of a dissolved substance (such as KMnO₄) through still water, as a random walk.
 *
 * The model, stated plainly because it is an EDUCATIONAL APPROXIMATION, not a measurement:
 * - Each particle takes independent Gaussian steps (Brownian motion): over a time dt its position moves
 *   by sqrt(2·D·dt)·N(0,1) on each axis. Walls reflect particles, so none ever leaves the container.
 * - How D changes with temperature follows the Stokes–Einstein relation D ∝ T/η(T), with the viscosity
 *   of water η(T) from the Vogel equation η = A·10^(B/(T−C)), A = 2.414e−5 Pa·s, B = 247.8 K, C = 140 K.
 *   So hot water (353 K) spreads the colour about 3× faster than room-temperature water (298 K), and cold
 *   water (283 K) about 1.5× slower — the real ratios for water.
 * - The absolute speed is NOT real: real KMnO₄ (D ≈ 1.6×10⁻⁹ m²/s) takes hours to cross a beaker. The
 *   container is a unit square and [BASE_D] is chosen so that room-temperature water mixes in roughly
 *   forty seconds of lesson time (cold water about a minute, hot water about 15 seconds), slow
 *   enough to watch the difference. The screen says this is sped up.
 *
 * Temperature is kept in kelvin; the screen converts to °C only to show it.
 */
class DiffusionSimulation : Simulation {

  override val type = TYPE
  override var paused = true
    private set

  private lateinit var config: SimulationConfig
  private var rnd = Random(0)
  private var xs = FloatArray(0)
  private var ys = FloatArray(0)
  private var time = 0.0
  private var temperatureK = ROOM_K
  private var timeScale = 1.0
  private var distribution = "bottom"
  private var smoothMixing = 0.0

  override fun initialize(config: SimulationConfig) {
    if (config.type != TYPE) throw SimulationException("not a diffusion config: ${config.type}")
    val preset = config.preset?.let { SimulationPresets.get(it) ?: throw SimulationException("unknown preset $it") }
    if (preset != null && preset.type != TYPE) throw SimulationException("preset ${preset.id} is not a diffusion preset")
    val merged = (preset?.params.orEmpty()) + config.params
    this.config = config.copy(params = merged)
    temperatureK = merged["temperature_k"] ?: ROOM_K
    timeScale = merged["time_scale"] ?: 1.0
    distribution = when ((merged["start"] ?: 0.0).toInt()) { 1 -> "top"; 2 -> "center"; else -> "bottom" }
    seedState()
  }

  private fun seedState() {
    val n = config.maxParticles.coerceIn(1, MAX_PARTICLES)
    rnd = Random(config.seed)
    xs = FloatArray(n); ys = FloatArray(n)
    val cy = when (distribution) { "top" -> 0.10; "center" -> 0.5; else -> 0.90 }
    for (i in 0 until n) {
      xs[i] = reflect(0.5 + rnd.nextGaussian() * 0.05).toFloat()
      ys[i] = reflect(cy + rnd.nextGaussian() * 0.035).toFloat()
    }
    smoothMixing = rawMixing()
    time = 0.0
    paused = true
  }

  /** Diffusion coefficient in container units² per second of lesson time. */
  val diffusivity: Double get() = BASE_D * relativeRate(temperatureK) * timeScale

  override fun update(dt: Double) {
    if (paused || dt <= 0.0) return
    val step = dt.coerceAtMost(MAX_DT)
    val d = diffusivity
    // Keep every sub-step's spread small, so a particle never jumps across the container.
    val sd = sqrt(2.0 * d * step)
    val sub = ceil(sd / MAX_SUBSTEP_SD).toInt().coerceAtLeast(1)
    val subSd = sqrt(2.0 * d * step / sub)
    repeat(sub) {
      for (i in xs.indices) {
        xs[i] = reflect(xs[i] + rnd.nextGaussian() * subSd).toFloat()
        ys[i] = reflect(ys[i] + rnd.nextGaussian() * subSd).toFloat()
      }
    }
    time += step
    smoothMixing += (rawMixing() - smoothMixing) * (1.0 - exp(-step / MIX_SMOOTHING_S))
  }

  private fun bandCounts(): IntArray {
    val bands = IntArray(BANDS)
    for (y in ys) bands[(y * BANDS).toInt().coerceIn(0, BANDS - 1)]++
    return bands
  }

  private fun rawMixing(): Double = mixing(bandCounts(), ys.size)

  override fun dispatch(event: SimulationEvent) {
    when (event) {
      SimulationEvent.Play -> resume()
      SimulationEvent.Pause -> pause()
      SimulationEvent.Reset -> reset()
      is SimulationEvent.SetParam -> {
        val spec = PARAMS.firstOrNull { it.name == event.name } ?: throw SimulationException("diffusion: unknown parameter '${event.name}'")
        if (event.value.isNaN() || event.value < spec.min || event.value > spec.max) {
          throw SimulationException("diffusion: ${event.name} = ${event.value} is outside ${spec.min}..${spec.max}")
        }
        when (event.name) {
          "temperature_k" -> temperatureK = event.value
          "time_scale" -> timeScale = event.value
          "start" -> { distribution = when (event.value.toInt()) { 1 -> "top"; 2 -> "center"; else -> "bottom" }; seedState() }
        }
      }
    }
  }

  override fun snapshot(): DiffusionState {
    return DiffusionState(time, paused, xs.copyOf(), ys.copyOf(), bandCounts(), smoothMixing.coerceIn(0.0, 1.0), temperatureK, relativeRate(temperatureK))
  }

  override fun param(name: String): Double? = when (name) {
    "temperature_k" -> temperatureK
    "time_scale" -> timeScale
    "start" -> when (distribution) { "top" -> 1.0; "center" -> 2.0; else -> 0.0 }
    else -> null
  }

  override fun pause() { paused = true }
  override fun resume() { paused = false }

  override fun reset() {
    val t = temperatureK; val s = timeScale
    seedState()
    temperatureK = t; timeScale = s
  }

  companion object {
    const val TYPE = "diffusion"
    const val ROOM_K = 298.15
    /** Container units² per second at room temperature: mixes in about 40 seconds (sped up). */
    const val BASE_D = 0.002
    /** How quickly the shown mixing number follows the dots, in seconds (smooths out random wobble). */
    private const val MIX_SMOOTHING_S = 1.0
    const val MAX_PARTICLES = 400
    const val BANDS = 5
    private const val MAX_DT = 0.1
    private const val MAX_SUBSTEP_SD = 0.02

    val PARAMS = listOf(
      ParamSpec("temperature_k", 273.15, 373.15, ROOM_K, "K"),
      ParamSpec("time_scale", 0.25, 4.0, 1.0),
      // 0 = drop at the bottom, 1 = at the top, 2 = in the middle
      ParamSpec("start", 0.0, 2.0, 0.0),
    )

    /** Viscosity of liquid water, Pa·s (Vogel equation; good to a few % between 0 °C and 100 °C). */
    fun waterViscosity(k: Double): Double = 2.414e-5 * 10.0.pow(247.8 / (k - 140.0))

    /** D(T) / D(298.15 K) from Stokes–Einstein: (T/η(T)) / (298.15/η(298.15)). */
    fun relativeRate(k: Double): Double = (k / ROOM_K) * (waterViscosity(ROOM_K) / waterViscosity(k))

    /**
     * 0 = everything in one band, 1 = spread evenly over all bands. Even perfectly mixed dots never sit
     * exactly evenly: with few dots, chance alone leaves the bands uneven. That expected unevenness
     * (binomial counts: sqrt(n·p·(1−p))·sqrt(2/π) per band) is taken off first, so well-mixed reads near 1
     * with 30 dots as well as with 250.
     */
    fun mixing(bands: IntArray, n: Int): Double {
      if (n == 0 || bands.isEmpty()) return 0.0
      val k = bands.size
      val p = 1.0 / k
      val even = n * p
      val off = bands.sumOf { abs(it - even) }
      val worst = 2.0 * n * (1.0 - p)
      val chance = k * sqrt(n * p * (1.0 - p)) * sqrt(2.0 / PI)
      if (worst <= chance) return 1.0
      return (1.0 - (off - chance).coerceAtLeast(0.0) / (worst - chance)).coerceIn(0.0, 1.0)
    }

    private fun reflect(v: Double): Double {
      var x = v
      // A step is far smaller than the box, but reflect twice to be safe, then clamp.
      if (x < 0) x = -x
      if (x > 1) x = 2 - x
      if (x < 0) x = -x
      return x.coerceIn(0.0, 1.0)
    }
  }
}

/** One frame of a diffusion: particle positions in the unit container (y = 0 is the water's surface). */
class DiffusionState(
  override val time: Double,
  override val paused: Boolean,
  val xs: FloatArray,
  val ys: FloatArray,
  /** How many particles are in each horizontal layer, top to bottom. */
  val bands: IntArray,
  /** 0..1, how evenly the colour has spread. */
  val mixing: Double,
  val temperatureK: Double,
  /** Speed of spreading compared with 25 °C water. */
  val relativeRate: Double,
) : SimulationState
