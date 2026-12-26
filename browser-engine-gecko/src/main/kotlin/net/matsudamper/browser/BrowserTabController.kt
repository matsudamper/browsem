package net.matsudamper.browser

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.matsudamper.browser.core.TabInsertionPolicy
import net.matsudamper.browser.core.TabSelectionPolicy
import net.matsudamper.browser.core.TabStore
import net.matsudamper.browser.core.TabStoreState
import net.matsudamper.browser.data.PersistedTabState
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.ProfileRepository
import net.matsudamper.browser.data.TabGroupId
import net.matsudamper.browser.data.TabGroupRepository
import net.matsudamper.browser.data.TabRepository
import org.mozilla.geckoview.GeckoSession

/**
 * @param profileRepository 新規タブを作る先のプロファイルを追従する。null なら常にデフォルトプロファイル
 * @param isSinglePage Tabに依存しない。Tabの保存機能が無効化される
 * @param persistenceScope 保存を流すスコープ。画面が終了した後も保留中の保存を流し切る必要があるため、
 * [close] で止まる controllerScope ではなくプロセス寿命のスコープを渡す
 */
@Stable
class BrowserTabController(
    private val tabRepository: TabRepository,
    private val tabGroupRepository: TabGroupRepository?,
    private val profileRepository: ProfileRepository?,
    private val isSinglePage: Boolean,
    persistenceScope: CoroutineScope,
) : TabStore {
    private enum class RestoreState { NOT_STARTED, IN_PROGRESS, COMPLETED }

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val persistenceCoordinator = BrowserTabPersistenceCoordinator(
        tabRepository = tabRepository,
        persistenceScope = persistenceScope,
        isSinglePage = isSinglePage,
    )

    // セッション中に closeTab で閉じたタブの ID を記録する。
    // NavDisplay の遷移アニメーション中に BrowserScreen が再コンポーズされても
    // getOrCreateTab がタブを再作成しないようにするためのガード。
    private val closedTabIds = mutableSetOf<String>()
    private val tabRegistry = BrowserTabRegistry()
    private val tabFactory = BrowserTabFactory(
        persistenceCoordinator = persistenceCoordinator,
        onTabStateChanged = ::onTabStateChanged,
    )
    private val _tabStoreState = MutableStateFlow(TabStoreState())

    /** Undo 待ちで一覧から切り離したタブ。確定までセッションは破棄せず保持する */
    private var detachedTab: DetachedTab? = null
    private var repositoryObservationStarted = false
    private var restoreState = RestoreState.NOT_STARTED

    /** 復元時に受け取ったホームページ URL。プロファイル内の最後のタブを閉じたときの代替タブに使う */
    private var homepageUrlForReplacementTab: String = "about:blank"

    // タブ復元完了を他のコルーチンから待機するためのシグナル（isSinglePage=true の場合は即完了）
    // 復元失敗後の再試行に備え、試行ごとに再生成する
    private var _restoreComplete = CompletableDeferred<Unit>().also {
        if (isSinglePage) it.complete(Unit)
    }
    val restoreComplete: Deferred<Unit>
        get() = _restoreComplete

    override val tabStoreState: StateFlow<TabStoreState> = _tabStoreState.asStateFlow()

    /** 新規タブを作る先のプロファイル。タブ一覧で切り替えると追従する */
    var activeProfileId: ProfileId = ProfileId.DEFAULT
        private set

    init {
        if (profileRepository != null) {
            controllerScope.launch {
                profileRepository.observeProfiles().collectLatest { profiles ->
                    activeProfileId = profiles.firstOrNull { it.isActive }?.id ?: ProfileId.DEFAULT
                }
            }
        }
    }

    var selectedTabId: String? by mutableStateOf(null)
        private set

    val tabs: List<BrowserTab>
        get() = tabRegistry.orderedTabs()

    /**
     * タブ一覧が変わったあと（閉鎖・Undo）に呼ぶ。
     * popup 子の閉鎖で opener の retain を再計算するために使う。
     */
    var onTabListChanged: (() -> Unit)? = null

    /**
     * タブのセッションを作った直後に呼ぶ。画面の表示・非表示では外せない delegate を
     * セッションの寿命に合わせて張るために使う。
     */
    var onTabSessionCreated: ((GeckoSession) -> Unit)? = null

    /**
     * タブのセッションを破棄する直前に呼ぶ。セッションに紐づく再生状態など、
     * 画面離脱では手放せない参照を解放するために使う。
     */
    var onTabSessionDisposed: ((GeckoSession) -> Unit)? = null

    fun findTab(tabId: String): BrowserTab? = tabRegistry.find(tabId)

    /** タブがこのセッション中に [closeTab] で閉じられたかどうかを返す */
    fun wasTabClosed(tabId: String): Boolean = tabId in closedTabIds

    suspend fun restoreTabs(homepageUrl: String): String {
        homepageUrlForReplacementTab = homepageUrl
        when (restoreState) {
            RestoreState.COMPLETED -> {
                // 構成変更後の再呼び出し。既に復元済みなので現在の選択タブIDを返す
                Log.d(TAG, "restoreTabs(): 復元済みのためスキップ")
                return selectedTabId ?: withContext(Dispatchers.Main.immediate) {
                    createAndAppendInitialTab(homepageUrl).tabId
                }
            }

            RestoreState.IN_PROGRESS -> {
                Log.d(TAG, "restoreTabs(): 進行中の復元を待機")
                _restoreComplete.await()
                return selectedTabId ?: withContext(Dispatchers.Main.immediate) {
                    createAndAppendInitialTab(homepageUrl).tabId
                }
            }

            RestoreState.NOT_STARTED -> { /* 以下で復元処理を実行 */ }
        }
        // 前回失敗で例外完了した deferred を再生成して、新しい試行の待機先を提供する
        if (_restoreComplete.isCompleted) {
            _restoreComplete = CompletableDeferred()
        }
        restoreState = RestoreState.IN_PROGRESS
        try {
            // Flow の監視は非同期で遅れるため、復元完了を待つ側（外部 Intent のタブ作成など）が
            // 古い値を見ないよう、有効プロファイルをここで同期的に確定しておく
            if (profileRepository != null) {
                activeProfileId = profileRepository.observeProfiles().first()
                    .firstOrNull { it.isActive }?.id ?: ProfileId.DEFAULT
            }
            // 旧 Controller の保留中の保存が残っていることがあるため、流し切ってから読み出す
            val snapshot = persistenceCoordinator.withPersistenceLock {
                val persisted = tabRepository.loadTabs()
                RestoredTabs(
                    tabs = persisted.tabs.map { tab ->
                        RestoredTab(
                            persistedTabState = tab,
                            previewImageWebp = tabRepository.loadTabThumbnail(tab.tabId) ?: byteArrayOf(),
                        )
                    },
                    selectedTabId = persisted.selectedTabId,
                )
            }
            withContext(Dispatchers.Main.immediate) {
                if (snapshot.tabs.isEmpty()) {
                    createAndAppendInitialTab(homepageUrl, persist = false)
                } else {
                    snapshot.tabs.forEachIndexed { index, restored ->
                        val tab = createRegisteredTab(
                            tabId = restored.persistedTabState.tabId,
                            session = BrowserTabFactory.createSessionForProfile(restored.persistedTabState.profileId),
                            initialUrl = restored.persistedTabState.url.ifBlank { homepageUrl },
                            sessionState = restored.persistedTabState.sessionState,
                            title = restored.persistedTabState.title,
                            previewBitmapArray = restored.previewImageWebp,
                            themeColor = restored.persistedTabState.themeColor,
                            pageZoomPercent = restored.persistedTabState.pageZoomPercent,
                            openerTabId = restored.persistedTabState.openerTabId.ifBlank { null },
                            insertIndex = index,
                        )
                        tab.pendingSessionState =
                            restored.persistedTabState.sessionState.takeIf { it.isNotBlank() }
                    }
                    publishRuntimeState(snapshot.selectedTabId)
                    alignSelectedTabToActiveProfile()
                }
            }
            if (snapshot.tabs.isEmpty()) {
                val initialTab = tabRegistry.firstOrNull()
                if (initialTab != null) {
                    persistenceCoordinator.persistCreatedTabNow(
                        tab = initialTab,
                        insertIndex = 0,
                        selected = true,
                        preferredGroupId = null,
                    )
                }
            }
            restoreState = RestoreState.COMPLETED
            _restoreComplete.complete(Unit)
        } catch (e: Exception) {
            // 異常時は状態をリセットし、await している呼び出し元がハングしないようにする
            restoreState = RestoreState.NOT_STARTED
            _restoreComplete.completeExceptionally(e)
            throw e
        }
        startRepositoryObservation()
        return selectedTabId ?: withContext(Dispatchers.Main.immediate) {
            createAndAppendInitialTab(homepageUrl).tabId
        }
    }

    /**
     * 指定プロファイルの contextId を持つ GeckoSession を作る。
     * 外から用意したセッションを [createAndAppendTabWithSession] へ渡す経路で、
     * グループ割り当てと同じプロファイルを明示して Cookie の分離を一致させるために使う。
     */
    fun createSessionForProfile(profileId: ProfileId): GeckoSession {
        return BrowserTabFactory.createSessionForProfile(profileId)
    }

    /**
     * 復元した選択タブが有効プロファイルのものでなければ、有効プロファイルのタブへ選択を直す。
     * 有効プロファイルと選択タブは別々に保存されるため、切り替え直後に終了すると食い違うことがある。
     * 有効プロファイルにタブが無ければ新規タブを作る。
     * 復元完了を待つ側が別プロファイルの選択を見ないよう、完了を通知する前に行う
     */
    private suspend fun alignSelectedTabToActiveProfile() {
        val selectedTab = selectedTabId?.let(tabRegistry::find) ?: return
        if (ProfileId.fromGeckoContextId(selectedTab.session.settings.contextId) == activeProfileId) return
        val tabInActiveProfile = tabRegistry.values().firstOrNull { tab ->
            ProfileId.fromGeckoContextId(tab.session.settings.contextId) == activeProfileId
        }
        if (tabInActiveProfile != null) {
            publishRuntimeState(tabInActiveProfile.tabId)
            persistenceCoordinator.persistSelection(selectedTabId)
        } else {
            // 復元直後にグループ初期化が DB の未割当タブを走査するため、非同期保存では
            // このタブを取りこぼす。復元完了の前に同期保存しておく
            val tab = createAndAppendInitialTab(
                homepageUrlForReplacementTab,
                persist = false,
                profileId = activeProfileId,
            )
            persistenceCoordinator.persistCreatedTabNow(
                tab = tab,
                insertIndex = tabs.indexOf(tab).coerceAtLeast(0),
                selected = true,
                preferredGroupId = null,
            )
        }
    }

    /** 保留中の保存と交差させたくない処理を、保存と同じロックの中で実行する。 */
    suspend fun <T> withPersistenceLock(block: suspend () -> T): T {
        return persistenceCoordinator.withPersistenceLock(block)
    }

    suspend fun getOrCreateTab(tabId: String, homepageUrl: String): BrowserTab {
        val alreadyCreatedTab = tabRegistry.find(tabId)
        if (alreadyCreatedTab != null) return alreadyCreatedTab

        return createAndAppendTab(tabId = tabId, initialUrl = homepageUrl)
    }

    fun selectTab(tabId: String?) {
        val requestedTabId = tabId?.takeIf(tabRegistry::contains)
        if (selectedTabId == requestedTabId) {
            return
        }
        publishRuntimeState(requestedTabId)
        persistenceCoordinator.persistSelection(selectedTabId)
    }

    suspend fun createAndAppendTab(
        tabId: String = UUID.randomUUID().toString(),
        initialUrl: String,
        restoredSessionState: String? = null,
        restoredTitle: String = "",
        restoredPreviewImage: ByteArray = byteArrayOf(),
        restoredThemeColor: Int? = null,
        openerTabId: String? = null,
        initialReferrerUrl: String? = null,
        insertAfterSelectedTab: Boolean = true,
        profileId: ProfileId? = null,
    ): BrowserTab {
        if (!isSinglePage && restoreState != RestoreState.COMPLETED) {
            Log.w(TAG, "タブ復元完了前に createAndAppendTab が呼ばれました (状態: $restoreState)")
        }
        return withContext(Dispatchers.Main) {
            val normalizedInitialUrl = initialUrl.ifBlank { "about:blank" }
            val insertIndex = TabInsertionPolicy.resolveInsertionIndex(
                tabIds = tabs.map { it.tabId },
                openerTabId = openerTabId,
                selectedTabId = if (insertAfterSelectedTab) selectedTabId else null,
            )
            val tab = createRegisteredTab(
                tabId = tabId,
                session = BrowserTabFactory.createSessionForProfile(
                    profileId ?: resolveProfileIdForNewTab(openerTabId),
                ),
                initialUrl = normalizedInitialUrl,
                sessionState = restoredSessionState.orEmpty(),
                title = restoredTitle,
                previewBitmapArray = restoredPreviewImage,
                themeColor = restoredThemeColor,
                openerTabId = openerTabId,
                insertIndex = insertIndex,
            )
            tab.pendingSessionState = restoredSessionState?.takeIf { it.isNotBlank() }
            tab.pendingReferrerUrl = initialReferrerUrl?.takeIf { it.isNotBlank() }
            val shouldSelect = selectedTabId == null
            val nextSelectedTabId = if (shouldSelect) tab.tabId else selectedTabId
            publishRuntimeState(nextSelectedTabId)
            persistenceCoordinator.persistCreatedTab(
                tab = tab,
                insertIndex = insertIndex,
                selected = shouldSelect,
                preferredGroupId = null,
            )
            tab
        }
    }

    fun createTabForNewSession(initialUrl: String, openerTabId: String? = null): BrowserTab {
        if (!isSinglePage && restoreState != RestoreState.COMPLETED) {
            Log.w(TAG, "タブ復元完了前に createTabForNewSession が呼ばれました (状態: $restoreState)")
        }
        val normalizedInitialUrl = initialUrl.ifBlank { "about:blank" }
        val insertIndex = TabInsertionPolicy.resolveInsertionIndex(
            tabIds = tabs.map { it.tabId },
            openerTabId = openerTabId,
        )
        val tab = createRegisteredTab(
            tabId = UUID.randomUUID().toString(),
            session = BrowserTabFactory.createSessionForProfile(resolveProfileIdForNewTab(openerTabId)),
            initialUrl = normalizedInitialUrl,
            sessionState = "",
            title = normalizedInitialUrl,
            previewBitmapArray = null,
            openerTabId = openerTabId,
            insertIndex = insertIndex,
        )
        tab.pendingInitialUrl = normalizedInitialUrl
        tab.openedViaNewSession = true
        publishRuntimeState()
        persistenceCoordinator.persistCreatedTab(
            tab = tab,
            insertIndex = insertIndex,
            selected = false,
            preferredGroupId = null,
        )
        return tab
    }

    /**
     * 別画面から引き渡された `window.open` のポップアップセッションをタブとして登録する。
     *
     * [tabId] は引き渡し元が採番する。渡した先でさらに `window.open` が呼ばれたとき、その子の
     * opener としてこのタブを指すために、画面が起動する前から ID が決まっている必要がある。
     *
     * Gecko が opener 付きで open と読み込みを行うため、アプリ側から open / loadUri しない。
     * まだ open されていない場合のみ [BrowserTab.pendingInitialUrl] を立てて restoreSession に
     * 読み込ませないようにする。open 済みに立てると、初回の onLocationChange を delegate 登録前に
     * 取りこぼしたときフラグが残り続け、コンテンツプロセスの kill 後に再 open されなくなる。
     */
    fun createTabWithHandedOffPopupSession(
        session: GeckoSession,
        tabId: String,
        initialUrl: String,
    ): BrowserTab {
        val normalizedInitialUrl = initialUrl.ifBlank { "about:blank" }
        val insertIndex = tabs.size
        val tab = createRegisteredTab(
            tabId = tabId,
            session = session,
            initialUrl = normalizedInitialUrl,
            sessionState = "",
            title = normalizedInitialUrl,
            previewBitmapArray = null,
            openerTabId = null,
            insertIndex = insertIndex,
        )
        if (session.isOpen) {
            // 未 open のまま open 済みとして記録すると、次の判定で「開いた後に閉じた」と
            // みなされ、読み込みが始まる前に opener の保持が解かれてしまう。
            HandedOffPopupRegistry.markAttachedToTab(session)
        } else {
            tab.pendingInitialUrl = normalizedInitialUrl
        }
        tab.openedViaNewSession = true
        publishRuntimeState()
        persistenceCoordinator.persistCreatedTab(
            tab = tab,
            insertIndex = insertIndex,
            selected = false,
            preferredGroupId = null,
        )
        return tab
    }

    fun createAndAppendTabWithSession(
        session: GeckoSession,
        tabId: String = UUID.randomUUID().toString(),
        initialUrl: String,
        openerTabId: String? = null,
    ): BrowserTab {
        if (!isSinglePage && restoreState != RestoreState.COMPLETED) {
            Log.w(TAG, "タブ復元完了前に createAndAppendTabWithSession が呼ばれました (状態: $restoreState)")
        }
        val normalizedInitialUrl = initialUrl.ifBlank { "about:blank" }
        val insertIndex = TabInsertionPolicy.resolveInsertionIndex(
            tabIds = tabs.map { it.tabId },
            openerTabId = openerTabId,
        )
        val tab = createRegisteredTab(
            tabId = tabId,
            session = session,
            initialUrl = normalizedInitialUrl,
            sessionState = "",
            title = normalizedInitialUrl,
            previewBitmapArray = null,
            openerTabId = openerTabId,
            insertIndex = insertIndex,
        )
        publishRuntimeState()
        persistenceCoordinator.persistCreatedTab(
            tab = tab,
            insertIndex = insertIndex,
            selected = false,
            preferredGroupId = null,
        )
        return tab
    }

    override fun moveTab(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val currentTabs = tabs
        if (fromIndex !in currentTabs.indices || toIndex !in currentTabs.indices) return
        tabRegistry.move(fromIndex, toIndex)
        publishRuntimeState()
        persistenceCoordinator.persistMoveTab(fromIndex, toIndex)
    }

    /**
     * Undo なしでタブを閉じ、セッションを即座に破棄する。
     * 別のタブが Undo 待ちでも触らない。プロファイル削除で無関係なタブの Undo を巻き込まないため
     */
    override fun closeTab(tabId: String): String? {
        val nextSelectedTabId = resolveNextSelectedTabInSameProfile(tabId)
        val groupId = findGroupId(tabId)
        val removed = tabRegistry.remove(tabId) ?: return selectedTabId
        closedTabIds.add(tabId)
        publishRuntimeState(nextSelectedTabId)
        persistenceCoordinator.persistClosedTab(tabId, nextSelectedTabId)
        disposeTab(removed, "タブを閉じました: $tabId")
        onTabListChanged?.invoke()
        createReplacementTabIfProfileEmptied(removed, nextSelectedTabId, groupId)
        return selectedTabId
    }

    override fun closeTabsOfProfile(profileId: String): String? {
        // Undo 待ちで tabRegistry から切り離し済みのタブも対象プロファイルなら確定破棄する。
        // これをしないと DB 行・Gecko ストレージを削除した後に Undo で復活してしまう
        val detached = detachedTab
        if (detached != null && ProfileId.fromGeckoContextId(detached.tab.session.settings.contextId).value == profileId) {
            confirmClosedTab()
        }
        val targets = tabRegistry.values().filter { tab ->
            ProfileId.fromGeckoContextId(tab.session.settings.contextId).value == profileId
        }
        if (targets.isEmpty()) return selectedTabId
        val targetIds = targets.map { it.tabId }.toSet()
        // 削除対象外で選択中のタブがあればそれを維持し、無ければ残りから選び直す
        val retainedSelectedTabId = selectedTabId?.takeUnless { it in targetIds }
        targets.forEach { tab ->
            tabRegistry.remove(tab.tabId)
            closedTabIds.add(tab.tabId)
            persistenceCoordinator.persistClosedTab(tab.tabId, retainedSelectedTabId)
            disposeTab(tab, "プロファイル削除でタブを閉じました: ${tab.tabId}")
        }
        publishRuntimeState(retainedSelectedTabId)
        onTabListChanged?.invoke()
        return selectedTabId
    }

    override fun closeTabWithUndo(tabId: String, nextSelectedTabId: String?): String? {
        // 同時に保持できる Undo 待ちタブは1つだけなので、前のタブがあれば破棄を確定する
        confirmClosedTab()
        val resolvedNextSelectedTabId = nextSelectedTabId ?: resolveNextSelectedTabInSameProfile(tabId)
        val index = tabs.indexOfFirst { it.tabId == tabId }
        val groupId = findGroupId(tabId)
        val removed = tabRegistry.remove(tabId)
        if (removed == null) {
            return selectedTabId
        }
        // タブ数の表示が遅れないよう一覧・永続化からは即時に削除するが、
        // Undo で履歴ごと復元できるようセッションは破棄せず保持する
        detachedTab = DetachedTab(tab = removed, index = index, groupId = groupId)
        closedTabIds.add(tabId)
        publishRuntimeState(resolvedNextSelectedTabId)
        persistenceCoordinator.persistClosedTab(tabId, resolvedNextSelectedTabId)
        onTabListChanged?.invoke()
        createReplacementTabIfProfileEmptied(removed, resolvedNextSelectedTabId, groupId)
        return selectedTabId
    }

    /**
     * 閉じるタブと同じプロファイルのタブから次に選ぶタブを決める。
     * 全タブから選ぶと別プロファイルの Cookie を持つセッションが表示されてしまう。
     * 同じプロファイルに候補が無ければ null
     */
    private fun resolveNextSelectedTabInSameProfile(closingTabId: String): String? {
        val closingTab = tabRegistry.find(closingTabId)
        val state = _tabStoreState.value
        if (closingTab == null) {
            return TabSelectionPolicy.resolveNextSelectedTab(closingTabId, state)
        }
        val profileId = ProfileId.fromGeckoContextId(closingTab.session.settings.contextId).value
        return TabSelectionPolicy.resolveNextSelectedTab(
            closingTabId = closingTabId,
            state = state.copy(tabs = state.tabs.filter { it.profileId == profileId }),
        )
    }

    /**
     * 閉じたタブのプロファイルにタブが残らず、かつ別プロファイルにはタブが残る場合、
     * 同じプロファイルの新規タブを作って選択する。selectedTabId が別プロファイルへ倒れるのを防ぐ
     */
    private fun createReplacementTabIfProfileEmptied(
        closedTab: BrowserTab,
        nextSelectedTabId: String?,
        closedTabGroupId: TabGroupId?,
    ) {
        if (nextSelectedTabId != null || tabRegistry.isEmpty()) return
        val profileId = ProfileId.fromGeckoContextId(closedTab.session.settings.contextId)
        createAndAppendInitialTab(
            homepageUrlForReplacementTab,
            profileId = profileId,
            preferredGroupId = closedTabGroupId,
        )
    }

    private fun findGroupId(tabId: String): TabGroupId? {
        return _tabStoreState.value.tabGroupAssignments[tabId]?.let(::TabGroupId)
    }

    override fun undoCloseTab(): String? {
        val detached = detachedTab ?: return null
        detachedTab = null
        closedTabIds.remove(detached.tab.tabId)
        tabRegistry.insert(tab = detached.tab, insertIndex = detached.index)
        publishRuntimeState()
        persistenceCoordinator.persistCreatedTab(
            tab = detached.tab,
            insertIndex = detached.index,
            selected = false,
            preferredGroupId = detached.groupId,
        )
        // closeTab の永続化でサムネイルが削除されているため保存し直す
        persistenceCoordinator.persistPreviewBitmap(detached.tab.tabId, detached.tab.previewBitmap)
        onTabListChanged?.invoke()
        return detached.tab.tabId
    }

    override fun confirmClosedTab() {
        val detached = detachedTab ?: return
        detachedTab = null
        disposeTab(detached.tab, "タブ閉鎖が確定しました: ${detached.tab.tabId}")
    }

    fun close() {
        // セッション破棄中の delegate callback が、作り直された Controller の復元結果を
        // 上書きしないよう、新しい保存は受け付けない
        persistenceCoordinator.stopAcceptingNewPersistence()
        confirmClosedTab()
        tabRegistry.values().forEach { tab ->
            disposeTab(tab, "BrowserTabController が終了しました")
        }
        tabRegistry.clear()
        selectedTabId = null
        _tabStoreState.value = TabStoreState()
        controllerScope.cancel()
    }

    private fun createAndAppendInitialTab(
        homepageUrl: String,
        persist: Boolean = true,
        profileId: ProfileId = activeProfileId,
        preferredGroupId: TabGroupId? = null,
    ): BrowserTab {
        val tab = createRegisteredTab(
            tabId = UUID.randomUUID().toString(),
            session = BrowserTabFactory.createSessionForProfile(profileId),
            initialUrl = homepageUrl,
            sessionState = "",
            title = homepageUrl,
            previewBitmapArray = null,
        )
        publishRuntimeState(tab.tabId)
        if (persist) {
            persistenceCoordinator.persistCreatedTab(
                tab = tab,
                insertIndex = 0,
                selected = true,
                preferredGroupId = preferredGroupId,
            )
        }
        return tab
    }

    private fun startRepositoryObservation() {
        if (repositoryObservationStarted) {
            return
        }
        repositoryObservationStarted = true
        if (tabGroupRepository != null) {
            controllerScope.launch {
                tabGroupRepository.observeTabGroupAssignments().collectLatest { assignments ->
                    val assignmentMap = assignments
                        .filter { it.groupId.isNotEmpty() }
                        .associate { it.tabId to it.groupId }
                    _tabStoreState.update { it.copy(tabGroupAssignments = assignmentMap) }
                }
            }
        }
    }

    private fun createRegisteredTab(
        tabId: String,
        session: GeckoSession,
        initialUrl: String,
        sessionState: String,
        title: String,
        previewBitmapArray: ByteArray?,
        themeColor: Int? = null,
        pageZoomPercent: Int = DEFAULT_PAGE_ZOOM_PERCENT,
        openerTabId: String? = null,
        insertIndex: Int = tabs.size,
    ): BrowserTab {
        val tab = tabFactory.createTab(
            tabId = tabId,
            session = session,
            initialUrl = initialUrl,
            sessionState = sessionState,
            title = title.ifBlank { initialUrl },
            previewBitmapArray = previewBitmapArray,
            themeColor = themeColor,
            pageZoomPercent = pageZoomPercent,
            openerTabId = openerTabId,
        )
        onTabSessionCreated?.invoke(tab.session)
        tabRegistry.insert(tab = tab, insertIndex = insertIndex)
        return tab
    }

    /** opener から開いたタブは同じ Cookie を共有できるよう opener のプロファイルに揃える */
    private fun resolveProfileIdForNewTab(openerTabId: String?): ProfileId {
        val opener = openerTabId?.let(tabRegistry::find) ?: return activeProfileId
        return ProfileId.fromGeckoContextId(opener.session.settings.contextId)
    }

    private fun onTabStateChanged() {
        publishRuntimeState()
    }

    private fun publishRuntimeState(
        selectedTabId: String? = this.selectedTabId,
    ) {
        val summaries = tabRegistry.summaries()
        val nextSelectedTabId = selectedTabId
            ?.takeIf { selectedId -> summaries.any { it.id == selectedId } }
            ?: summaries.lastOrNull()?.id
        this.selectedTabId = nextSelectedTabId
        _tabStoreState.update {
            it.copy(
                tabs = summaries,
                selectedTabId = nextSelectedTabId,
            )
        }
    }

    /**
     * タブの GeckoSession を別画面へ引き渡す。
     *
     * SessionState の復元は open→restoreState の読み込みを伴い、ワンタイムトークンや POST 結果の
     * ページを開き直せない。読み込みなしで同じページを引き継ぐため、開いたままのセッションを渡す。
     * 引き渡した後のセッションは引き渡し先のものなので、この一覧の終了では閉じない。
     */
    fun handOffSession(tab: BrowserTab): GeckoSession {
        tab.sessionHandedOff = true
        return tab.session
    }

    private fun disposeTab(tab: BrowserTab, reason: String) {
        if (tab.sessionHandedOff) {
            // セッションは引き渡し先のものなので閉じず、破棄として通知もしない。delegate は引き渡し先が張り直しているため、
            // 解除しても影響しない。保留リクエストを残したままにしないよう後始末だけ行う。
            tab.disposeSessionDelegates(CancellationException(reason))
            return
        }
        onTabSessionDisposed?.invoke(tab.session)
        if (tab.session.isOpen && tab.currentUrl.startsWith("moz-extension://")) {
            // 拡張機能のオプションページを閉じる際は、about:blank へのナビゲーション完了を待ってから
            // セッションを閉じる。これにより pagehide イベントが発火し、
            // browser.storage.local の書き込みが完了する機会を確保する。
            tab.disposeSessionDelegates(CancellationException(reason))
            tab.scheduleCloseOnBlankNavigation {
                if (tab.session.isOpen) {
                    tab.session.close()
                }
            }
            tab.session.loadUri("about:blank")
        } else {
            tab.disposeSessionDelegates(CancellationException(reason))
            if (tab.session.isOpen) {
                tab.session.close()
            }
        }
    }

    private data class DetachedTab(
        val tab: BrowserTab,
        /** 復元時に元の位置へ戻すための、閉じる前のタブ一覧上のインデックス */
        val index: Int,
        /** 閉鎖の永続化で行ごと所属が消えるため、復元時に元のグループへ戻すために持つ */
        val groupId: TabGroupId?,
    )

    private data class RestoredTabs(
        val tabs: List<RestoredTab>,
        val selectedTabId: String?,
    )

    private data class RestoredTab(
        val persistedTabState: PersistedTabState,
        val previewImageWebp: ByteArray,
    )

    private companion object {
        private const val TAG = "BrowserTabController"
    }
}
