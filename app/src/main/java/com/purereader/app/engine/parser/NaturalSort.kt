package com.purereader.app.engine.parser

import java.math.BigInteger

/**
 * 自然数字排序比较器：
 * 让 "第1部"、"第2部"、"第10部" 或 "01.txt"、"02.txt"、"10.txt" 按数值而非字典序排列。
 */
object NaturalSortComparator : Comparator<String> {

    override fun compare(a: String?, b: String?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1

        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length

        while (i < lenA && j < lenB) {
            val ca = a[i]
            val cb = b[j]

            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < lenA && a[i].isDigit()) i++
                val startB = j
                while (j < lenB && b[j].isDigit()) j++

                val numStrA = a.substring(startA, i)
                val numStrB = b.substring(startB, j)

                val numA = BigInteger(numStrA)
                val numB = BigInteger(numStrB)
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp

                // 数值相等时，前导零多的排在前面（如 01 vs 1）
                val lenCmp = numStrB.length.compareTo(numStrA.length)
                if (lenCmp != 0) return lenCmp
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) return la.compareTo(lb)
                i++
                j++
            }
        }
        return (lenA - i).compareTo(lenB - j)
    }
}
