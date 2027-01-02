package com.yunshu.time.edu.campus

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import com.google.re2j.Pattern

/**
 * A deliberately small expression language for Campus Packs.
 *
 * This is an interpreter, never JavaScript evaluation. It accepts literals, arrays,
 * variables, indexing, calls to the allow-listed built-ins below, arithmetic and a
 * conditional operator. Function declarations, loops, property access and reflection
 * are intentionally not part of the Android subset.
 */
class CampusExpression private constructor(private val source: String, internal val root: Node) {
    internal fun eval(
        env: Map<String, Any?>,
        defs: Map<String, CampusExpression> = emptyMap(),
        budget: CampusExpressionBudget = CampusExpressionBudget(MAX_STEPS),
    ): Any? = Evaluator(defs, budget).eval(root, env)

    override fun toString(): String = source

    companion object {
        private const val MAX_SOURCE = 4_096
        private const val MAX_STEPS = 20_000

        fun parse(source: String): CampusExpression {
            require(source.length in 1..MAX_SOURCE) { "表达式为空或超过 $MAX_SOURCE 个字符" }
            val parser = Parser(source)
            val root = parser.expression()
            parser.end()
            return CampusExpression(source, root)
        }
    }
}

internal class CampusExpressionException(message: String) : IllegalArgumentException(message)

/** Shared across all expressions in one import, not reset for every course row. */
internal class CampusExpressionBudget(private val maxSteps: Int, private val maxRegexCalls: Int = 128) {
    private var steps: Int = 0
    private var regexCalls: Int = 0

    fun step() {
        if (++steps > maxSteps) throw CampusExpressionException("功能包累计表达式执行步数超限")
    }

    fun regexCall() {
        if (++regexCalls > maxRegexCalls) throw CampusExpressionException("功能包累计正则调用次数超限")
    }
}

internal sealed interface Node
private data class Literal(val value: Any?) : Node
private data class Identifier(val name: String) : Node
private data class ArrayLiteral(val items: List<Node>) : Node
private data class Index(val target: Node, val index: Node) : Node
private data class Call(val callee: Node, val args: List<Node>) : Node
private data class Unary(val op: String, val operand: Node) : Node
private data class Binary(val op: String, val left: Node, val right: Node) : Node
private data class Conditional(val condition: Node, val ifTrue: Node, val ifFalse: Node) : Node

private class Parser(private val source: String) {
    private var position = 0
    private var nesting = 0

    fun expression(): Node {
        if (++nesting > MAX_NESTING) throw CampusExpressionException("表达式嵌套超过 $MAX_NESTING 层")
        return try { conditional() } finally { nesting-- }
    }

    private fun conditional(): Node {
        val condition = or()
        skip()
        if (peek() != '?') return condition
        position++
        val ifTrue = expression()
        expect(':')
        return Conditional(condition, ifTrue, expression())
    }

    private fun or(): Node {
        var left = and()
        while (true) {
            skip()
            if (!operator("||")) return left
            left = Binary("||", left, and())
        }
    }

    private fun and(): Node {
        var left = equality()
        while (true) {
            skip()
            if (!operator("&&")) return left
            left = Binary("&&", left, equality())
        }
    }

    private fun equality(): Node {
        var left = relational()
        while (true) {
            skip()
            val op = when {
                operator("==") -> "=="
                operator("!=") -> "!="
                else -> return left
            }
            left = Binary(op, left, relational())
        }
    }

    private fun relational(): Node {
        var left = additive()
        while (true) {
            skip()
            val op = when {
                operator("<=") -> "<="
                operator(">=") -> ">="
                operator("<") -> "<"
                operator(">") -> ">"
                else -> return left
            }
            left = Binary(op, left, additive())
        }
    }

    private fun additive(): Node {
        var left = multiplicative()
        while (true) {
            skip()
            val op = when {
                operator("+") -> "+"
                operator("-") -> "-"
                else -> return left
            }
            left = Binary(op, left, multiplicative())
        }
    }

