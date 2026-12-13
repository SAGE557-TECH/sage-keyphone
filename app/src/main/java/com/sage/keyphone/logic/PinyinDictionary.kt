package com.sage.keyphone.logic

import java.nio.charset.Charset

/**
 * 拼音反查表：从「音节」查回「汉字」，T9 拼音输入法的候选字就是从这里来的。
 *
 * pinyin4j 只提供「字 → 拼音」，输入法要的是反方向，所以启动时扫一遍 GB2312
 * 常用汉字（6763 个）建表：每个字的全部读音都挂到对应音节上，
 * 多音字（行 xing/hang、重 zhong/chong）在两处都能查到。
 *
 * 候选顺序按一份高频字表排：拼音相同的一堆字里，常用的必须排在前面，
 * 否则打 94 第一个跳出来的是「昔」而不是「系」。
 */
class PinyinDictionary private constructor(
    /** 全部音节，按候选字个数从多到少排 */
    private val syllables: List<String>,
    /** 音节 → 数字串，建表时算好，按键时不再重复换算 */
    private val digitCode: Map<String, String>,
    /** 音节 → 已排好序的候选字 */
    private val chars: Map<String, String>
) {

    val syllableCount: Int get() = syllables.size

    val charCount: Int get() = chars.values.sumOf { it.length }

    /**
     * 数字串对应的音节。
     * 优先整音节命中（64 → ni、mi），没有整音节才算前缀（9426 → xian、zhang 之类）。
     */
    fun syllablesFor(digits: String): List<String> {
        if (digits.isEmpty()) return emptyList()
        val exact = syllables.filter { digitCode[it] == digits }
        if (exact.isNotEmpty()) return exact
        return syllables.filter { digitCode[it]?.startsWith(digits) == true }
            .take(MAX_PREFIX_SYLLABLES)
    }

    /** 某个音节有几个候选字，翻音节时用来算每组的起点 */
    fun charCount(syllable: String): Int = chars[syllable]?.length ?: 0

    /** 把这些音节的候选字按顺序摊平，最多取 limit 个 */
    fun candidatesFor(syllables: List<String>, limit: Int = T9Pinyin.MAX_CANDIDATES): List<String> {
        if (syllables.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<String>(limit)
        for (syllable in syllables) {
            val group = chars[syllable] ?: continue
            for (ch in group) {
                if (out.size >= limit) return out
                out.add(ch.toString())
            }
        }
        return out
    }

    companion object {

        /** 前缀匹配最多给几个音节，太多会把一页候选塞满互不相干的字 */
        private const val MAX_PREFIX_SYLLABLES: Int = 4

        /** GB2312 一级汉字起始高位，0xB0 起是常用字，排序天然按拼音聚在一起 */
        private const val GB_HIGH_START = 0xB0
        private const val GB_HIGH_END = 0xF7

        /**
         * 高频字表（约五百字，按使用频率从高到低）。
         * 只用来给同音字排序，缺字不会丢候选，只会排到后面。
         */
        private const val FREQUENCY: String =
            "的一是不了人我在有他这为之大来以个中上们到说国和地也子时道出而要于就下得可你年生" +
                "自会那后能对着事其里所去行过家十用发天如然作方成者多日都三小军二无同么经法当起" +
                "与好看学进种将还分此心前面又定见只主没公从想实日军意无力它与长把机民第已工使" +
                "情明性知全关点正业外两高间由问很最重并物手应战向头文体政美相见被利什等产或新" +
                "己制身果加西斯月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比" +
                "员解水名真论处走义各入几口认条平系气题活尔更别打女变四神总何电数安少报才结反" +
                "受目太量再感建务做接必场件计管期市直德资命山金指克许统区保至队形社便空决治展" +
                "马科司五基眼书非则听白却界达光放强即像难且权思王象完设式色路记南品住告类求据" +
                "程北边死张该交规万取拉格望觉术领共确传师观清今切院让识候带导争运笑飞风步改收" +
                "根干造言联持组每济车亲极林服快办议往元英士证近失转夫令准布始怎呢存未远叫台单" +
                "影具罗字爱击流备兵连调深商算质团集百需价花党华城石级整府离况亚请技际约示复病" +
                "息究线似官火断精满支视消越器容照须九增研写称企八功吗包片史委乎查轻易早曾除农" +
                "找装广显吧阿李标谈吃图念六引历首医局突专费号尽另周较注语仅考落青随选列武红响" +
                "虽推势参希古众构房半节土投某案黑维革划敌致陈律足态护七兴派孩验责营星够章音跟" +
                "志底站严巴例防族供效续施留讲型料终答紧黄绝奇察母京段依批群项故按河米围江织害" +
                "斗双境客纪采举杀攻父苏密低朝友诉止细愿千值仍男钱破网热助倒育属坐帝限船脸职速" +
                "刻乐否刚威毛状率甚独球般普怕弹校苦创假久错承印晚兰试股拿脑预谁益阳若哪微尼继" +
                "送急血惊伤素药适波夜省初喜卫源食险待述陆习置居劳财环排福纳欢雷警获模充负云停" +
                "木游龙树疑层冷洲冲射略范竟句室异激汉村哈策演简卡罪判担州静退既衣您宗积余痛检" +
                "差富灵协角占配征修皮挥胜降阶审沉坚善妈刘读啊超免压银买皇养伊怀执副乱抗犯追帮" +
                "宣佛岁航优怪香著田铁控税左右份穿艺背阵草脚概恶块顿敢守酒岛托央户烈洋哥索胡款" +
                "靠评版宝座释景顾弟登货互付伯慢欧换闻危忙核暗姐介坏讨丽良序升监临亮露永呼味野" +
                "架域沙掉括舰鱼杂误湾吉减编楚肯测败屋跑梦散温困剑渐封救贵枪缺楼县尚毫移娘朋画" +
                "班智亦耳恩短掌恐遗固席松秘谢鲁遇康虑幸均销钟诗藏赶剧票损忽巨炮旧端探湖录叶春" +
                "乡附吸予礼港雨呀板庭妇归睛饭额含顺输摇招婚脱补谓督毒油疗旅泽材灭逐莫笔亡鲜词" +
                "圣择寻厂睡博勒烟授诺伦岸奥唐卖俄炸载洛健堂旁宫喝借君禁阴园谋宋避抓荣姑孙逃牙" +
                "束跳顶玉镇雪午练迫爷篇肉嘴馆遍凡础洞卷坦牛宁纸诸训私庄祖丝翻暴森塔默握戏隐熟" +
                "骨访弱蒙歌店鬼软典欲萨伙遭盘爸扩盖弄雄稳忘亿刺拥徒姆杨齐赛趣曲刀床迎冰虚玩析" +
                "窗醒妻透购替塞努休虎扬途侵刑绿兄迅套贸毕唯谷轮库迹尤竞街促延震弃甲伟麻川申缓" +
                "潜闪售灯针哲络抵朱埃抱鼓植纯夏忍页杰筑折郑贝尊吴秀混臣雅振染盛怒舞圆搞狂措姓" +
                "残秋培迷诚宽宇猛摆梅毁伸摩盟末乃悲拍丁赵硬麦蒋操耶阻订彩抽赞魔纷沿喊违妹浪汇" +
                "币丰蓝殊献桌啦瓦莱援译夺汽烧距裁偏符勇触课敬哭懂墙袭召罚侠厅拜巧侧韩冒债曼融" +
                "惯享戴童犹乘挂奖绍厚纵障讯涉彻刊丈爆乌役描洗玛患妙镜唱烦签仙彼弗症仿倾牌陷鸟" +
                "轰咱菜闭奋庆撤泪茶疾缘播朗杜奶季丹狗尾仪偷奔珠虫驻孔宜艾桥淡翼恨繁寒伴叹旦愈" +
                "潮粮缩罢聚径恰挑袋灰捕徐珍幕映裂泰隔启尖忠累炎暂估泛荒偿横拒瑞忆孤鼻闹羊呆厉" +
                "衡胞零穷舍码赫婆魂灾洪腿胆津俗辩胸晓劲贫仁偶辑邦恢赖圈摸仰润堆碰艇稍迟辆废净" +
                "凶署壁御奉旋冬矿抬蛋晨伏吹鸡倍糊秦盾杯租骑乏隆诊奴摄丧污渡旗甘耐凭扎抢绪粗肩" +
                "梁幻菲皆碎宙叔岩荡综爬荷悉返井壮薄悄扫敏碍殖详迪矛霍允幅撒剩凯颗骂赏液番箱贴" +
                "漫酸郎腰舒眉忧浮辛恋餐吓挺励辞艘键伍峰尺昨黎辈贯侦滑券崇扰宪绕趋慈乔阅汗枝拖" +
                "墨胁插箭腊粉泥氏彭拔骗凤慧媒佩愤扑龄驱惜豪掩兼跃尸肃帕驶堡届欣惠册储飘桑闲惨" +
                "洁踪勃宾频仇磨递邪撞拟滚奏巡颜剂绩贡疯坡瞧截燃焦殿伪柳锁逼颇昏劝呈搜勤戒驾漂" +
                "饮曹朵仔柔俩孟腐幼践籍牧凉牲佳娜浓芳稿竹腹跌逻垂遵脉貌柏狱猜怜惑陶兽帐饰贷昌" +
                "叙躺钢沟寄扶铺邓寿惧询汤盗肥尝匆辉奈扣廷澳嘛董迁凝慰厌脏腾幽怨鞋丢埋泉涌辖躲" +
                "晋紫艰魏吾慌祝邮吐狠鉴械咬邻赤挤弯椅陪割揭韦悟聪雾锋梯猫祥阔誉筹丛牵鸣沈阁穆" +
                "屈旨袖猎臂蛇贺柱抛鼠瑟戈牢逊迈欺吨琴衰瓶恼燕仲诱狼池疼卢仗冠粒遥吕玄尘冯抚浅" +
                "敦纠钻晶岂峡苍喷耗凌敲菌赔涂粹扁亏寂煤熊恭湿循暖糖赋抑秩帽哀宿踏烂袁侯抖夹昆" +
                "肝擦猪炼恒慎搬纽纹玻渔磁铜齿跨押怖漠疲叛遣兹祭醉拳弥斜档稀捷肤疫肿豆削岗晃吞" +
                "宏癌肚隶履涨耀扭坛拨沃绘伐堪仆郭牺歼墓雇廉契拼惩捉覆刷劫嫌瓜歇雕闷乳串娃缴唤" +
                "赢莲霸桃妥瘦搭赴岳嘉舱俊址庞耕锐缝悔邀玲惟斥宅添挖呵讼氧浩羽斤酷掠妖祸侍乙妨" +
                "贪挣汪尿莉悬唇翰仓轨枚盐览傅帅庙芬屏寺胖璃愚滴疏萧姿颤丑劣柯寸扔盯辱匹俱辨饿" +
                "蜂哦腔郁溃谨糟葛苗肠忌溜鸿爵鹏鹰笼丘桂滋聊挡纲肌茨壳痕碗穴膀卓贤卧膜毅锦欠哩" +
                "函茫昂薛皱夸豫胃舌剥傲拾窝睁携陵哼棉晴铃填饲渴吻扮逆脆喘罩卜炉柴愉绳胎蓄眠竭" +
                "喂傻慕浑奸扇柜悦拦诞饱乾泡贼亭夕爹酬儒姻卵氛泄杆挨僧蜜吟猩遂狭肖甜霞驳裕顽於" +
                "摘矮秒卿畜咽披辅勾盆疆赌塑畏吵囊嗯泊肺骤缠冈羞瞪吊贾漏斑涛悠鹿俘锡卑葬铭滩嫁" +
                "催璇翅盒蛮矣潘歧赐鲍锅廊拆灌勉盲宰佐啥胀扯禧辽抹筒棋裤唉朴咐孕誓喉妄拘链驰栏" +
                "逝窃艳臭纤玑棵趁匠盈翁愁瞬婴孝颈倘浙谅蔽畅赠妮莎尉冻跪闯葡厨鸭颠遮谊圳吁仑辟" +
                "瘤嫂陀框谭亨钦庸歉芝吼甫衫摊宴嘱衷娇陕矩浦讶耸裸碧摧薪淋耻胶屠鹅饥盼脖虹翠崩" +
                "账萍逢赚撑翔倡绵猴枯巫昭怔渊凑溪蠢禅阐旺寓藤匪伞碑挪琼脂谎慨菩萄狮掘抄岭晕逮" +
                "砍掏狄晰罕挽脾舟痴蔡剪脊弓懒叉拐喃僚捐姊骚拓歪粘柄坑陌窄湘兆崖骄刹鞭芒筋聘钩" +
                "棍嚷腺弦焰耍俯厘楞辆乞泻"

        /**
         * 扫 GB2312 汉字建表。
         * 只在后台线程调用一次，之后所有查询都是查表，不影响按键响应。
         */
        fun build(): PinyinDictionary {
            val charset = runCatching { Charset.forName("GB2312") }.getOrNull()
                ?: return PinyinDictionary(emptyList(), emptyMap(), emptyMap())

            val rank = HashMap<Char, Int>(FREQUENCY.length * 2)
            FREQUENCY.forEachIndexed { index, ch -> rank.putIfAbsent(ch, index) }

            val buckets = HashMap<String, MutableList<Char>>(600)
            for (high in GB_HIGH_START..GB_HIGH_END) {
                for (low in 0xA1..0xFE) {
                    val ch = decode(charset, high, low) ?: continue
                    val readings = Pinyin.readings(ch)
                    if (readings.isEmpty()) continue
                    // 多音字每个读音都建一条，行(xing/hang)两边都查得到
                    for (reading in readings) {
                        buckets.getOrPut(reading) { ArrayList(12) }.add(ch)
                    }
                }
            }

            // 同音字按高频表排序，表外字按码位跟在后面，保证顺序稳定
            val chars = HashMap<String, String>(buckets.size * 2)
            for ((syllable, list) in buckets) {
                val sorted = list.sortedWith(
                    compareBy<Char> { rank[it] ?: (FREQUENCY.length + it.code) }.thenBy { it.code }
                )
                chars[syllable] = String(CharArray(sorted.size) { sorted[it] })
            }

            // 音节顺序按「这组里最常用的那个字」排：ni 组有「你」，就该排在 mi 组前面，
            // 否则按字数排会让 64 的第一个候选变成「米」
            val late = FREQUENCY.length + 0x9FFF
            val syllables = chars.entries
                .sortedWith(
                    compareBy<Map.Entry<String, String>> { entry ->
                        entry.value.minOf { rank[it] ?: late }
                    }
                        .thenByDescending { it.value.length }
                        .thenBy { it.key }
                )
                .map { it.key }
            val digitCode = syllables.associateWith { T9Pinyin.digitsOf(it) }
            return PinyinDictionary(syllables, digitCode, chars)
        }

        /** 取一个 GB2312 双字节字符；越界或非汉字返回 null */
        private fun decode(charset: Charset, high: Int, low: Int): Char? {
            val text = runCatching {
                String(byteArrayOf(high.toByte(), low.toByte()), charset)
            }.getOrNull() ?: return null
            val ch = text.singleOrNull() ?: return null
            return if (ch in '\u4E00'..'\u9FFF') ch else null
        }
    }
}
