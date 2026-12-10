package com.baimiao.reader.data.source.mangadex

internal object MangaDexTagNames {
    private val zh = mapOf(
        "Action" to "动作",
        "Adventure" to "冒险",
        "Comedy" to "喜剧",
        "Drama" to "剧情",
        "Fantasy" to "奇幻",
        "Horror" to "恐怖",
        "Mystery" to "悬疑",
        "Romance" to "恋爱",
        "Sci-Fi" to "科幻",
        "Slice of Life" to "日常",
        "Sports" to "运动",
        "Supernatural" to "超自然",
        "Thriller" to "惊悚",
        "Psychological" to "心理",
        "Historical" to "历史",
        "Medical" to "医疗",
        "Music" to "音乐",
        "School Life" to "校园",
        "Shounen" to "少年",
        "Shoujo" to "少女",
        "Seinen" to "青年",
        "Josei" to "女性",
        "Isekai" to "异世界",
        "Post-Apocalyptic" to "末世",
        "Time Travel" to "时间旅行",
        "Gyaru" to "辣妹",
        "Office Workers" to "职场",
        "Reincarnation" to "转生",
        "Monsters" to "怪物",
        "Demons" to "恶魔",
        "Magic" to "魔法",
        "Military" to "军事",
        "Survival" to "生存",
        "Ghosts" to "幽灵",
        "Police" to "警察",
        "Crime" to "犯罪",
        "Delinquents" to "不良",
        "Gender Bender" to "性别转换",
        "Crossdressing" to "变装",
        "Villainess" to "恶役千金",
        "Video Games" to "游戏",
        "Cooking" to "美食",
        "4-Koma" to "四格",
        "Full Color" to "全彩",
        "Long Strip" to "长条",
        "Web Comic" to "网络漫画",
        "Adaptation" to "改编",
        "Anthology" to "选集",
        "Award Winning" to "获奖",
        "Doujinshi" to "同人志",
        "Oneshot" to "单篇",
        "Fan Colored" to "粉丝上色",
        "Official Colored" to "官方全彩",
        "Gore" to "血腥",
        "Sexual Violence" to "性暴力",
        "Smut" to "成人",
        "Ecchi" to "擦边",
        "Hentai" to "成人",
        "Tragedy" to "悲剧",
        "Mecha" to "机甲",
        "Boys' Love" to "耽美",
        "Girls' Love" to "百合",
        "Superhero" to "超级英雄",
        "Wuxia" to "武侠",
        "Xianxia" to "仙侠",
        "Xuanhuan" to "玄幻",
        "Office Workers" to "职场",
        "Villainess" to "恶役千金",
        "Survival" to "生存",
        "Time Travel" to "时间旅行",
        "Virtual Reality" to "虚拟现实",
        "Monster Girls" to "怪物少女",
        "Demons" to "恶魔",
        "Mahou Shoujo" to "魔法少女",
        "Mafia" to "黑帮",
        "Yuri" to "百合",
        "Yaoi" to "耽美",
    )

    fun forTag(englishName: String?): String? {
        if (englishName.isNullOrBlank()) return null
        return zh[englishName]
    }

    fun groupLabel(group: String): String = when (group) {
        "genre" -> "题材"
        "theme" -> "主题"
        "format" -> "形式"
        "content" -> "内容"
        else -> "标签"
    }
}
