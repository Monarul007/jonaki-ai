package com.offlinegemma.explainer.lesson

import kotlin.math.E
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A small, safe arithmetic formula the model writes for a TRY line ("F / m", "0.5 * m * v^2",
 * "P * V / (n * R)"). It is parsed by the app and only ever evaluated as arithmetic: numbers, named
 * values, + − × ÷ ^, brackets, and a few functions. Nothing in it can run code, read data or loop.
 */
sealed interface Formula {
  fun eval(env: Map<String, Double>): Double
  /** Every named value the formula reads. */
  val names: Set<String>

  data class Num(val v: Double) : Formula {
    override fun eval(env: Map<String, Double>) = v
    override val names get() = emptySet<String>()
  }

  data class Name(val name: String) : Formula {
    override fun eval(env: Map<String, Double>) = env[name] ?: CONSTANTS[name] ?: Double.NaN
    override val names get() = if (name in CONSTANTS) emptySet() else setOf(name)
  }

  data class Neg(val a: Formula) : Formula {
    override fun eval(env: Map<String, Double>) = -a.eval(env)
    override val names get() = a.names
  }

  data class Op(val op: Char, val a: Formula, val b: Formula) : Formula {
    override fun eval(env: Map<String, Double>): Double {
      val x = a.eval(env); val y = b.eval(env)
      return when (op) {
        '+' -> x + y
        '-' -> x - y
        '*' -> x * y
        '/' -> if (y == 0.0) Double.NaN else x / y
        '^' -> x.pow(y)
        else -> Double.NaN
      }
    }
    override val names get() = a.names + b.names
  }

  data class Call(val fn: String, val arg: Formula) : Formula {
    override fun eval(env: Map<String, Double>): Double {
      val x = arg.eval(env)
      return when (fn) {
        "sqrt" -> if (x < 0) Double.NaN else sqrt(x)
        "sin" -> sin(Math.toRadians(x))
        "cos" -> cos(Math.toRadians(x))
        "tan" -> tan(Math.toRadians(x))
        "log" -> if (x <= 0) Double.NaN else log10(x)
        "ln" -> if (x <= 0) Double.NaN else ln(x)
        "exp" -> exp(x)
        "abs" -> abs(x)
        else -> Double.NaN
      }
    }
    override val names get() = arg.names
  }

  companion object {
    /** Angles in sin/cos/tan are in degrees, as school books write them. */
    val FUNCTIONS = setOf("sqrt", "sin", "cos", "tan", "log", "ln", "exp", "abs")
    val CONSTANTS = mapOf("pi" to PI, "π" to PI, "e" to E)
    private const val MAX_LENGTH = 160
    private const val MAX_DEPTH = 24

    /** The formula, or null when it is not plain arithmetic. Accepts ×, ÷, ·, −, √ and Bengali digits. */
    fun parse(text: String): Formula? {
      val s = LessonText.digits(text)
        .replace('×', '*').replace('·', '*').replace('÷', '/').replace('−', '-').replace('–', '-')
        .replace("**", "^").replace("√", "sqrt")
        .trim()
      if (s.isEmpty() || s.length > MAX_LENGTH) return null
      return try {
        val p = Parser(s)
        val f = p.sum(0)
        p.skip()
        if (p.i != s.length) null else f
      } catch (_: IllegalArgumentException) {
        null
      }
    }

    private class Parser(val s: String) {
      var i = 0

      fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
      fun peek(): Char? { skip(); return s.getOrNull(i) }
      fun fail(): Nothing = throw IllegalArgumentException("bad formula")

      fun sum(d: Int): Formula {
        if (d > MAX_DEPTH) fail()
        var a = product(d)
        while (true) {
          val c = peek()
          if (c == '+' || c == '-') { i++; a = Op(c, a, product(d)) } else return a
        }
      }

      fun product(d: Int): Formula {
        var a = power(d)
        while (true) {
          val c = peek()
          when {
            c == '*' || c == '/' -> { i++; a = Op(c, a, power(d)) }
            // "2m", "2(a+b)", "m v": a value right after a value is multiplied, as in books.
            c != null && (c == '(' || c.isLetter() || c == 'π') -> a = Op('*', a, power(d))
            else -> return a
          }
        }
      }

      fun power(d: Int): Formula {
        val base = unary(d)
        if (peek() == '^') { i++; return Op('^', base, power(d + 1)) }
        return base
      }

      fun unary(d: Int): Formula {
        if (peek() == '-') { i++; return Neg(unary(d + 1)) }
        if (peek() == '+') { i++; return unary(d + 1) }
        return atom(d)
      }

      fun atom(d: Int): Formula {
        val c = peek() ?: fail()
        if (c == '(') {
          i++
          val f = sum(d + 1)
          if (peek() != ')') fail()
          i++
          return f
        }
        if (c.isDigit() || c == '.') {
          val start = i
          while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
          // 6.02e23, 1.6E-19
          if (i < s.length && (s[i] == 'e' || s[i] == 'E') && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-' || s[i + 1] == '+')) {
            val save = i
            i++
            if (s[i] == '-' || s[i] == '+') i++
            if (i < s.length && s[i].isDigit()) { while (i < s.length && s[i].isDigit()) i++ } else i = save
          }
          return Num(s.substring(start, i).toDoubleOrNull() ?: fail())
        }
        if (c.isLetter() || c == 'π') {
          val start = i
          while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == 'π' || s[i] == '্' || Character.getType(s[i]) == Character.NON_SPACING_MARK.toInt() || Character.getType(s[i]) == Character.COMBINING_SPACING_MARK.toInt())) i++
          val name = s.substring(start, i).trim('_')
          if (name.isEmpty()) fail()
          if (name.lowercase() in FUNCTIONS) {
            if (peek() == '(') { i++; val a = sum(d + 1); if (peek() != ')') fail(); i++; return Call(name.lowercase(), a) }
            return Call(name.lowercase(), power(d + 1))
          }
          return Name(name)
        }
        fail()
      }
    }
  }
}