    private fun multiplicative(): Node {
        var left = unary()
        while (true) {
            skip()
            val op = when {
                operator("*") -> "*"
                operator("/") -> "/"
                operator("%") -> "%"
                else -> return left
            }
            left = Binary(op, left, unary())
        }
    }

    private fun unary(): Node {
        skip()
        return when {
            peek() == '!' && !source.startsWith("!=", position) -> {
                position++
                Unary("!", unary())
            }
            peek() == '-' -> {
                position++
                Unary("-", unary())
            }
            else -> postfix()
        }
    }

    private fun postfix(): Node {
        var node = primary()
        while (true) {
            skip()
            when (peek()) {
                '[' -> {
                    position++
                    val index = expression()
                    expect(']')
                    node = Index(node, index)
                }
                '(' -> {
                    position++
                    val args = mutableListOf<Node>()
                    skip()
                    if (peek() != ')') {
                        while (true) {
                            args += expression()
                            skip()
                            if (peek() == ',') {
                                position++
                                continue
                            }
                            break
                        }
                    }
                    expect(')')
                    node = Call(node, args)
                }
                else -> return node
            }
        }
    }

    private fun primary(): Node {
        skip()
        return when {
            peek() == '(' -> {
                position++
                val result = expression()
                expect(')')
                result
            }
            peek() == '[' -> array()
            peek() == '"' || peek() == '\'' -> Literal(readString())
            peek().isDigit() -> Literal(readNumber())
            peek().isLetter() || peek() == '_' -> {
                val word = identifier()
                when (word) {
                    "true" -> Literal(true)
                    "false" -> Literal(false)
                    "null" -> Literal(null)
                    else -> Identifier(word)
                }
            }
            else -> throw CampusExpressionException("表达式无法解析（位置 $position）")
        }
    }

    private fun array(): Node {
        position++
        val items = mutableListOf<Node>()
        skip()
        if (peek() != ']') {
            while (true) {
                items += expression()
                skip()
                if (peek() == ',') {
                    position++
                    continue
                }
                break
            }
        }
        expect(']')
        require(items.size <= 256) { "数组元素过多" }
        return ArrayLiteral(items)
    }

    private fun readString(): String {
        val quote = source[position++]
        val result = StringBuilder()
        while (position < source.length) {
            when (val char = source[position++]) {
                quote -> return result.toString()
                '\\' -> {
                    if (position >= source.length) throw CampusExpressionException("字符串转义不完整")
                    when (val escaped = source[position++]) {
                        'n' -> result.append('\n')
                        'r' -> result.append('\r')
                        't' -> result.append('\t')
                        '\\' -> result.append('\\')
                        '"' -> result.append('"')
                        '\'' -> result.append('\'')
                        else -> throw CampusExpressionException("不支持的字符串转义")
                    }
                }
                else -> result.append(char)
            }
            require(result.length <= 512) { "字符串字面量过长" }
        }
        throw CampusExpressionException("字符串未闭合")
    }

    private fun readNumber(): Long {
        val start = position
        while (peek().isDigit()) position++
        return source.substring(start, position).toLongOrNull()
            ?: throw CampusExpressionException("数字不合法")
    }

    private fun identifier(): String {
        val start = position
        while (peek().isLetterOrDigit() || peek() == '_') position++
        return source.substring(start, position)
    }

    private fun operator(value: String): Boolean {
        if (!source.startsWith(value, position)) return false
        position += value.length
        return true
    }

    private fun expect(char: Char) {
        skip()
        if (peek() != char) throw CampusExpressionException("表达式缺少 '$char'")
        position++
    }

    fun end() {
        skip()
        if (position != source.length) throw CampusExpressionException("表达式末尾有多余内容")
    }

    private fun skip() {
        while (peek().isWhitespace()) position++
    }

    private fun peek(): Char = source.getOrNull(position) ?: '\u0000'

    private companion object {
        const val MAX_NESTING = 64
    }
}

