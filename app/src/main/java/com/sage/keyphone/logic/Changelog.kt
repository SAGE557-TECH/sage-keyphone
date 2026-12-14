package com.sage.keyphone.logic

/**
 * 「设置 → 更新日志」显示的内容。
 *
 * 刻意不在这里解析 CHANGELOG.md：markdown 的一堆符号（`#`、`**`、`-`）挤在
 * 一块只有几行高的单色屏上根本读不清。这里用结构化数据描述同一批事实，
 * 界面按「版本标题 + 大字号要点」排版，老人也能一行一行看完。
 *
 * 每加一个版本往 [entries] 前面追一条即可，屏幕上的行数与光标会自动跟上。
 */
data class ChangelogEntry(
    val version: String,
    val date: String,
    val summary: String,
    val highlights: List<String>
)

/** 一个可被上下键选中的行：版本标题行或一条要点 */
data class ChangelogRow(
    val text: String,
    val isHeader: Boolean
)

object Changelog {

    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            version = "v1.3.0",
            date = "2026-12-14",
            summary = "拍照有回声 · 长标题会滚 · 更多应用",
            highlights = listOf(
                "相机拍照 / 录像给出明确提示，并写明存到相册哪个目录",
                "长文件名与长路径真正可以滚动查看（换了实现方式）",
                "文件管理：根目录按返回可退出，退回上级会停在刚才那个目录",
                "「我的应用」从主页进入后，返回直接回主页",
                "图库看完交给系统后不再残留一层窗口",
                "系统输入法改为叠加显示，不再压缩屏幕内容",
                "主菜单新增「更多应用」：元匣工具箱、SAGE 搜索、拼好块",
                "关于应用重写：隐私政策与开源许可分开、可分享本应用",
                "新增崩溃日志，出问题可一键分享给维护者",
                "主页壁纸完整显示，文字统一为纯黑或纯白",
                "主页左软键改为「后台」，红色挂断键改为「锁屏」"
            )
        ),
        ChangelogEntry(
            version = "v1.0.0",
            date = "2026-12-13",
            summary = "首个公开版本",
            highlights = listOf(
                "统一品牌与包名 com.sage.keyphone，可作为默认桌面",
                "红键：输入时退出输入（内容保留），工具页退工具菜单，其余回主页",
                "右软键：输入时退格，其它界面返回上一级",
                "主页下键拉系统通知栏、右键开「我的应用」（需开启辅助服务）",
                "通讯录：本地与系统联系人合并，可增删改，支持拼音首字母搜索",
                "信息：会话列表、写短信预填号码，打开详情自动播报正文",
                "通话记录：已接、未接、已拨分类查看",
                "相机：真预览、拍照、录像并存入相册",
                "图库：按文件夹浏览，长标题滚动显示，点图交给系统图库看大图",
                "音乐、视频、录音，音乐列表支持 T9 拼音首字母实时搜索",
                "语音播报：整点报时、菜单、拨号、联系人、短信，默认关闭可开关",
                "文件管理：真实文件系统浏览、新建、复制、剪切、粘贴、删除",
                "工具：计算器、日历、记事本、秒表、世界时钟、单位换算、闹钟",
                "游戏：贪吃蛇、俄罗斯方块",
                "设置：声音、情景模式、显示（亮度/字号/壁纸）、网络、电池",
                "另有语音播报、存储、关于、无障碍服务、更新日志五个页面"
            )
        )
    )

    /**
     * 拍平成可上下选择的行。
     *
     * v1.3.0：更新日志搬进「关于应用」，按用户要求**不再显示版本号与日期**——
     * 对使用者来说只有一个当前版本，版本号只会让本来就只有几行的屏幕更挤。
     * 只保留功能要点。
     */
    val rows: List<ChangelogRow> = buildList {
        entries.forEach { entry ->
            entry.highlights.forEach { add(ChangelogRow(it, isHeader = false)) }
        }
    }

    /** 当前版本，供设置页摘要与关于页显示 */
    val currentVersion: String = entries.firstOrNull()?.version ?: "v1.0.0"
}
