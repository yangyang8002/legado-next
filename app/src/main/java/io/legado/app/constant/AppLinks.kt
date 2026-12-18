package io.legado.app.constant

/**
 * 应用对外的作者、项目与上游链接。
 *
 * 唯一定义点：关于页、检查更新与文档中的对外链接都引用这里，避免继续指向旧分支作者。
 * 上游项目按 GPL-3.0 保留署名与源码链接。
 */
object AppLinks {
    const val AUTHOR_NAME = "yangyang8002"
    const val AUTHOR_GITHUB = "https://github.com/yangyang8002"
    const val AUTHOR_WEBSITE = "https://yangyang8002.xin"

    const val PROJECT_REPO = "yangyang8002/legado-next"
    const val PROJECT_GITHUB = "https://github.com/yangyang8002/legado-next"

    /** 本版本的直接上游（MD3 分支）；其上游为 gedoor/legado。 */
    const val UPSTREAM_GITHUB = "https://github.com/HapeLee/legado-with-MD3"
    const val ORIGINAL_GITHUB = "https://github.com/gedoor/legado"
}
