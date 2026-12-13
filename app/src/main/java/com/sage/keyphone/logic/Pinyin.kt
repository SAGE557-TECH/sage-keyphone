package com.sage.keyphone.logic

import net.sourceforge.pinyin4j.PinyinHelper
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType

/**
 * 汉字转拼音的唯一入口，底层是 pinyin4j。
 *
 * 为什么用库而不是自己写表：常用汉字七千多、多音字上千，
 * 而且 android.icu 的 Transliterator 要 API 29 才有，低版本直接失去拼音能力。
 * pinyin4j 是纯 Java 实现，API 24 一样能用，读音表随包发布，结果与设备无关。
 *
 * pinyin4j 每次查询都要查一次内部表，联系人几百条时重复调用很浪费，
 * 因此这里按字缓存：同一个字只转一次，后续都是内存命中。
 */
object Pinyin {

    /** 输出格式：小写、不带声调数字、ü 记作 v（绿 → lv），正是 T9 键盘上能敲的字母 */
    private val FORMAT = HanyuPinyinOutputFormat().apply {
        caseType = HanyuPinyinCaseType.LOWERCASE
        toneType = HanyuPinyinToneType.WITHOUT_TONE
        vCharType = HanyuPinyinVCharType.WITH_V
    }

    /** 字 → 全部读音；空表表示不是汉字 */
    private val cache = HashMap<Char, List<String>>()

    /** pinyin4j 的格式对象与方法都不是线程安全的，统一在这把锁里调用 */
    private val lock = Any()

    /**
     * 一个字的全部无调读音，按 pinyin4j 给出的顺序（第一个即最常用读音）。
     * 非汉字返回空表，调用方需要自己决定退回原文还是跳过。
     */
    fun readings(ch: Char): List<String> {
        synchronized(lock) {
            cache[ch]?.let { return it }
            val list = runCatching {
                PinyinHelper.toHanyuPinyinStringArray(ch, FORMAT)?.toList().orEmpty()
            }.getOrElse { emptyList() }
                .map { it.lowercase() }
                .filter { it.isNotEmpty() && it.all { c -> c in 'a'..'z' } }
                .distinct()
            cache[ch] = list
            return list
        }
    }

    /** 已缓存的字数，只用于自检，不参与业务 */
    fun cachedCount(): Int = synchronized(lock) { cache.size }
}
