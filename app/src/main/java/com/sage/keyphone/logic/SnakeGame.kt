package com.sage.keyphone.logic

/** 贪吃蛇网格边长，界面按同一个值算格宽，两边不会错位 */
const val SNAKE_GRID: Int = 15

/** 蛇每走一步的间隔。260ms 时从中路到右墙只要 1.8 秒，来不及反应，320ms 更合适 */
const val SNAKE_TICK_MS: Long = 320L

/** 四个方向及其坐标增量，y 轴向下为正 */
enum class Direction(val dx: Int, val dy: Int) {
    UP(0, -1),
    DOWN(0, 1),
    LEFT(-1, 0),
    RIGHT(1, 0);

    /** 反向掉头会立刻撞上自己的第二节，输入层据此丢弃该次转向 */
    fun isOpposite(other: Direction): Boolean = dx + other.dx == 0 && dy + other.dy == 0
}

/** 网格坐标 */
data class Cell(val x: Int, val y: Int)

/**
 * 贪吃蛇的完整状态，纯数据 + 纯函数，不依赖 Compose 与 Android。
 * 每次操作返回新实例，ViewModel 直接塞进 StateFlow，配合 Compose 做重组。
 */
data class SnakeState(
    /** 蛇身，第 0 个是头 */
    val body: List<Cell>,
    val direction: Direction,
    /** 食物位置；x 或 y 为负表示棋盘已满，无处可放 */
    val food: Cell,
    val score: Int,
    val gameOver: Boolean,
    /** 落食物的种子，每吃一次递增，保证同一局内食物不会重复同一格 */
    val seed: Long
) {
    val head: Cell
        get() = body.first()

    /** 转向；长度大于 1 时禁止 180 度掉头，其余方向随时可转 */
    fun turn(next: Direction): SnakeState =
        if (body.size > 1 && next.isOpposite(direction)) this else copy(direction = next)

    /** 前进一步：撞墙、撞自己都判负；吃到食物则变长并加分 */
    fun step(): SnakeState {
        if (gameOver) return this
        val nextHead = Cell(head.x + direction.dx, head.y + direction.dy)
        if (nextHead.x < 0 || nextHead.x >= SNAKE_GRID ||
            nextHead.y < 0 || nextHead.y >= SNAKE_GRID
        ) {
            return copy(gameOver = true)
        }
        val eating = nextHead == food
        // 不吃食物时尾巴会同步让位，所以「头追上尾根」不算死
        val blocking = if (eating) body else body.dropLast(1)
        if (blocking.contains(nextHead)) return copy(gameOver = true)

        val moved = listOf(nextHead) + if (eating) body else body.dropLast(1)
        if (!eating) return copy(body = moved)

        val nextSeed = seed + 1
        return copy(
            body = moved,
            food = spawnFood(moved, nextSeed),
            score = score + 1,
            seed = nextSeed
        )
    }
}

/** 新开一局：蛇身三节横在中间，头朝右 */
fun newSnake(seed: Long = 7L): SnakeState {
    val center = SNAKE_GRID / 2
    val body = listOf(
        Cell(center, center),
        Cell(center - 1, center),
        Cell(center - 2, center)
    )
    return SnakeState(
        body = body,
        direction = Direction.RIGHT,
        food = spawnFood(body, seed),
        score = 0,
        gameOver = false,
        seed = seed
    )
}

/**
 * 在剩余空格里落一颗食物。
 * 先用线性同余把种子摊开，再对空格数取模；纯函数，不碰全局随机源，便于验证。
 */
fun spawnFood(body: List<Cell>, seed: Long): Cell {
    val occupied = body.toSet()
    val free = ArrayList<Cell>(SNAKE_GRID * SNAKE_GRID)
    for (y in 0 until SNAKE_GRID) {
        for (x in 0 until SNAKE_GRID) {
            val cell = Cell(x, y)
            if (!occupied.contains(cell)) free.add(cell)
        }
    }
    if (free.isEmpty()) return Cell(-1, -1)
    val mixed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
    return free[(mixed % free.size).toInt()]
}
