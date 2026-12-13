package com.sage.keyphone.logic

/** 场地宽 10 格、高 16 格，与界面 Canvas 的宽高比一致 */
const val TETRIS_COLS: Int = 10
const val TETRIS_ROWS: Int = 16

/** 自由下落一格的时间；手动加速与硬降另算 */
const val TETRIS_TICK_MS: Long = 520L

/** 新方块出生列：4 格宽的矩阵居中后落在第 3 列 */
private const val SPAWN_X: Int = 3

/** 7 种方块的基础形状，1 为实心格；旋转统一由矩阵转置得到，不写死 4 套坐标 */
private val SHAPES: List<List<List<Int>>> = listOf(
    // I
    listOf(
        listOf(0, 0, 0, 0),
        listOf(1, 1, 1, 1),
        listOf(0, 0, 0, 0),
        listOf(0, 0, 0, 0)
    ),
    // O
    listOf(
        listOf(1, 1),
        listOf(1, 1)
    ),
    // T
    listOf(
        listOf(0, 1, 0),
        listOf(1, 1, 1),
        listOf(0, 0, 0)
    ),
    // S
    listOf(
        listOf(0, 1, 1),
        listOf(1, 1, 0),
        listOf(0, 0, 0)
    ),
    // Z
    listOf(
        listOf(1, 1, 0),
        listOf(0, 1, 1),
        listOf(0, 0, 0)
    ),
    // J
    listOf(
        listOf(1, 0, 0),
        listOf(1, 1, 1),
        listOf(0, 0, 0)
    ),
    // L
    listOf(
        listOf(0, 0, 1),
        listOf(1, 1, 1),
        listOf(0, 0, 0)
    )
)

/** 方块种类数，界面画「下一个」时用得到 */
val TETRIS_PIECE_COUNT: Int = SHAPES.size

/** 顺时针旋转方阵：新矩阵第 r 行第 c 列取旧矩阵第 n-1-c 行第 r 列 */
fun rotateMatrix(matrix: List<List<Int>>): List<List<Int>> {
    val n = matrix.size
    return List(n) { row -> List(n) { col -> matrix[n - 1 - col][row] } }
}

/** 取某方块旋转 n 次后的占格，坐标相对方块矩阵左上角 */
fun pieceCells(piece: Int, rotation: Int): List<Cell> {
    var matrix = SHAPES[((piece % SHAPES.size) + SHAPES.size) % SHAPES.size]
    repeat(((rotation % 4) + 4) % 4) { matrix = rotateMatrix(matrix) }
    val cells = ArrayList<Cell>(4)
    for (y in matrix.indices) {
        for (x in matrix.indices) {
            if (matrix[y][x] == 1) cells.add(Cell(x, y))
        }
    }
    return cells
}

/**
 * 俄罗斯方块状态。board 存 0 表示空，非 0 表示已固定的方块种类 + 1，
 * 用 List<List<Int>> 而不是 IntArray，保证 copy 后的相等性比较可靠。
 */
data class TetrisState(
    val board: List<List<Int>>,
    /** 当前方块种类与旋转次数 */
    val piece: Int,
    val rotation: Int,
    val pieceX: Int,
    val pieceY: Int,
    /** 下一个方块，界面顶部展示 */
    val next: Int,
    val score: Int,
    val lines: Int,
    val gameOver: Boolean,
    val seed: Long
) {
    /** 水平移动一格；越界或有阻挡就原样返回 */
    fun move(dx: Int): TetrisState =
        if (fits(piece, rotation, pieceX + dx, pieceY)) copy(pieceX = pieceX + dx) else this

    /** 顺时针旋转；贴墙或贴堆时依次尝试右移、左移，做最小墙踢 */
    fun rotateCw(): TetrisState {
        if (gameOver) return this
        val target = (rotation + 1) % 4
        for (shift in intArrayOf(0, 1, -1, 2, -2)) {
            if (fits(piece, target, pieceX + shift, pieceY)) {
                return copy(rotation = target, pieceX = pieceX + shift)
            }
        }
        return this
    }

    /** 下落一格，到底就地锁定 */
    fun down(): TetrisState {
        if (gameOver) return this
        return if (fits(piece, rotation, pieceX, pieceY + 1)) copy(pieceY = pieceY + 1) else lock()
    }

    /** 硬降：一路到底再锁定，按落下的行数补分，手感上更划算 */
    fun hardDrop(): TetrisState {
        if (gameOver) return this
        var state = this
        var dropped = 0
        while (state.fits(state.piece, state.rotation, state.pieceX, state.pieceY + 1)) {
            state = state.copy(pieceY = state.pieceY + 1)
            dropped++
        }
        return state.copy(score = state.score + dropped).lock()
    }

    /** 给定方块在指定位置是否合法：不越界、不与已固定格重叠 */
    fun fits(piece: Int, rotation: Int, x: Int, y: Int): Boolean {
        for (cell in pieceCells(piece, rotation)) {
            val boardX = x + cell.x
            val boardY = y + cell.y
            if (boardX < 0 || boardX >= TETRIS_COLS || boardY >= TETRIS_ROWS) return false
            if (boardY >= 0 && board[boardY][boardX] != 0) return false
        }
        return true
    }

    /** 把当前方块熨进棋盘，消行、计分，再生成下一块；出生位置被占即判负 */
    private fun lock(): TetrisState {
        val merged = board.map { it.toMutableList() }
        for (cell in pieceCells(piece, rotation)) {
            val boardX = pieceX + cell.x
            val boardY = pieceY + cell.y
            if (boardX in 0 until TETRIS_COLS && boardY in 0 until TETRIS_ROWS) {
                merged[boardY][boardX] = piece + 1
            }
        }
        val kept = merged.filter { row -> row.any { it == 0 } }
        val cleared = merged.size - kept.size
        val blank = List(cleared) { MutableList(TETRIS_COLS) { 0 } }
        val nextBoard = (blank + kept).map { it.toList() }

        val nextSeed = seed + 1
        val spawned = copy(
            board = nextBoard,
            piece = next,
            rotation = 0,
            pieceX = SPAWN_X,
            pieceY = 0,
            next = pickPiece(nextSeed),
            score = score + linesScore(cleared),
            lines = lines + cleared,
            gameOver = false,
            seed = nextSeed
        )
        // 新方块一出生就重叠，说明堆到顶了
        return if (spawned.fits(spawned.piece, spawned.rotation, spawned.pieceX, spawned.pieceY)) {
            spawned
        } else {
            spawned.copy(gameOver = true)
        }
    }
}

/** 一次消 1/2/3/4 行分别给分，与街机版的比例一致 */
fun linesScore(cleared: Int): Int = when (cleared) {
    1 -> 100
    2 -> 300
    3 -> 500
    4 -> 800
    else -> 0
}

/** 开一局新的：空棋盘 + 出生方块 + 预览方块 */
fun newTetris(seed: Long = 11L): TetrisState {
    val board = List(TETRIS_ROWS) { List(TETRIS_COLS) { 0 } }
    return TetrisState(
        board = board,
        piece = pickPiece(seed),
        rotation = 0,
        pieceX = SPAWN_X,
        pieceY = 0,
        next = pickPiece(seed + 1),
        score = 0,
        lines = 0,
        gameOver = false,
        seed = seed + 2
    )
}

/** 用线性同余从种子里取方块种类，避免全局 Random 让同一局无法复现 */
fun pickPiece(seed: Long): Int {
    val mixed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
    return (mixed % SHAPES.size).toInt()
}
