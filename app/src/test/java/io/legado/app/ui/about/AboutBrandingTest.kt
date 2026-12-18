package io.legado.app.ui.about

import android.content.Context
import io.legado.app.R
import io.legado.app.constant.AppLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 关于页 / 开源署名品牌回归：作者与项目链接必须指向本分支维护者 yangyang8002，
 * 同时保留 GPL-3.0 要求的上游项目与贡献者鸣谢。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [29])
class AboutBrandingTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun aboutStringsCreditOwnMaintainerAndUpstream() {
        val description = context.getString(R.string.about_description)
        assertTrue(description.contains(AppLinks.AUTHOR_NAME))
        assertTrue(description.contains("gedoor/legado"))
        assertTrue(description.contains("HapeLee/legado-with-MD3"))

        assertEquals("Author", context.getString(R.string.contributors))
        assertTrue(context.getString(R.string.contributors_summary).contains(AppLinks.AUTHOR_NAME))
        assertTrue(context.getString(R.string.about_upstream_title).contains("Upstream"))
        assertTrue(context.getString(R.string.about_upstream_summary).contains("gedoor/legado"))
        assertTrue(context.getString(R.string.about_upstream_summary).contains("HapeLee/legado-with-MD3"))
    }

    @Test
    fun appNameAndLegacyLinkResourcesUseOwnBrand() {
        assertTrue(context.getString(R.string.app_name).startsWith("Legado Next"))
        val github = AppLinks.AUTHOR_GITHUB
        assertEquals(github, context.getString(R.string.github_url))
        assertEquals(github, context.getString(R.string.contributors_url))
        assertEquals(AppLinks.AUTHOR_WEBSITE, context.getString(R.string.legado_url))
        assertEquals(AppLinks.UPSTREAM_GITHUB, context.getString(R.string.upstream_url))
    }

    @Test
    fun authorAndProjectLinksAreWellFormed() {
        assertTrue(AppLinks.AUTHOR_GITHUB.startsWith("https://github.com/"))
        assertTrue(AppLinks.AUTHOR_WEBSITE.startsWith("https://"))
        assertEquals("yangyang8002/legado-next", AppLinks.PROJECT_REPO)
        assertEquals("https://github.com/yangyang8002/legado-next", AppLinks.PROJECT_GITHUB)
        assertEquals("https://github.com/HapeLee/legado-with-MD3", AppLinks.UPSTREAM_GITHUB)
        assertEquals("https://github.com/gedoor/legado", AppLinks.ORIGINAL_GITHUB)
    }
}
