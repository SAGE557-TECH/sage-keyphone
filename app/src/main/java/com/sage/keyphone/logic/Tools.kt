package com.sage.keyphone.logic

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 工具区的纯逻辑：计算器状态机、单位换算、世界时间、秒表。
 * 不依赖 Compose 与 Android，方便单独跑验证。
 */

// ------------------------------------------------------------------ 计算器

/** 计算器错误显示文案 */
const val CALC_ERROR_TEXT: String = "错误"

/** 计算器单次输入的最大字符数，防止把显示区撑爆 */
private const val CALC_MAX_INPUT = 12

/**
 * 计算器状态机。不可变：每次按键返回新状态，界面只读不算。
 *
 * 交互约定：
 * - 连续按运算符时，若当前没有输入第二个数，则该次按键被忽略（题目要求的“非法输入忽略”）
 * - 等号后结果留在显示区，直接按运算符即以该结果为左操作数
 * - 除零返回「错误」，之后按数字自动重新开始
 */
data class CalcState(
    val expression: String = "",
    val display: String = "",
    val pendingOperator: Char? = null,
    val leftOperand: Double? = null
) {

    val isError: Boolean
        get() = display == CALC_ERROR_TEXT

    /** 刚按完等号：结果是格式化出来的，不是用户正在输入的原始数字 */
    private val justEvaluated: Boolean
        get() = pendingOperator == null && expression.endsWith("=")

    fun digit(digit: Char): CalcState {
        if (!digit.isDigit()) return this
        if (isError) return CalcState().digit(digit)
        // 修：算完 2+3=5 再按 4 以前会得到 54（把结果当成正在输入的数接着拼）。
        // 结果只是展示值，按新数字就应该开始一次全新输入
        if (justEvaluated) return CalcState().digit(digit)
        if (display.length >= CALC_MAX_INPUT) return this
        val base = if (display == "0") "" else display
        return copy(display = base + digit)
    }

    fun dot(): CalcState {
        if (isError) return CalcState().dot()
        if (justEvaluated) return CalcState().dot()
        if (display.contains('.')) return this
        if (display.length >= CALC_MAX_INPUT) return this
        return copy(display = if (display.isEmpty()) "0." else display + ".")
    }

    /** 星号：在 + - × ÷ 之间循环；已有左操作数时先结算中间结果 */
    fun nextOperator(): CalcState {
        if (isError) return CalcState()
        val pending = pendingOperator
        // 修：选了运算符但还没输入第二个数时，再按星号以前直接 return this，
        // 界面上写着「* 换运算符」却只能停在「+」，永远切不到 − × ÷。
        // 正确行为：在 + - × ÷ 之间循环当前运算符
        if (display.isEmpty()) {
            if (pending == null) return this
            val next = OPERATORS[(OPERATORS.indexOf(pending) + 1) % OPERATORS.size]
            return copy(
                expression = "${formatNumber(leftOperand ?: 0.0)} $next",
                pendingOperator = next
            )
        }
        val value = display.toDoubleOrNull() ?: return this
        val next = if (pending == null) {
            OPERATORS.first()
        } else {
            OPERATORS[(OPERATORS.indexOf(pending) + 1) % OPERATORS.size]
        }
        if (pending == null) {
            return copy(
                expression = "${formatNumber(value)} $next",
                display = "",
                pendingOperator = next,
                leftOperand = value
            )
        }
        val partial = calculate(leftOperand ?: 0.0, value, pending) ?: return errorState()
        return copy(
            expression = "${formatNumber(partial)} $next",
            display = "",
            pendingOperator = next,
            leftOperand = partial
        )
    }

    /** 确认键：等号 */
    fun evaluate(): CalcState {
        if (isError) return CalcState()
        val operator = pendingOperator ?: return this
        if (display.isEmpty()) return this
        val right = display.toDoubleOrNull() ?: return this
        val left = leftOperand ?: 0.0
        val result = calculate(left, right, operator) ?: return errorState()
        return CalcState(
            expression = "${formatNumber(left)} $operator ${formatNumber(right)} =",
            display = formatNumber(result)
        )
    }

    fun backspace(): CalcState {
        if (isError) return CalcState()
        if (display.isEmpty()) return this
        // 修：算完后按删除时把「=」的表达式一起清掉，否则只改了结果、表达式还留着
        // 上一条式子，看起来像改了旧题；清掉后删出来的数当作新输入
        return copy(
            display = display.dropLast(1),
            expression = if (justEvaluated) "" else expression
        )
    }

    fun clear(): CalcState = CalcState()

    private fun errorState(): CalcState = CalcState(expression = "", display = CALC_ERROR_TEXT)

    private fun calculate(left: Double, right: Double, operator: Char): Double? = when (operator) {
        '+' -> left + right
        '-' -> left - right
        '×' -> left * right
        '÷' -> if (right == 0.0) null else left / right
        else -> null
    }

    companion object {
        /** 可循环的运算符，顺序即星号的切换顺序 */
        val OPERATORS: List<Char> = listOf('+', '-', '×', '÷')
    }
}