private class Evaluator(private val defs: Map<String, CampusExpression>, private val budget: CampusExpressionBudget) {
    private var depth = 0

    fun eval(node: Node, env: Map<String, Any?>): Any? {
        budget.step()
        if (++depth > 64) throw CampusExpressionException("表达式嵌套过深")
        try {
            return when (node) {
                is Literal -> node.value
                is Identifier -> when {
                    env.containsKey(node.name) -> env[node.name]
                    defs.containsKey(node.name) -> evalDef(node.name, env)
                    else -> throw CampusExpressionException("未知标识符：${node.name}")
                }
                is ArrayLiteral -> node.items.map { eval(it, env) }
                is Index -> index(eval(node.target, env), eval(node.index, env))
                is Call -> {
                    val name = (node.callee as? Identifier)?.name
                        ?: throw CampusExpressionException("只允许调用内置函数")
                    builtIn(name, node.args.map { eval(it, env) })
                }
                is Unary -> when (node.op) {
                    "!" -> !truthy(eval(node.operand, env))
                    "-" -> -number(eval(node.operand, env))
                    else -> throw CampusExpressionException("未知一元运算符")
                }
                is Binary -> binary(node, env)
                is Conditional -> if (truthy(eval(node.condition, env))) eval(node.ifTrue, env) else eval(node.ifFalse, env)
            }
        } finally {
            depth--
        }
    }

    private val activeDefs = ArrayDeque<String>()

    private fun evalDef(name: String, env: Map<String, Any?>): Any? {
        if (name in activeDefs) throw CampusExpressionException("defs 存在循环引用：$name")
        activeDefs.addLast(name)
        return try {
            eval(defs.getValue(name).root, env)
        } finally {
            activeDefs.removeLast()
        }
    }

    private fun binary(node: Binary, env: Map<String, Any?>): Any? {
        if (node.op == "&&") {
            val left = eval(node.left, env)
            return truthy(left) && truthy(eval(node.right, env))
        }
        if (node.op == "||") {
            val left = eval(node.left, env)
            return truthy(left) || truthy(eval(node.right, env))
        }
        val left = eval(node.left, env)
        val right = eval(node.right, env)
        return when (node.op) {
            "+" -> if (left is String || right is String) text(left) + text(right) else number(left) + number(right)
            "-" -> number(left) - number(right)
            "*" -> number(left) * number(right)
            "/" -> number(left).let { dividend -> number(right).let { divisor ->
                if (divisor == 0L) throw CampusExpressionException("除数不能为 0")
                dividend / divisor
            } }
            "%" -> number(left).let { dividend -> number(right).let { divisor ->
                if (divisor == 0L) throw CampusExpressionException("除数不能为 0")
                dividend % divisor
            } }
            "==" -> left == right
            "!=" -> left != right
            "<", "<=", ">", ">=" -> compare(node.op, left, right)
            else -> throw CampusExpressionException("未知二元运算符")
        }
    }

