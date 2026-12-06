package com.offlinegemma.explainer.visual.simulation

import kotlin.math.PI

/**
 * How the electrons of an atom sit in its shells (K, L, M, N), for a simplified Bohr-style picture.
 *
 * Shell capacity (2n²) is NOT the filling order. Electrons fill sub-shells in the Madelung order
 * (lowest n + l first, then lowest n): 1s 2s 2p 3s 3p 4s 3d 4p … That is why calcium is 2, 8, 8, 2 and
 * not 2, 8, 10: the 4s sub-shell fills before 3d. The per-shell counts are the sums over each n.
 * The rule has real exceptions from chromium (24) on, so only 1..[MAX_Z] is offered.
 */
object ElectronArrangement {
  const val MAX_Z = 20

  private val ORDER = listOf(1 to 0, 2 to 0, 2 to 1, 3 to 0, 3 to 1, 4 to 0, 3 to 2, 4 to 1, 5 to 0)

  /** Electrons per shell, K first. Only for 1..[MAX_Z]. */
  fun shells(z: Int): List<Int> {
    require(z in 1..MAX_Z) { "atomic number $z is outside 1..$MAX_Z" }
    var left = z
    val perShell = IntArray(5)
    for ((n, l) in ORDER) {
      if (left == 0) break
      val take = minOf(left, 2 * (2 * l + 1))
      perShell[n - 1] += take
      left -= take
    }
    return perShell.toList().dropLastWhile { it == 0 }
  }

  /** The school-level examples the textbook shows, checked against [shells] by the tests. */
  val VERIFIED = mapOf(6 to listOf(2, 4), 8 to listOf(2, 6), 11 to listOf(2, 8, 1), 12 to listOf(2, 8, 2), 17 to listOf(2, 8, 7), 20 to listOf(2, 8, 8, 2))

  val SHELL_NAMES = listOf("K", "L", "M", "N", "O")

  data class Element(val z: Int, val symbol: String, val bn: String, val neutrons: Int)

  /** Elements 1..20 with the neutron count of their most common isotope. */
  val ELEMENTS = listOf(
    Element(1, "H", "হাইড্রোজেন", 0), Element(2, "He", "হিলিয়াম", 2), Element(3, "Li", "লিথিয়াম", 4),
    Element(4, "Be", "বেরিলিয়াম", 5), Element(5, "B", "বোরন", 6), Element(6, "C", "কার্বন", 6),
    Element(7, "N", "নাইট্রোজেন", 7), Element(8, "O", "অক্সিজেন", 8), Element(9, "F", "ফ্লোরিন", 10),
    Element(10, "Ne", "নিয়ন", 10), Element(11, "Na", "সোডিয়াম", 12), Element(12, "Mg", "ম্যাগনেসিয়াম", 12),
    Element(13, "Al", "অ্যালুমিনিয়াম", 14), Element(14, "Si", "সিলিকন", 14), Element(15, "P", "ফসফরাস", 16),
    Element(16, "S", "সালফার", 16), Element(17, "Cl", "ক্লোরিন", 18), Element(18, "Ar", "আর্গন", 22),
    Element(19, "K", "পটাশিয়াম", 20), Element(20, "Ca", "ক্যালসিয়াম", 20),
  )

  fun element(z: Int) = ELEMENTS.firstOrNull { it.z == z }
  fun bySymbol(symbol: String) = ELEMENTS.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
}

/** Electrons going round their shells; the student picks the element. */
class ElectronShellSimulation : Simulation {
  override val type = TYPE
  override var paused = true
    private set

  private var startZ = 11
  private var z = 11
  private var speed = 1.0
  private var time = 0.0
  private var phases = DoubleArray(0)

  override fun initialize(config: SimulationConfig) {
    if (config.type != TYPE) throw SimulationException("not an electron-shell config: ${config.type}")
    val preset = config.preset?.let { SimulationPresets.get(it) ?: throw SimulationException("unknown preset $it") }
    val p = (preset?.params.orEmpty()) + config.params
    startZ = (p["atomic_number"] ?: 11.0).toInt()
    speed = p["speed"] ?: 1.0
    z = startZ
    restart()
  }

  private fun restart() {
    phases = DoubleArray(ElectronArrangement.shells(z).size)
    time = 0.0
    paused = true
  }

  override fun update(dt: Double) {
    if (paused || dt <= 0.0) return
    val step = dt.coerceAtMost(0.1)
    // Outer shells go round more slowly; only the look, not a physical speed.
    for (i in phases.indices) phases[i] = (phases[i] + step * speed * 1.4 / (i + 1)) % (2 * PI)
    time += step
  }

  override fun dispatch(event: SimulationEvent) {
    when (event) {
      SimulationEvent.Play -> resume()
      SimulationEvent.Pause -> pause()
      SimulationEvent.Reset -> reset()
      is SimulationEvent.SetParam -> {
        val spec = PARAMS.firstOrNull { it.name == event.name } ?: throw SimulationException("electron shells: unknown parameter '${event.name}'")
        if (event.value.isNaN() || event.value < spec.min || event.value > spec.max) {
          throw SimulationException("electron shells: ${event.name} = ${event.value} is outside ${spec.min}..${spec.max}")
        }
        when (event.name) {
          "atomic_number" -> { val was = paused; z = event.value.toInt(); restart(); paused = was }
          "speed" -> speed = event.value
        }
      }
    }
  }

  override fun snapshot(): ElectronShellState {
    val e = ElectronArrangement.element(z)!!
    return ElectronShellState(time, paused, e, ElectronArrangement.shells(z), phases.copyOf())
  }

  override fun param(name: String): Double? = when (name) {
    "atomic_number" -> z.toDouble()
    "speed" -> speed
    else -> null
  }

  override fun pause() { paused = true }
  override fun resume() { paused = false }
  override fun reset() { z = startZ; restart() }

  companion object {
    const val TYPE = "electron_shells"
    val PARAMS = listOf(
      ParamSpec("atomic_number", 1.0, ElectronArrangement.MAX_Z.toDouble(), 11.0),
      ParamSpec("speed", 0.0, 3.0, 1.0),
    )
  }
}

class ElectronShellState(
  override val time: Double,
  override val paused: Boolean,
  val element: ElectronArrangement.Element,
  /** Electrons per shell, K first. */
  val shells: List<Int>,
  /** Rotation of each shell's electrons, radians. */
  val phases: DoubleArray,
) : SimulationState