/**
 * 数字格式化：整数去掉小数尾零，小数最多保留 10 位（足够吃掉 Double 的浮点噪声），
 * 例如 0.1 + 0.2 显示 0.3 而不是 0.30000000000000004。
 */
fun formatNumber(value: Double): String {
    if (value.isNaN() || value.isInfinite()) return CALC_ERROR_TEXT
    val text = String.format(Locale.US, "%.10f", value)
    val trimmed = text.trimEnd('0').trimEnd('.')
    return if (trimmed == "-0") "0" else trimmed
}

// ------------------------------------------------------------------ 单位换算

/** 一组换算关系：显示名 + 换算函数 */
data class UnitPair(
    val name: String,
    val convert: (Double) -> Double
)

/** 单位换算表：三类，每类三组 */
object UnitConverter {

    /** 类别名，顺序与界面上下键一致 */
    val categories: List<String> = listOf("长度", "重量", "温度")

    private val table: List<List<UnitPair>> = listOf(
        listOf(
            UnitPair("米 → 厘米") { it * 100 },
            UnitPair("千米 → 米") { it * 1000 },
            UnitPair("英寸 → 厘米") { it * 2.54 }
        ),
        listOf(
            UnitPair("千克 → 克") { it * 1000 },
            UnitPair("磅 → 千克") { it * 0.45359237 },
            UnitPair("盎司 → 克") { it * 28.349523125 }
        ),
        listOf(
            UnitPair("摄氏 → 华氏") { it * 9 / 5 + 32 },
            UnitPair("摄氏 → 开尔文") { it + 273.15 },
            UnitPair("华氏 → 开尔文") { (it - 32) * 5 / 9 + 273.15 }
        )
    )

    fun pairCount(category: Int): Int = table[category.coerceIn(0, table.lastIndex)].size

    fun categoryLabel(category: Int): String = categories[category.coerceIn(0, categories.lastIndex)]

    fun pairLabel(category: Int, pair: Int): String {
        val row = table[category.coerceIn(0, table.lastIndex)]
        return row[pair.coerceIn(0, row.lastIndex)].name
    }

    fun convert(category: Int, pair: Int, input: Double): Double {
        val row = table[category.coerceIn(0, table.lastIndex)]
        return row[pair.coerceIn(0, row.lastIndex)].convert(input)
    }

    /** 结果统一保留两位小数（-0.00 规整成 0.00；NaN/Infinity 不会出现，但兜底不显示 "Infinity"） */
    fun formatResult(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        val text = String.format(Locale.US, "%.2f", value)
        return if (text == "-0.00") "0.00" else text
    }
}

// ------------------------------------------------------------------ 世界时间

/** 单个城市的当地时间 */
data class WorldTime(
    val city: String,
    val time: String,
    val date: String
)

/** 四个城市，覆盖东八区、零时区、西五区，便于看出时差 */
private val WORLD_CITIES: List<Pair<String, String>> = listOf(
    "北京" to "Asia/Shanghai",
    "伦敦" to "Europe/London",
    "纽约" to "America/New_York",
    "东京" to "Asia/Tokyo"
)

/** 用 Calendar + TimeZone 计算四城时间，不引入 java.time，避免 minSdk 24 的 desugaring */
fun worldTimes(nowMillis: Long): List<WorldTime> = WORLD_CITIES.map { (city, zoneId) ->
    val zone = TimeZone.getTimeZone(zoneId)
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault()).apply { timeZone = zone }
    val dateFormat = SimpleDateFormat("MM月dd日", Locale.getDefault()).apply { timeZone = zone }
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = nowMillis }
    val date = Date(calendar.timeInMillis)
    WorldTime(city = city, time = timeFormat.format(date), date = dateFormat.format(date))
}

/** 本机当前时间，世界时间页顶部展示 */
fun localClockText(nowMillis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMillis))

// ------------------------------------------------------------------ 秒表

/** 已计时长：运行中按当前时刻现算，暂停时直接返回累计值 */
fun stopwatchElapsed(baseMs: Long, startedAt: Long, running: Boolean, now: Long): Long =
    if (running) baseMs + (now - startedAt) else baseMs

/** mm:ss.SS，分不设上限但补零到两位 */
fun formatStopwatch(elapsedMs: Long): String {
    val total = elapsedMs.coerceAtLeast(0L)
    val minutes = total / 60_000L
    val seconds = (total % 60_000L) / 1_000L
    val centis = (total % 1_000L) / 10L
    return String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, centis)
}
