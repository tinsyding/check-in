package com.jf.checkin.logic.pdf

/**
 * 解析用户输入的 1-based 页码范围字符串（例如 "1-3, 5, 8-10"），返回 0-based 页码集合。
 */
object PdfPageRangeParser {

    data class Result(
        val pages: Set<Int>,
        val error: String? = null,
    )

    private val separatorRegex = Regex("[,，、\\s]+")
    private val rangeRegex = Regex("^(\\d+)\\s*[-–—~]\\s*(\\d+)$")
    private val singleRegex = Regex("^\\d+$")

    fun parse(input: String, totalPages: Int): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return Result(emptySet(), null)
        }
        if (totalPages <= 0) {
            return Result(emptySet(), "当前文档没有可选择的页面")
        }

        val pages = linkedSetOf<Int>()
        val tokens = trimmed.split(separatorRegex).filter { it.isNotEmpty() }

        for (token in tokens) {
            val rangeMatch = rangeRegex.matchEntire(token)
            if (rangeMatch != null) {
                var start = rangeMatch.groupValues[1].toIntOrNull()
                    ?: return Result(emptySet(), "页码范围 $token 无效")
                var end = rangeMatch.groupValues[2].toIntOrNull()
                    ?: return Result(emptySet(), "页码范围 $token 无效")
                if (start > end) {
                    val tmp = start
                    start = end
                    end = tmp
                }
                if (start < 1 || end > totalPages) {
                    return Result(
                        emptySet(),
                        "页码范围 $token 超出总页数（1–$totalPages）",
                    )
                }
                for (p in start..end) {
                    pages.add(p - 1)
                }
            } else if (singleRegex.matches(token)) {
                val p = token.toIntOrNull()
                    ?: return Result(emptySet(), "页码 $token 无效")
                if (p < 1 || p > totalPages) {
                    return Result(
                        emptySet(),
                        "页码 $p 超出总页数（1–$totalPages）",
                    )
                }
                pages.add(p - 1)
            } else {
                return Result(emptySet(), "无法识别的页码格式：“$token”")
            }
        }

        return Result(pages, null)
    }
}