    private fun builtIn(name: String, args: List<Any?>): Any? = when (name) {
        "str" -> text(args.singleOrNull() ?: throw CampusExpressionException("str 参数数量错误"))
        "int" -> number(args.singleOrNull() ?: throw CampusExpressionException("int 参数数量错误"))
        "trim" -> text(args.singleOrNull() ?: throw CampusExpressionException("trim 参数数量错误")).trim()
        "lower" -> text(args.singleOrNull() ?: throw CampusExpressionException("lower 参数数量错误")).lowercase()
        "upper" -> text(args.singleOrNull() ?: throw CampusExpressionException("upper 参数数量错误")).uppercase()
        "len" -> when (val value = args.singleOrNull() ?: throw CampusExpressionException("len 参数数量错误")) {
            is String -> value.length.toLong()
            is List<*> -> value.size.toLong()
            is Map<*, *> -> value.size.toLong()
            else -> 0L
        }
        "pick" -> pick(args)
        "join" -> {
            require(args.size == 2) { "join 参数数量错误" }
            (args[0] as? List<*>)?.joinToString(text(args[1])) { text(it) }
                ?: throw CampusExpressionException("join 需要数组")
        }
        "split" -> {
            require(args.size == 2) { "split 参数数量错误" }
            text(args[0]).split(text(args[1])).take(256)
        }
        "contains" -> {
            require(args.size == 2) { "contains 参数数量错误" }
            when (val value = args[0]) {
                is String -> value.contains(text(args[1]))
                is List<*> -> value.any { it == args[1] }
                else -> false
            }
        }
        "has" -> {
            require(args.size == 2 && args[0] is List<*>) { "has 参数错误" }
            (args[0] as List<*>).any { it == args[1] }
        }
        "indexOf" -> {
            require(args.size == 2) { "indexOf 参数数量错误" }
            text(args[0]).indexOf(text(args[1])).toLong()
        }
        "first" -> (args.singleOrNull() as? List<*>)?.firstOrNull()
            ?: throw CampusExpressionException("first 需要数组")
        "coalesce" -> args.firstOrNull { it != null && (it !is String || it.isNotBlank()) }
        "max" -> args.maxOfOrNull(::number) ?: 0L
        "min" -> args.minOfOrNull(::number) ?: 0L
        "sections" -> parseSections(args)
        "weekRanges" -> parseWeeks(text(args.singleOrNull() ?: throw CampusExpressionException("weekRanges 参数数量错误")))
        "regexFirst" -> regexFirst(args)
        "regexAll" -> regexAll(args)
        "regexReplace" -> regexReplace(args)
        "urlEncode" -> URLEncoder.encode(text(args.singleOrNull() ?: throw CampusExpressionException("urlEncode 参数数量错误")), StandardCharsets.UTF_8)
        "md5" -> md5(text(args.singleOrNull() ?: throw CampusExpressionException("md5 参数数量错误")))
        else -> throw CampusExpressionException("不支持的内置函数：$name")
    }

    private fun pick(args: List<Any?>): Any? {
        require(args.size == 2) { "pick 参数数量错误" }
        val map = args[0] as? Map<*, *> ?: return null
        val keys = args[1] as? List<*> ?: return null
        return keys.asSequence().mapNotNull { map[it?.toString()] }.firstOrNull()
    }

