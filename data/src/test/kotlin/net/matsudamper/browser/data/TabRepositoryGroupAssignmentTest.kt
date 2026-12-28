package net.matsudamper.browser.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.tab.TabDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 保存したタブが必ずいずれかのグループに属することを検証する */
@RunWith(RobolectricTestRunner::class)
class TabRepositoryGroupAssignmentTest {

    private lateinit var context: Context
    private lateinit var tabRepository: TabRepository
    private lateinit var tabGroupRepository: TabGroupRepository
    private lateinit var profileRepository: ProfileRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tabRepository = TabRepository(context)
        tabGroupRepository = TabGroupRepositoryImpl(context)
        profileRepository = ProfileRepositoryImpl(context)
    }

    @After
    fun tearDown() = runBlocking {
        withContext(Dispatchers.IO) {
            TabDatabase.getInstance(context).clearAllTables()
        }
    }

    @Test
    fun `グループが無ければ作成して割り当てる`() = runBlocking {
        save(tab("tab-1"), preferredGroupId = null)

        val groups = tabGroupRepository.observeGroups(ProfileId.DEFAULT).first()
        assertEquals(1, groups.size)
        assertEquals(groups.single().id.value, groupIdOf("tab-1"))
    }

    @Test
    fun `希望が無ければプロファイルのデフォルトグループへ割り当てる`() = runBlocking {
        tabGroupRepository.addGroup("first", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val defaultGroup = tabGroupRepository.addGroup("default", sortOrder = 1, profileId = ProfileId.DEFAULT)
        tabGroupRepository.setDefaultGroup(defaultGroup, isDefault = true)

        save(tab("tab-1"), preferredGroupId = null)

        assertEquals(defaultGroup.value, groupIdOf("tab-1"))
    }

    @Test
    fun `希望したグループへ割り当てる`() = runBlocking {
        tabGroupRepository.addGroup("first", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val preferred = tabGroupRepository.addGroup("second", sortOrder = 1, profileId = ProfileId.DEFAULT)

        save(tab("tab-1"), preferredGroupId = preferred)

        assertEquals(preferred.value, groupIdOf("tab-1"))
    }

    @Test
    fun `別プロファイルのグループは希望されても使わない`() = runBlocking {
        val own = tabGroupRepository.addGroup("own", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val other = tabGroupRepository.addGroup("other", sortOrder = 1, profileId = ProfileId("other-profile"))

        save(tab("tab-1"), preferredGroupId = other)

        assertEquals(own.value, groupIdOf("tab-1"))
    }

    @Test
    fun `希望が無ければ opener と同じグループへ割り当てる`() = runBlocking {
        tabGroupRepository.addGroup("first", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val openerGroup = tabGroupRepository.addGroup("second", sortOrder = 1, profileId = ProfileId.DEFAULT)
        save(tab("opener"), preferredGroupId = openerGroup)

        save(tab("child", openerTabId = "opener"), preferredGroupId = null)

        assertEquals(openerGroup.value, groupIdOf("child"))
    }

    @Test
    fun `先に割り当て済みのグループは保存で上書きしない`() = runBlocking {
        tabGroupRepository.addGroup("first", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val preAssigned = tabGroupRepository.addGroup("second", sortOrder = 1, profileId = ProfileId.DEFAULT)
        val preferred = tabGroupRepository.addGroup("third", sortOrder = 2, profileId = ProfileId.DEFAULT)
        tabGroupRepository.assignTabToGroup("tab-1", preAssigned)

        save(tab("tab-1"), preferredGroupId = preferred)

        assertEquals(preAssigned.value, groupIdOf("tab-1"))
    }

    @Test
    fun `先に割り当て済みでも別プロファイルのグループなら割り当て直す`() = runBlocking {
        val own = tabGroupRepository.addGroup("own", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val other = tabGroupRepository.addGroup("other", sortOrder = 1, profileId = ProfileId("other-profile"))
        tabGroupRepository.assignTabToGroup("tab-1", other)

        save(tab("tab-1"), preferredGroupId = null)

        assertEquals(own.value, groupIdOf("tab-1"))
    }

    @Test
    fun `削除済みグループを指す所属は割り当て直す`() = runBlocking {
        val remaining = tabGroupRepository.addGroup("first", sortOrder = 0, profileId = ProfileId.DEFAULT)
        val deleted = tabGroupRepository.addGroup("second", sortOrder = 1, profileId = ProfileId.DEFAULT)
        tabGroupRepository.assignTabToGroup("tab-1", deleted)
        tabGroupRepository.deleteGroup(deleted, fallbackGroupId = null)

        save(tab("tab-1"), preferredGroupId = null)

        assertEquals(remaining.value, groupIdOf("tab-1"))
    }

    @Test
    fun `削除済みプロファイルのタブは保存せずグループも作らない`() = runBlocking {
        val deletedProfile = ProfileId("deleted-profile")

        save(tab("tab-1", profileId = deletedProfile), preferredGroupId = null)

        assertEquals(listOf<PersistedTabState>(), tabRepository.loadTabs().tabs)
        assertEquals(listOf<TabGroupData>(), tabGroupRepository.observeGroups(deletedProfile).first())
    }

    @Test
    fun `存在するプロファイルにグループが無ければ作成して割り当てる`() = runBlocking {
        val profileId = profileRepository.addProfile("work", ProfileIcon.PERSON, sortOrder = 1)
        tabGroupRepository.observeGroups(profileId).first().forEach {
            tabGroupRepository.deleteGroup(it.id, fallbackGroupId = null)
        }

        save(tab("tab-1", profileId = profileId), preferredGroupId = null)

        val groups = tabGroupRepository.observeGroups(profileId).first()
        assertEquals(1, groups.size)
        assertEquals(groups.single().id.value, groupIdOf("tab-1"))
    }

    private suspend fun save(tab: PersistedTabState, preferredGroupId: TabGroupId?) {
        tabRepository.createOrUpdateTab(
            tab = tab,
            insertIndex = 0,
            selected = false,
            preferredGroupId = preferredGroupId,
        )
    }

    private suspend fun groupIdOf(tabId: String): String? {
        return tabGroupRepository.observeTabGroupAssignments().first()
            .firstOrNull { it.tabId == tabId }
            ?.groupId
    }

    private fun tab(
        tabId: String,
        openerTabId: String = "",
        profileId: ProfileId = ProfileId.DEFAULT,
    ): PersistedTabState {
        return PersistedTabState(
            url = "https://example.com/$tabId",
            sessionState = "",
            title = tabId,
            tabId = tabId,
            openerTabId = openerTabId,
            profileId = profileId,
        )
    }
}