    private fun parseSections(args: List<Any?>): List<Long>? {
        require(args.size == 2) { "sections 参数数量错误" }
        val primary = text(args[0]).trim().ifBlank { text(args[1]).trim() }
        if (primary.isBlank()) return null
        val match = Regex("^\\s*(\\d{1,2})(?:\\s*[-~～至、,]\\s*(\\d{1,2}))?\\s*(?:节)?\\s*$").find(primary)
            ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].ifBlank { match.groupValues[1] }.toLongOrNull() ?: return null
        if (start !in 1..30 || end !in start..30) return null
        return listOf(start, end)
    }

    private fun parseWeeks(value: String): List<Long> {
        val source = value.trim().replace("—", "-").replace("~", "-").replace("～", "-")
        if (source.isBlank() || source.contains("待定")) return emptyList()
        val odd = Regex("[（(]\\s*单\\s*[）)]").containsMatchIn(source)
        val even = Regex("[（(]\\s*双\\s*[）)]").containsMatchIn(source)
        if (odd && even) return emptyList()
        val cleaned = source.replace(Regex("[（(]\\s*[单双]\\s*[）)]"), "")
        val result = sortedSetOf<Long>()
        for (part in cleaned.split(Regex("[,，、;；]"))) {
            val match = Regex("^\\s*(\\d{1,2})(?:-(\\d{1,2}))?\\s*周?\\s*$").matchEntire(part) ?: return emptyList()
            val start = match.groupValues[1].toLongOrNull() ?: return emptyList()
            val end = match.groupValues[2].ifBlank { match.groupValues[1] }.toLongOrNull() ?: return emptyList()
            if (start !in 1..52 || end !in start..52) return emptyList()
            for (week in start..end) if ((!odd || week % 2L == 1L) && (!even || week % 2L == 0L)) result += week
        }
        return result.toList()
    }

    private fun regexFirst(args: List<Any?>): String {
        require(args.size in 2..3) { "regexFirst 参数数量错误" }
        budget.regexCall()
        val matcher = safeRegex(args[1]).matcher(regexInput(args[0]))
        if (!matcher.find()) return ""
        val group = if (args.size == 3) number(args[2]).toInt() else 0
        return runCatching { matcher.group(group) }.getOrNull().orEmpty()
    }

    private fun regexReplace(args: List<Any?>): String {
        require(args.size == 3) { "regexReplace 参数数量错误" }
        budget.regexCall()
        val matcher = safeRegex(args[1]).matcher(regexInput(args[0]))
        val replacement = text(args[2]).takeIf { it.length <= MAX_REGEX_REPLACEMENT }
            ?: throw CampusExpressionException("正则替换文本过长")
        val output = StringBuffer()
        var matches = 0
        while (matcher.find()) {
            if (++matches > MAX_REGEX_MATCHES) throw CampusExpressionException("正则匹配结果过多")
            matcher.appendReplacement(output, replacement)
            if (output.length > MAX_REGEX_OUTPUT) throw CampusExpressionException("正则替换结果过长")
        }
        matcher.appendTail(output)
        if (output.length > MAX_REGEX_OUTPUT) throw CampusExpressionException("正则替換结果过长")
        return output.toString()
    }

    private fun regexAll(args: List<Any?>): List<String> {
        require(args.size in 2..3) { "regexAll 参数数量错误" }
        budget.regexCall()
        val matcher = safeRegex(args[1]).matcher(regexInput(args[0]))
        val group = if (args.size == 3) number(args[2]).toInt() else 0
        val result = ArrayList<String>()
        while (matcher.find()) {
            val value = runCatching { matcher.group(group) }.getOrNull().orEmpty()
            result += value
            if (result.size > MAX_REGEX_MATCHES) throw CampusExpressionException("正则匹配结果过多")
        }
        return result
    }

    private fun regexInput(value: Any?): String = text(value).takeIf { it.length <= MAX_REGEX_INPUT }
        ?: throw CampusExpressionException("正则输入超过 $MAX_REGEX_INPUT 个字符")

    private fun safeRegex(value: Any?): Pattern {
        val pattern = text(value).takeIf { it.length in 1..MAX_REGEX_PATTERN }
            ?: throw CampusExpressionException("正则长度必须在 1..$MAX_REGEX_PATTERN 之间")
        return runCatching { Pattern.compile(pattern) }
            .getOrElse { throw CampusExpressionException("正则格式无效或超出线性时间 RE2 子集") }
    }

    private fun index(target: Any?, index: Any?): Any? = when (target) {
        is Map<*, *> -> target[index?.toString()]
        is List<*> -> target.getOrNull(number(index).toInt())
        is String -> target.getOrNull(number(index).toInt())?.toString()
        else -> null
    }

    private fun compare(op: String, left: Any?, right: Any?): Boolean {
        val result = if (left is String || right is String) text(left).compareTo(text(right)) else number(left).compareTo(number(right))
        return when (op) {
            "<" -> result < 0
            "<=" -> result <= 0
            ">" -> result > 0
            else -> result >= 0
        }
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        null, false -> false
        is Number -> value.toLong() != 0L
        is String -> value.isNotEmpty()
        is List<*> -> value.isNotEmpty()
        else -> true
    }

    private fun text(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Boolean, is Number -> value.toString()
        else -> value.toString()
    }

    private fun number(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull() ?: throw CampusExpressionException("值不是整数")
        else -> throw CampusExpressionException("值不是整数")
    }

    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_REGEX_PATTERN = 128
        const val MAX_REGEX_INPUT = 64 * 1024
        const val MAX_REGEX_MATCHES = 2_000
        const val MAX_REGEX_REPLACEMENT = 256
        const val MAX_REGEX_OUTPUT = 256 * 1024
    }
}
